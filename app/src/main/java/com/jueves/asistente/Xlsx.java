package com.jueves.asistente;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Archivos de Excel (.xlsx) de verdad, sin librerías: una o varias hojas, encabezado con color,
 * números como números (se pueden sumar), columnas con ancho según el contenido, la primera fila
 * fija, filtros y una fila de totales con fórmula SUMA (con el valor ya calculado, para que se vea
 * bien aunque la app que lo abra no recalcule).
 */
final class Xlsx {

    static final String MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private Xlsx() {}

    static final class Sheet {
        String name = "Hoja 1";
        final List<String> columns = new ArrayList<>();
        final List<List<Object>> rows = new ArrayList<>();
        boolean totals;
    }

    static final class Book {
        String title = "Planilla";
        final List<Sheet> sheets = new ArrayList<>();
    }

    static final String PROMPT = "Armas planillas de Excel. Con lo que te pidan, responde SOLO un JSON así: "
            + "{\"title\": \"título corto\", \"sheets\": [{\"name\": \"nombre de la hoja (máximo 28 letras)\", "
            + "\"columns\": [\"Columna 1\", \"Columna 2\"], \"rows\": [[\"texto\", 123.5], ...], \"totals\": true}], "
            + "\"text\": \"una frase corta que explique la planilla\"}. "
            + "Los números van como números (sin signo $ ni puntos de miles; si es plata, pon la moneda en el nombre de "
            + "la columna, por ejemplo «Precio (CLP)»). Las fechas como texto «AAAA-MM-DD». «totals» es true solo si "
            + "sumar las columnas de números tiene sentido (gastos, presupuesto, horas). Si piden una plantilla para "
            + "llenar (por ejemplo un presupuesto mensual o un horario), arma las columnas y deja filas de ejemplo "
            + "útiles. Si son datos del mundo real, que sean confiables; si no sabes un dato, no lo inventes. "
            + "Máximo 200 filas y 12 columnas por hoja, y máximo 4 hojas. Todo en español.";

    /** Lee el JSON que devuelve Gemini. null si no trae una tabla usable. */
    static Book from(JSONObject o) {
        Book b = new Book();
        String t = o.optString("title", "").trim();
        if (!t.isEmpty()) b.title = t;
        JSONArray sheets = o.optJSONArray("sheets");
        if (sheets == null && o.has("columns")) sheets = new JSONArray().put(o);
        if (sheets == null) return null;
        for (int i = 0; i < sheets.length() && b.sheets.size() < 4; i++) {
            JSONObject s = sheets.optJSONObject(i);
            if (s == null) continue;
            Sheet sh = new Sheet();
            String n = s.optString("name", "").trim();
            sh.name = n.isEmpty() ? "Hoja " + (b.sheets.size() + 1) : n;
            JSONArray cols = s.optJSONArray("columns");
            JSONArray rows = s.optJSONArray("rows");
            if (cols == null || cols.length() == 0) continue;
            for (int c = 0; c < cols.length() && c < 12; c++) sh.columns.add(cols.optString(c, ""));
            if (rows != null) {
                for (int r = 0; r < rows.length() && r < 200; r++) {
                    JSONArray row = rows.optJSONArray(r);
                    if (row == null) continue;
                    List<Object> cells = new ArrayList<>();
                    for (int c = 0; c < sh.columns.size(); c++) {
                        Object v = c < row.length() ? row.opt(c) : null;
                        cells.add(v == null || v == JSONObject.NULL ? "" : v);
                    }
                    sh.rows.add(cells);
                }
            }
            sh.totals = s.optBoolean("totals", false);
            b.sheets.add(sh);
        }
        return b.sheets.isEmpty() ? null : b;
    }

    /** Una sola columna con una lista (notas, compras), con casilla «Listo». */
    /**
     * Plantillas listas para llenar, para cuando Gemini no responde con una tabla o no hay clave:
     * presupuesto, notas del colegio, horario, tareas y compras. null si el pedido no calza con ninguna.
     */
    static Book template(String plain) {
        String t = " " + (plain == null ? "" : TextTools.norm(plain)) + " ";
        String title;
        String sheet;
        String[] cols;
        Object[][] rows;
        boolean totals;
        if (t.matches(".*\\b(gasto|gastos|presupuesto|finanzas|ahorro|ahorros|cuentas del mes|plata|dinero)\\b.*")) {
            title = "Presupuesto del mes";
            sheet = "Presupuesto";
            cols = new String[]{"Categoría", "Presupuesto", "Gastado"};
            rows = new Object[][]{{"Vivienda", 0, 0}, {"Comida", 0, 0}, {"Transporte", 0, 0},
                    {"Servicios (luz, agua, internet)", 0, 0}, {"Salud", 0, 0}, {"Entretenimiento", 0, 0},
                    {"Ahorro", 0, 0}, {"Otros", 0, 0}};
            totals = true;
        } else if (t.matches(".*\\b(notas del colegio|notas de la u|calificaciones|promedio|promedios|mis notas del|notas de clase|ramos|asignaturas)\\b.*")) {
            title = "Mis notas";
            sheet = "Notas";
            cols = new String[]{"Asignatura", "Nota 1", "Nota 2", "Nota 3", "Nota 4"};
            rows = new Object[][]{{"Matemáticas"}, {"Lenguaje"}, {"Historia"}, {"Ciencias"}, {"Inglés"},
                    {"Educación Física"}, {"Artes"}};
            totals = false;
        } else if (t.matches(".*\\b(horario|horarios)\\b.*")) {
            title = "Mi horario";
            sheet = "Horario";
            cols = new String[]{"Hora", "Lunes", "Martes", "Miércoles", "Jueves", "Viernes"};
            rows = new Object[10][];
            for (int i = 0; i < 10; i++) rows[i] = new Object[]{String.format(java.util.Locale.ROOT, "%02d:00", 8 + i)};
            totals = false;
        } else if (t.matches(".*\\b(tareas|pendientes|deberes|to do|todo list|proyectos)\\b.*")) {
            title = "Mis tareas";
            sheet = "Tareas";
            cols = new String[]{"Tarea", "Fecha límite", "Prioridad", "Estado"};
            rows = new Object[][]{{"", "", "Alta", "Pendiente"}, {"", "", "Media", "Pendiente"}, {"", "", "Baja", "Pendiente"}};
            totals = false;
        } else if (t.matches(".*\\b(compras|supermercado|super|mercado|despensa)\\b.*")) {
            title = "Lista de compras";
            sheet = "Compras";
            cols = new String[]{"Producto", "Cantidad", "Precio"};
            rows = new Object[][]{{"", 1, 0}, {"", 1, 0}, {"", 1, 0}};
            totals = true;
        } else {
            return null;
        }
        Book b = new Book();
        b.title = title;
        Sheet sh = new Sheet();
        sh.name = sheet;
        for (String c : cols) sh.columns.add(c);
        for (Object[] r : rows) {
            List<Object> cells = new ArrayList<>();
            for (int c = 0; c < cols.length; c++) cells.add(c < r.length && r[c] != null ? r[c] : "");
            sh.rows.add(cells);
        }
        sh.totals = totals;
        b.sheets.add(sh);
        return b;
    }

    /** Como from(), pero desde el texto de Gemini, que a veces trae algo antes o después del JSON. */
    static Book fromReply(String reply) {
        if (reply == null) return null;
        int a = reply.indexOf('{'), z = reply.lastIndexOf('}');
        if (a < 0 || z <= a) return null;
        try {
            return from(new JSONObject(reply.substring(a, z + 1)));
        } catch (Exception e) {
            return null;
        }
    }

    static Book list(String title, String column, List<String> items, boolean check) {
        Book b = new Book();
        b.title = title;
        Sheet s = new Sheet();
        s.name = title;
        s.columns.add(column);
        if (check) s.columns.add("Listo");
        for (String it : items) {
            List<Object> row = new ArrayList<>();
            row.add(it);
            if (check) row.add("");
            s.rows.add(row);
        }
        b.sheets.add(s);
        return b;
    }

    // ------------------------------------------------------------ escribir

    static void write(Book book, OutputStream out) throws Exception {
        ZipOutputStream zip = new ZipOutputStream(out);
        String head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
        String ct = "application/vnd.openxmlformats-officedocument.spreadsheetml.";
        StringBuilder types = new StringBuilder(head
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"" + ct + "sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"" + ct + "styles+xml\"/>"
                + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>");
        for (int i = 1; i <= book.sheets.size(); i++) {
            types.append("<Override PartName=\"/xl/worksheets/sheet").append(i).append(".xml\" ContentType=\"")
                    .append(ct).append("worksheet+xml\"/>");
        }
        entry(zip, "[Content_Types].xml", types.append("</Types>").toString());
        String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
        entry(zip, "_rels/.rels", head
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"" + R + "/officeDocument\" Target=\"xl/workbook.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                + "</Relationships>");
        entry(zip, "docProps/core.xml", head
                + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" "
                + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>" + esc(book.title) + "</dc:title>"
                + "<dc:creator>Jueves</dc:creator></cp:coreProperties>");
        StringBuilder wb = new StringBuilder(head
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"" + R + "\"><sheets>");
        StringBuilder rels = new StringBuilder(head
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
        List<String> used = new ArrayList<>();
        StringBuilder names = new StringBuilder();
        for (int i = 1; i <= book.sheets.size(); i++) {
            String n = sheetName(book.sheets.get(i - 1).name, used);
            wb.append("<sheet name=\"").append(esc(n)).append("\" sheetId=\"").append(i).append("\" r:id=\"rId").append(i).append("\"/>");
            rels.append("<Relationship Id=\"rId").append(i).append("\" Type=\"").append(R)
                    .append("/worksheet\" Target=\"worksheets/sheet").append(i).append(".xml\"/>");
            Sheet s = book.sheets.get(i - 1);
            if (!s.rows.isEmpty() && !s.columns.isEmpty()) {
                names.append("<definedName name=\"_xlnm._FilterDatabase\" localSheetId=\"").append(i - 1)
                        .append("\" hidden=\"1\">'").append(esc(n.replace("'", "''"))).append("'!$A$1:$")
                        .append(col(s.columns.size() - 1)).append('$').append(s.rows.size() + 1).append("</definedName>");
            }
        }
        rels.append("<Relationship Id=\"rId").append(book.sheets.size() + 1).append("\" Type=\"").append(R)
                .append("/styles\" Target=\"styles.xml\"/></Relationships>");
        wb.append("</sheets>");
        if (names.length() > 0) wb.append("<definedNames>").append(names).append("</definedNames>");
        wb.append("<calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>");
        entry(zip, "xl/workbook.xml", wb.toString());
        entry(zip, "xl/_rels/workbook.xml.rels", rels.toString());
        entry(zip, "xl/styles.xml", head + STYLES);
        for (int i = 1; i <= book.sheets.size(); i++) {
            entry(zip, "xl/worksheets/sheet" + i + ".xml", head + sheetXml(book.sheets.get(i - 1)));
        }
        zip.finish();
    }

    /*
     * Estilos: 0 normal, 1 encabezado (negrita blanca sobre azul), 2 número con decimales si tiene,
     * 3 total (negrita con línea arriba), 4 número total, 5 texto con ajuste de línea, 6 fila par (gris suave),
     * 7 número en fila par.
     */
    private static final String STYLES = "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"#,##0.##\"/></numFmts>"
            + "<fonts count=\"3\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
            + "<fills count=\"4\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>"
            + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF1E5BB8\"/><bgColor indexed=\"64\"/></patternFill></fill>"
            + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFF2F5FA\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>"
            + "<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>"
            + "<border><left/><right/><top style=\"medium\"><color rgb=\"FF1E5BB8\"/></top><bottom/><diagonal/></border></borders>"
            + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
            + "<cellXfs count=\"8\">"
            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
            + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyAlignment=\"1\">"
            + "<alignment vertical=\"center\" wrapText=\"1\"/></xf>"
            + "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyAlignment=\"1\"><alignment vertical=\"center\"/></xf>"
            + "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyBorder=\"1\"/>"
            + "<xf numFmtId=\"164\" fontId=\"2\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyBorder=\"1\"/>"
            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment vertical=\"center\" wrapText=\"1\"/></xf>"
            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"3\" borderId=\"0\" xfId=\"0\" applyFill=\"1\" applyAlignment=\"1\"><alignment vertical=\"center\" wrapText=\"1\"/></xf>"
            + "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"3\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFill=\"1\" applyAlignment=\"1\"><alignment vertical=\"center\"/></xf>"
            + "</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>";

    static String sheetXml(Sheet s) {
        int nc = Math.max(1, s.columns.size());
        // ¿Qué columnas son de números? Las que tienen al menos un número y nada de texto (salvo vacío).
        boolean[] numeric = new boolean[nc];
        for (int c = 0; c < nc; c++) {
            boolean any = false, text = false;
            for (List<Object> r : s.rows) {
                Object v = c < r.size() ? r.get(c) : "";
                Double d = number(v);
                if (d != null) any = true;
                else if (!String.valueOf(v).trim().isEmpty()) text = true;
            }
            numeric[c] = any && !text;
        }
        StringBuilder x = new StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        x.append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>"
                + "</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"18\"/><cols>");
        for (int c = 0; c < nc; c++) {
            int w = c < s.columns.size() ? s.columns.get(c).length() : 6;
            for (List<Object> r : s.rows) {
                Object v = c < r.size() ? r.get(c) : "";
                Double d = number(v);
                w = Math.max(w, d != null ? fmt(d).length() + 2 : String.valueOf(v).length());
            }
            double width = Math.max(8, Math.min(60, w + 3));
            x.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1).append("\" width=\"")
                    .append(width).append("\" customWidth=\"1\"/>");
        }
        x.append("</cols><sheetData>");
        x.append("<row r=\"1\" ht=\"24\" customHeight=\"1\">");
        for (int c = 0; c < nc; c++) {
            String h = c < s.columns.size() ? s.columns.get(c) : "";
            x.append(textCell(col(c) + 1, h, 1));
        }
        x.append("</row>");
        double[] sums = new double[nc];
        for (int r = 0; r < s.rows.size(); r++) {
            List<Object> row = s.rows.get(r);
            int rn = r + 2;
            boolean even = r % 2 == 1;
            x.append("<row r=\"").append(rn).append("\">");
            for (int c = 0; c < nc; c++) {
                Object v = c < row.size() ? row.get(c) : "";
                String ref = col(c) + rn;
                Double d = numeric[c] ? number(v) : null;
                if (d != null) {
                    sums[c] += d;
                    x.append("<c r=\"").append(ref).append("\" s=\"").append(even ? 7 : 2).append("\"><v>")
                            .append(raw(d)).append("</v></c>");
                } else {
                    String t = String.valueOf(v);
                    if (t.isEmpty() && !even) continue;
                    x.append(textCell(ref, t, even ? 6 : 5));
                }
            }
            x.append("</row>");
        }
        boolean anyNumber = false;
        for (boolean n : numeric) anyNumber |= n;
        if (s.totals && anyNumber && !s.rows.isEmpty()) {
            int rn = s.rows.size() + 2;
            x.append("<row r=\"").append(rn).append("\">");
            boolean labeled = false;
            for (int c = 0; c < nc; c++) {
                String ref = col(c) + rn;
                if (numeric[c]) {
                    x.append("<c r=\"").append(ref).append("\" s=\"4\"><f>SUM(").append(col(c)).append("2:")
                            .append(col(c)).append(rn - 1).append(")</f><v>").append(raw(sums[c])).append("</v></c>");
                } else if (!labeled) {
                    x.append(textCell(ref, "Total", 3));
                    labeled = true;
                } else {
                    x.append("<c r=\"").append(ref).append("\" s=\"3\"/>");
                }
            }
            x.append("</row>");
        }
        x.append("</sheetData>");
        if (!s.rows.isEmpty()) {
            x.append("<autoFilter ref=\"A1:").append(col(nc - 1)).append(s.rows.size() + 1).append("\"/>");
        }
        x.append("<pageMargins left=\"0.6\" right=\"0.6\" top=\"0.7\" bottom=\"0.7\" header=\"0.3\" footer=\"0.3\"/>");
        x.append("<pageSetup orientation=\"").append(nc > 5 ? "landscape" : "portrait").append("\" fitToWidth=\"1\" fitToHeight=\"0\"/>");
        return x.append("</worksheet>").toString();
    }

    private static String textCell(String ref, String text, int style) {
        return "<c r=\"" + ref + "\" s=\"" + style + "\" t=\"inlineStr\"><is><t xml:space=\"preserve\">"
                + esc(text) + "</t></is></c>";
    }

    /** Número de una celda: acepta 12, 12.5, "12,5", "1.234.567", "$ 1.990", "45%". null si es texto. */
    static Double number(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v == null) return null;
        String t = String.valueOf(v).trim();
        if (t.isEmpty() || t.length() > 24) return null;
        if (t.matches("\\d{4}-\\d{2}-\\d{2}.*")) return null;
        String s = t.replaceAll("^[$€]\\s*|\\s*(%|clp|usd|eur)$", "").replace(" ", "");
        if (s.matches("-?\\d{1,3}(\\.\\d{3})+(,\\d+)?")) s = s.replace(".", "").replace(',', '.');
        else if (s.matches("-?\\d{1,3}(,\\d{3})+(\\.\\d+)?")) s = s.replace(",", "");
        else if (s.matches("-?\\d+,\\d+")) s = s.replace(',', '.');
        if (!s.matches("-?\\d+(\\.\\d+)?")) return null;
        if (s.matches("0\\d+")) return null; // un teléfono o un código, no un número
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String raw(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
        return String.valueOf(d);
    }

    private static String fmt(double d) {
        return String.format(Locale.US, d == Math.rint(d) ? "%,.0f" : "%,.2f", d);
    }

    static String col(int c) {
        StringBuilder b = new StringBuilder();
        c++;
        while (c > 0) {
            int m = (c - 1) % 26;
            b.insert(0, (char) ('A' + m));
            c = (c - 1) / 26;
        }
        return b.toString();
    }

    /** Excel no acepta en el nombre de hoja : \ / ? * [ ], ni más de 31 letras, ni repetidos. */
    static String sheetName(String name, List<String> used) {
        String n = name.replaceAll("[:\\\\/?*\\[\\]]", " ").replaceAll("\\s+", " ").trim();
        if (n.isEmpty()) n = "Hoja";
        if (n.length() > 28) n = n.substring(0, 28).trim();
        String base = n;
        int k = 2;
        while (used.contains(n.toLowerCase(Locale.ROOT))) n = base + " " + k++;
        used.add(n.toLowerCase(Locale.ROOT));
        return n;
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '"': b.append("&quot;"); break;
                default:
                    if (ch < 0x20 && ch != '\n' && ch != '\t') continue;
                    b.append(ch);
            }
        }
        return b.toString();
    }

    private static void entry(ZipOutputStream zip, String name, String content) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
