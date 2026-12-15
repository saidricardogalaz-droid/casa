package com.jueves.asistente;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Los documentos que crea Jueves, en Word (docx) y en PDF, con el mismo formato:
 * título, fecha, secciones y subsecciones, listas con viñetas y numeradas, negritas,
 * cursivas, tablas y notas destacadas.
 *
 * El texto de entrada usa un formato simple:
 *   "# Título", "## Sección", "### Subsección", "- punto", "1. paso", "> nota",
 *   "| a | b |" para tablas, y **negrita** o *cursiva* dentro del texto.
 */
final class Doc {

    static final int TITLE = 0, H1 = 1, BULLET = 2, PARA = 3, H2 = 4, NUM = 5, TABLE = 6, NOTE = 7;

    static final class Block {
        final int kind;
        final String text;
        int number;
        int group;
        List<String[]> rows;

        Block(int kind, String text) {
            this.kind = kind;
            this.text = text;
        }
    }

    /** Un trozo de texto con su estilo. */
    static final class Run {
        final String text;
        final boolean bold, italic;

        Run(String text, boolean bold, boolean italic) {
            this.text = text;
            this.bold = bold;
            this.italic = italic;
        }
    }

    private Doc() {
    }

    // ------------------------------------------------------------ leer el texto

    private static final Pattern NUMBERED = Pattern.compile("^(\\d{1,3})[.)]\\s+(.*)$");
    private static final Pattern TABLE_RULE = Pattern.compile("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?$");

    static List<Block> parse(String text, String fallbackTitle) {
        List<Block> out = new ArrayList<>();
        String[] lines = (text == null ? "" : text).replace("\r", "").split("\n");
        int group = 0;
        boolean lastNum = false;
        List<String[]> table = null;
        for (String line : lines) {
            String l = line.trim();
            if (l.startsWith("|") && l.length() > 1) {
                if (TABLE_RULE.matcher(l).matches()) continue;
                if (table == null) {
                    table = new ArrayList<>();
                    Block t = new Block(TABLE, "");
                    t.rows = table;
                    out.add(t);
                }
                table.add(cells(l));
                lastNum = false;
                continue;
            }
            table = null;
            if (l.isEmpty() || l.equals("///") || l.matches("[-*_=]{3,}")) continue;
            if (l.startsWith("# ")) {
                out.add(new Block(out.isEmpty() ? TITLE : H1, clean(l.substring(2))));
                lastNum = false;
            } else if (l.startsWith("## ")) {
                out.add(new Block(H1, clean(l.replaceFirst("#+\\s*", ""))));
                lastNum = false;
            } else if (l.matches("#{3,6}\\s.*")) {
                out.add(new Block(H2, clean(l.replaceFirst("#+\\s*", ""))));
                lastNum = false;
            } else if (l.matches("[-*•+]\\s+.*")) {
                out.add(new Block(BULLET, l.replaceFirst("^[-*•+]\\s+", "")));
                lastNum = false;
            } else if (NUMBERED.matcher(l).matches()) {
                Matcher m = NUMBERED.matcher(l);
                m.matches();
                Block b = new Block(NUM, m.group(2));
                if (!lastNum) group++;
                b.group = group;
                try {
                    b.number = Integer.parseInt(m.group(1));
                } catch (NumberFormatException e) {
                    b.number = 1;
                }
                out.add(b);
                lastNum = true;
            } else if (l.startsWith(">")) {
                String t = l.replaceFirst("^>+\\s*", "");
                if (!t.isEmpty()) out.add(new Block(NOTE, t));
                lastNum = false;
            } else {
                out.add(new Block(PARA, l));
                // Un párrafo entre dos pasos no corta la numeración.
            }
        }
        if (out.isEmpty() || out.get(0).kind != TITLE) {
            out.add(0, new Block(TITLE, clean(Creator.capital(fallbackTitle))));
        }
        return out;
    }

    private static String[] cells(String row) {
        String r = row.trim();
        if (r.startsWith("|")) r = r.substring(1);
        if (r.endsWith("|")) r = r.substring(0, r.length() - 1);
        String[] c = r.split("\\|", -1);
        for (int i = 0; i < c.length; i++) c[i] = c[i].trim();
        return c;
    }

    /** Sin marcas: para títulos y nombres de archivo. */
    static String clean(String s) {
        return s.replace("**", "").replace("__", "").replace("`", "").replaceAll("(?<!\\w)\\*(\\S[^*]*)\\*", "$1").trim();
    }

    static String plain(String s) {
        StringBuilder b = new StringBuilder();
        for (Run r : runs(s)) b.append(r.text);
        return b.toString();
    }

    /** Separa **negrita**, __negrita__ y *cursiva*. Lo que no cierra queda como texto normal. */
    static List<Run> runs(String s) {
        List<Run> out = new ArrayList<>();
        String t = s.replace("`", "");
        StringBuilder cur = new StringBuilder();
        boolean bold = false, italic = false;
        int i = 0;
        while (i < t.length()) {
            char c = t.charAt(i);
            boolean dbl = i + 1 < t.length() && t.charAt(i + 1) == c;
            if ((c == '*' || c == '_') && dbl && (bold || t.indexOf("" + c + c, i + 2) > 0)) {
                flush(out, cur, bold, italic);
                bold = !bold;
                i += 2;
                continue;
            }
            if (c == '*' && !dbl) {
                boolean opens = !italic && i + 1 < t.length() && t.charAt(i + 1) != ' '
                        && t.indexOf('*', i + 1) > i + 1;
                if (opens || italic) {
                    flush(out, cur, bold, italic);
                    italic = !italic;
                    i++;
                    continue;
                }
            }
            cur.append(c);
            i++;
        }
        flush(out, cur, bold, italic);
        if (out.isEmpty()) out.add(new Run("", false, false));
        return out;
    }

    private static void flush(List<Run> out, StringBuilder cur, boolean bold, boolean italic) {
        if (cur.length() == 0) return;
        out.add(new Run(cur.toString(), bold, italic));
        cur.setLength(0);
    }

    static String today() {
        return new SimpleDateFormat("d 'de' MMMM 'de' yyyy", TextTools.ES).format(new Date());
    }

    // ------------------------------------------------------------ Word

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final int TEXT_WIDTH = 9638;   // A4 menos 2 cm por lado, en veinteavos de punto

    static void writeDocx(List<Block> blocks, OutputStream out) throws Exception {
        String title = blocks.get(0).text;
        ZipOutputStream zip = new ZipOutputStream(out);
        String head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
        String ct = "application/vnd.openxmlformats-officedocument.wordprocessingml.";
        entry(zip, "[Content_Types].xml", head
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/word/document.xml\" ContentType=\"" + ct + "document.main+xml\"/>"
                + "<Override PartName=\"/word/styles.xml\" ContentType=\"" + ct + "styles+xml\"/>"
                + "<Override PartName=\"/word/numbering.xml\" ContentType=\"" + ct + "numbering+xml\"/>"
                + "<Override PartName=\"/word/settings.xml\" ContentType=\"" + ct + "settings+xml\"/>"
                + "<Override PartName=\"/word/footer1.xml\" ContentType=\"" + ct + "footer+xml\"/>"
                + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>"
                + "<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>"
                + "</Types>");
        entry(zip, "_rels/.rels", head
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"" + R + "/officeDocument\" Target=\"word/document.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                + "<Relationship Id=\"rId3\" Type=\"" + R + "/extended-properties\" Target=\"docProps/app.xml\"/>"
                + "</Relationships>");
        entry(zip, "word/_rels/document.xml.rels", head
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"" + R + "/styles\" Target=\"styles.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"" + R + "/numbering\" Target=\"numbering.xml\"/>"
                + "<Relationship Id=\"rId3\" Type=\"" + R + "/settings\" Target=\"settings.xml\"/>"
                + "<Relationship Id=\"rId4\" Type=\"" + R + "/footer\" Target=\"footer1.xml\"/>"
                + "</Relationships>");
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        String now = iso.format(new Date());
        entry(zip, "docProps/core.xml", head
                + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\""
                + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\""
                + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">"
                + "<dc:title>" + xml(title) + "</dc:title><dc:creator>Jueves</dc:creator><dc:language>es-CL</dc:language>"
                + "<dcterms:created xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:created>"
                + "<dcterms:modified xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:modified>"
                + "</cp:coreProperties>");
        entry(zip, "docProps/app.xml", head
                + "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\">"
                + "<Application>Jueves</Application></Properties>");
        entry(zip, "word/styles.xml", stylesXml());
        entry(zip, "word/numbering.xml", numberingXml(blocks));
        entry(zip, "word/settings.xml", head + "<w:settings xmlns:w=\"" + W + "\">"
                + "<w:defaultTabStop w:val=\"720\"/><w:characterSpacingControl w:val=\"doNotCompress\"/>"
                + "<w:compat><w:compatSetting w:name=\"compatibilityMode\" w:uri=\"http://schemas.microsoft.com/office/word\" w:val=\"15\"/></w:compat>"
                + "</w:settings>");
        String foot = "<w:rPr><w:color w:val=\"7F8AA0\"/><w:sz w:val=\"17\"/></w:rPr>";
        entry(zip, "word/footer1.xml", head + "<w:ftr xmlns:w=\"" + W + "\"><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr>"
                + "<w:r>" + foot + "<w:t xml:space=\"preserve\">" + xml(shortTitle(title)) + "  ·  página </w:t></w:r>"
                + "<w:r>" + foot + "<w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r>" + foot + "<w:instrText xml:space=\"preserve\"> PAGE </w:instrText></w:r>"
                + "<w:r>" + foot + "<w:fldChar w:fldCharType=\"separate\"/></w:r>"
                + "<w:r>" + foot + "<w:t>1</w:t></w:r>"
                + "<w:r>" + foot + "<w:fldChar w:fldCharType=\"end\"/></w:r>"
                + "</w:p></w:ftr>");
        entry(zip, "word/document.xml", documentXml(blocks));
        zip.finish();
        zip.flush();
    }

    private static String shortTitle(String t) {
        return t.length() > 60 ? t.substring(0, 57).trim() + "..." : t;
    }

    static String stylesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:styles xmlns:w=\"" + W + "\">"
                + "<w:docDefaults><w:rPrDefault><w:rPr>"
                + "<w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:eastAsia=\"Calibri\" w:cs=\"Calibri\"/>"
                + "<w:sz w:val=\"23\"/><w:szCs w:val=\"23\"/><w:lang w:val=\"es-CL\" w:eastAsia=\"es-CL\" w:bidi=\"ar-SA\"/>"
                + "</w:rPr></w:rPrDefault><w:pPrDefault><w:pPr>"
                + "<w:spacing w:after=\"140\" w:line=\"288\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>"
                + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/>"
                + "<w:pPr><w:widowControl/></w:pPr><w:rPr><w:color w:val=\"1D2433\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Title\"><w:name w:val=\"Title\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:next w:val=\"Normal\"/><w:uiPriority w:val=\"10\"/><w:qFormat/>"
                + "<w:pPr><w:spacing w:after=\"60\" w:line=\"240\" w:lineRule=\"auto\"/><w:contextualSpacing/></w:pPr>"
                + "<w:rPr><w:b/><w:color w:val=\"006B78\"/><w:kern w:val=\"28\"/><w:sz w:val=\"52\"/><w:szCs w:val=\"52\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Subtitle\"><w:name w:val=\"Subtitle\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:next w:val=\"Normal\"/><w:uiPriority w:val=\"11\"/><w:qFormat/>"
                + "<w:pPr><w:pBdr><w:bottom w:val=\"single\" w:sz=\"18\" w:space=\"10\" w:color=\"2FB8D8\"/></w:pBdr>"
                + "<w:spacing w:after=\"320\"/></w:pPr><w:rPr><w:color w:val=\"7F8AA0\"/><w:sz w:val=\"20\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:next w:val=\"Normal\"/><w:uiPriority w:val=\"9\"/><w:qFormat/>"
                + "<w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before=\"360\" w:after=\"120\"/><w:outlineLvl w:val=\"0\"/></w:pPr>"
                + "<w:rPr><w:b/><w:color w:val=\"006B78\"/><w:sz w:val=\"32\"/><w:szCs w:val=\"32\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Heading2\"><w:name w:val=\"heading 2\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:next w:val=\"Normal\"/><w:uiPriority w:val=\"9\"/><w:qFormat/>"
                + "<w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before=\"240\" w:after=\"80\"/><w:outlineLvl w:val=\"1\"/></w:pPr>"
                + "<w:rPr><w:b/><w:color w:val=\"B8741A\"/><w:sz w:val=\"26\"/><w:szCs w:val=\"26\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"ListParagraph\"><w:name w:val=\"List Paragraph\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:uiPriority w:val=\"34\"/><w:qFormat/><w:pPr><w:spacing w:after=\"70\"/><w:ind w:left=\"720\"/></w:pPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:customStyle=\"1\" w:styleId=\"Nota\"><w:name w:val=\"Nota\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:qFormat/><w:pPr><w:pBdr><w:top w:val=\"single\" w:sz=\"4\" w:space=\"6\" w:color=\"E8F6FA\"/>"
                + "<w:left w:val=\"single\" w:sz=\"24\" w:space=\"8\" w:color=\"2FB8D8\"/>"
                + "<w:bottom w:val=\"single\" w:sz=\"4\" w:space=\"6\" w:color=\"E8F6FA\"/>"
                + "<w:right w:val=\"single\" w:sz=\"4\" w:space=\"8\" w:color=\"E8F6FA\"/></w:pBdr>"
                + "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"E8F6FA\"/><w:spacing w:before=\"120\" w:after=\"200\"/>"
                + "<w:ind w:left=\"240\" w:right=\"240\"/></w:pPr><w:rPr><w:color w:val=\"21414A\"/></w:rPr></w:style>"
                + "<w:style w:type=\"table\" w:default=\"1\" w:styleId=\"TableNormal\"><w:name w:val=\"Normal Table\"/>"
                + "<w:uiPriority w:val=\"99\"/><w:semiHidden/><w:tblPr><w:tblInd w:w=\"0\" w:type=\"dxa\"/>"
                + "<w:tblCellMar><w:top w:w=\"0\" w:type=\"dxa\"/><w:left w:w=\"108\" w:type=\"dxa\"/>"
                + "<w:bottom w:w=\"0\" w:type=\"dxa\"/><w:right w:w=\"108\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr></w:style>"
                + "</w:styles>";
    }

    static String numberingXml(List<Block> blocks) {
        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:numbering xmlns:w=\"")
                .append(W).append("\">");
        x.append("<w:abstractNum w:abstractNumId=\"0\"><w:multiLevelType w:val=\"singleLevel\"/><w:lvl w:ilvl=\"0\">")
                .append("<w:start w:val=\"1\"/><w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"•\"/><w:lvlJc w:val=\"left\"/>")
                .append("<w:pPr><w:ind w:left=\"720\" w:hanging=\"360\"/></w:pPr>")
                .append("<w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\"/><w:color w:val=\"2FB8D8\"/></w:rPr></w:lvl></w:abstractNum>");
        x.append("<w:abstractNum w:abstractNumId=\"1\"><w:multiLevelType w:val=\"singleLevel\"/><w:lvl w:ilvl=\"0\">")
                .append("<w:start w:val=\"1\"/><w:numFmt w:val=\"decimal\"/><w:lvlText w:val=\"%1.\"/><w:lvlJc w:val=\"left\"/>")
                .append("<w:pPr><w:ind w:left=\"720\" w:hanging=\"360\"/></w:pPr>")
                .append("<w:rPr><w:b/><w:color w:val=\"006B78\"/></w:rPr></w:lvl></w:abstractNum>");
        x.append("<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>");
        int seen = 0;
        for (Block b : blocks) {
            if (b.kind == NUM && b.group > seen) {
                seen = b.group;
                x.append("<w:num w:numId=\"").append(b.group + 1).append("\"><w:abstractNumId w:val=\"1\"/>")
                        .append("<w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"").append(Math.max(1, b.number))
                        .append("\"/></w:lvlOverride></w:num>");
            }
        }
        return x.append("</w:numbering>").toString();
    }

    static String documentXml(List<Block> blocks) {
        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:document xmlns:w=\"")
                .append(W).append("\" xmlns:r=\"").append(R).append("\"><w:body>");
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            switch (b.kind) {
                case TITLE:
                    p(x, "<w:pStyle w:val=\"Title\"/>", runs(b.text), "");
                    p(x, "<w:pStyle w:val=\"Subtitle\"/>", runs(today()), "");
                    break;
                case H1:
                    p(x, "<w:pStyle w:val=\"Heading1\"/>", runs(b.text), "");
                    break;
                case H2:
                    p(x, "<w:pStyle w:val=\"Heading2\"/>", runs(b.text), "");
                    break;
                case BULLET:
                    p(x, "<w:pStyle w:val=\"ListParagraph\"/><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr>",
                            runs(b.text), "");
                    break;
                case NUM:
                    p(x, "<w:pStyle w:val=\"ListParagraph\"/><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\""
                            + (b.group + 1) + "\"/></w:numPr>", runs(b.text), "");
                    break;
                case NOTE:
                    p(x, "<w:pStyle w:val=\"Nota\"/>", runs(b.text), "");
                    break;
                case TABLE:
                    table(x, b.rows);
                    break;
                default:
                    p(x, "<w:jc w:val=\"both\"/>", runs(b.text), "");
            }
        }
        x.append("<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rId4\"/>")
                .append("<w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
                .append("<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"709\"")
                .append(" w:footer=\"567\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>");
        return x.toString();
    }

    private static void p(StringBuilder x, String pPr, List<Run> runs, String rPr) {
        x.append("<w:p><w:pPr>").append(pPr).append("</w:pPr>");
        for (Run r : runs) {
            if (r.text.isEmpty()) continue;
            // Word pide este orden: negrita, cursiva, color, tamaño.
            boolean bold = r.bold || rPr.contains("<w:b/>");
            x.append("<w:r><w:rPr>");
            if (bold) x.append("<w:b/>");
            if (r.italic) x.append("<w:i/>");
            x.append(rPr.replace("<w:b/>", ""));
            x.append("</w:rPr><w:t xml:space=\"preserve\">").append(xml(r.text)).append("</w:t></w:r>");
        }
        x.append("</w:p>");
    }

    private static int columns(List<String[]> rows) {
        int n = 1;
        for (String[] r : rows) n = Math.max(n, r.length);
        return Math.min(n, 8);
    }

    /** Ancho de cada columna según lo largo de su texto, para que no quede una columna apretada. */
    static float[] shares(List<String[]> rows, int cols) {
        float[] w = new float[cols];
        float total = 0;
        for (int c = 0; c < cols; c++) {
            int longest = 4;
            for (String[] r : rows) if (c < r.length) longest = Math.max(longest, Math.min(40, plain(r[c]).length()));
            w[c] = (float) Math.sqrt(longest);
            total += w[c];
        }
        for (int c = 0; c < cols; c++) w[c] /= total;
        return w;
    }

    private static void table(StringBuilder x, List<String[]> rows) {
        int cols = columns(rows);
        float[] share = shares(rows, cols);
        String border = "w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"C9D3DC\"";
        x.append("<w:tbl><w:tblPr><w:tblW w:w=\"").append(TEXT_WIDTH).append("\" w:type=\"dxa\"/>")
                .append("<w:tblBorders><w:top ").append(border).append("/><w:left ").append(border)
                .append("/><w:bottom ").append(border).append("/><w:right ").append(border)
                .append("/><w:insideH ").append(border).append("/><w:insideV ").append(border).append("/></w:tblBorders>")
                .append("<w:tblLayout w:type=\"fixed\"/><w:tblCellMar><w:top w:w=\"60\" w:type=\"dxa\"/>")
                .append("<w:left w:w=\"110\" w:type=\"dxa\"/><w:bottom w:w=\"60\" w:type=\"dxa\"/>")
                .append("<w:right w:w=\"110\" w:type=\"dxa\"/></w:tblCellMar>")
                .append("<w:tblLook w:val=\"04A0\" w:firstRow=\"1\" w:lastRow=\"0\" w:firstColumn=\"0\" w:lastColumn=\"0\" w:noHBand=\"1\" w:noVBand=\"1\"/>")
                .append("</w:tblPr><w:tblGrid>");
        int[] widths = new int[cols];
        for (int c = 0; c < cols; c++) {
            widths[c] = Math.round(TEXT_WIDTH * share[c]);
            x.append("<w:gridCol w:w=\"").append(widths[c]).append("\"/>");
        }
        x.append("</w:tblGrid>");
        for (int r = 0; r < rows.size(); r++) {
            boolean header = r == 0 && rows.size() > 1;
            String[] row = rows.get(r);
            x.append("<w:tr>");
            if (header) x.append("<w:trPr><w:tblHeader/><w:cantSplit/></w:trPr>");
            else x.append("<w:trPr><w:cantSplit/></w:trPr>");
            for (int c = 0; c < cols; c++) {
                x.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(widths[c]).append("\" w:type=\"dxa\"/>");
                if (header) x.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"DDF3F8\"/>");
                else if (r % 2 == 0) x.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F7F9FB\"/>");
                x.append("</w:tcPr>");
                String cell = c < row.length ? row[c] : "";
                p(x, "<w:spacing w:before=\"20\" w:after=\"20\" w:line=\"264\" w:lineRule=\"auto\"/>",
                        runs(cell), header ? "<w:b/><w:color w:val=\"0B4F5A\"/><w:sz w:val=\"21\"/>" : "<w:sz w:val=\"21\"/>");
                x.append("</w:tc>");
            }
            x.append("</w:tr>");
        }
        x.append("</w:tbl><w:p><w:pPr><w:spacing w:after=\"80\"/></w:pPr></w:p>");
    }

    static String xml(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '"': b.append("&quot;"); break;
                default:
                    // Word no acepta caracteres de control.
                    if (c >= 0x20 || c == '\t') b.append(c);
            }
        }
        return b.toString();
    }

    private static void entry(ZipOutputStream zip, String name, String content) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    // ------------------------------------------------------------ PDF

    /** Dónde se dibujan las páginas: el PDF de verdad, o imágenes para probarlo. */
    interface Pages {
        Canvas start(int number, int w, int h);

        void finish();
    }

    static final class PdfPages implements Pages {
        final PdfDocument doc = new PdfDocument();
        PdfDocument.Page page;

        @Override
        public Canvas start(int number, int w, int h) {
            page = doc.startPage(new PdfDocument.PageInfo.Builder(w, h, number).create());
            return page.getCanvas();
        }

        @Override
        public void finish() {
            doc.finishPage(page);
        }
    }

    static void writePdf(Context ctx, List<Block> blocks, OutputStream out) throws Exception {
        PdfPages pages = new PdfPages();
        try {
            drawPdf(ctx, blocks, pages);
            pages.doc.writeTo(out);
        } finally {
            pages.doc.close();
        }
    }

    /** Un tipo de letra dentro de un texto, para las negritas y cursivas. */
    static final class FontSpan extends MetricAffectingSpan {
        final Typeface face;

        FontSpan(Typeface face) {
            this.face = face;
        }

        @Override
        public void updateDrawState(TextPaint p) {
            p.setTypeface(face);
        }

        @Override
        public void updateMeasureState(TextPaint p) {
            p.setTypeface(face);
        }
    }

    private static final int PAGE_W = 595, PAGE_H = 842, MARGIN = 56;
    private static final int INK = 0xFF1D2433, TEAL = 0xFF006B78, AMBER = 0xFFB8741A, CYAN = 0xFF2FB8D8,
            GRAY = 0xFF7F8AA0, LINE = 0xFFC9D3DC;

    /** Dibuja el documento página por página, en puntos (A4 = 595 x 842). */
    static int drawPdf(Context ctx, List<Block> blocks, Pages pages) {
        return new PdfLayout(ctx, blocks, pages).run();
    }

    private static final class PdfLayout {
        final Context ctx;
        final List<Block> blocks;
        final Pages pages;
        final int width = PAGE_W - MARGIN * 2;
        final float top = MARGIN + 6, bottom = PAGE_H - MARGIN - 6;
        final Typeface regular, bold, italic, boldItalic, display, displayMedium;
        final TextPaint footPaint, headPaint;
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        final String title;
        Canvas c;
        int page = 0;
        float y;

        PdfLayout(Context ctx, List<Block> blocks, Pages pages) {
            this.ctx = ctx;
            this.blocks = blocks;
            this.pages = pages;
            regular = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL);
            bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
            italic = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC);
            boldItalic = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC);
            display = Fonts.bold(ctx);
            displayMedium = Fonts.medium(ctx);
            footPaint = paint(8.5f, regular, GRAY);
            headPaint = paint(8.5f, displayMedium, GRAY);
            title = blocks.get(0).text;
        }

        TextPaint paint(float size, Typeface face, int color) {
            TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
            p.setTextSize(size);
            p.setColor(color);
            p.setTypeface(face);
            p.setTextLocale(new Locale("es", "CL"));
            return p;
        }

        CharSequence styled(String text, boolean baseBold) {
            SpannableStringBuilder s = new SpannableStringBuilder();
            for (Run r : runs(text)) {
                int start = s.length();
                s.append(r.text);
                boolean b = r.bold || baseBold;
                Typeface f = b && r.italic ? boldItalic : b ? bold : r.italic ? italic : null;
                if (f != null && s.length() > start) {
                    s.setSpan(new FontSpan(f), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            return s;
        }

        StaticLayout layout(CharSequence text, TextPaint p, int w, float spacing, boolean justify) {
            StaticLayout.Builder b = StaticLayout.Builder.obtain(text, 0, text.length(), p, Math.max(10, w))
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0, spacing)
                    .setIncludePad(false)
                    .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                    .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL);
            if (justify) b.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD);
            return b.build();
        }

        void newPage() {
            if (c != null) pages.finish();
            page++;
            c = pages.start(page, PAGE_W, PAGE_H);
            fill.setColor(CYAN);
            c.drawRect(0, 0, PAGE_W, 5, fill);
            fill.setColor(0xFFFFB547);
            c.drawRect(PAGE_W - 90, 0, PAGE_W, 5, fill);
            if (page > 1) {
                String t = TextUtilsEllipsize(title, headPaint, width - 40);
                c.drawText(t, MARGIN, MARGIN - 22, headPaint);
                fill.setColor(0xFFE4E9EE);
                c.drawRect(MARGIN, MARGIN - 14, PAGE_W - MARGIN, MARGIN - 13.4f, fill);
            }
            c.drawText("Hecho con Jueves", MARGIN, PAGE_H - 30, footPaint);
            String n = "Página " + page;
            c.drawText(n, PAGE_W - MARGIN - footPaint.measureText(n), PAGE_H - 30, footPaint);
            y = top;
        }

        String TextUtilsEllipsize(String t, TextPaint p, float w) {
            if (p.measureText(t) <= w) return t;
            String s = t;
            while (s.length() > 3 && p.measureText(s + "...") > w) s = s.substring(0, s.length() - 1);
            return s.trim() + "...";
        }

        /** Asegura espacio; si no cabe, página nueva. */
        boolean room(float h) {
            if (c == null || y + h > bottom) {
                newPage();
                return true;
            }
            return false;
        }

        /** Dibuja las líneas de un texto, pasando de página si hace falta. */
        void lines(StaticLayout l, float x, Runnable onLine) {
            for (int i = 0; i < l.getLineCount(); i++) {
                int lt = l.getLineTop(i), lb = l.getLineBottom(i);
                // Si quedan dos líneas o menos al final del párrafo, se van juntas a la otra página.
                float need = lb - lt;
                if (i == l.getLineCount() - 2) need = l.getLineBottom(i + 1) - lt;
                if (y + need > bottom) newPage();
                lineIndex = i;
                if (onLine != null) {
                    lineTop = y;
                    lineH = lb - lt;
                    onLine.run();
                }
                c.save();
                c.translate(x, y - lt);
                c.clipRect(0, lt, l.getWidth() + 4, lb);
                l.draw(c);
                c.restore();
                y += lb - lt;
            }
        }

        float lineTop, lineH;
        int lineIndex;

        int run() {
            TextPaint titleP = paint(25, display, TEAL);
            TextPaint dateP = paint(9.5f, regular, GRAY);
            TextPaint h1 = paint(15.5f, display, TEAL);
            TextPaint h2 = paint(12.5f, display, AMBER);
            TextPaint body = paint(11f, regular, INK);
            TextPaint note = paint(11f, regular, 0xFF21414A);
            TextPaint num = paint(11f, bold, TEAL);
            for (int i = 0; i < blocks.size(); i++) {
                Block b = blocks.get(i);
                switch (b.kind) {
                    case TITLE: {
                        if (c == null) newPage();
                        y += 6;
                        StaticLayout l = layout(styled(b.text, false), titleP, width, 1.08f, false);
                        lines(l, MARGIN, null);
                        y += 6;
                        StaticLayout d = layout(today(), dateP, width, 1f, false);
                        lines(d, MARGIN, null);
                        y += 9;
                        fill.setColor(CYAN);
                        c.drawRect(MARGIN, y, MARGIN + 110, y + 3, fill);
                        fill.setColor(0xFFFFB547);
                        c.drawRect(MARGIN + 110, y, MARGIN + 160, y + 3, fill);
                        y += 24;
                        break;
                    }
                    case H1:
                    case H2: {
                        boolean big = b.kind == H1;
                        StaticLayout l = layout(styled(b.text, false), big ? h1 : h2, width, 1.08f, false);
                        float before = big ? 18 : 12;
                        // Un título no se queda solo al final de la página: pide espacio para unas líneas más.
                        if (!room(before + l.getHeight() + 46)) y += before;
                        lines(l, MARGIN, null);
                        if (big) {
                            fill.setColor(0xFFDDEFF3);
                            c.drawRect(MARGIN, y + 3, PAGE_W - MARGIN, y + 3.8f, fill);
                            y += 10;
                        } else {
                            y += 5;
                        }
                        break;
                    }
                    case BULLET:
                    case NUM: {
                        int indent = 20;
                        StaticLayout l = layout(styled(b.text, false), body, width - indent, 1.28f, false);
                        room(Math.min(l.getHeight(), 30) + 3);
                        if (y > top) y += 3;
                        final Block item = b;
                        final StaticLayout lay = l;
                        lines(l, MARGIN + indent, () -> {
                            if (lineIndex != 0) return;
                            float base = lineTop + lay.getLineBaseline(0) - lay.getLineTop(0);
                            if (item.kind == BULLET) {
                                fill.setColor(CYAN);
                                c.drawCircle(MARGIN + 7, base - body.getTextSize() * 0.33f, 2.3f, fill);
                            } else {
                                String n = item.number + ".";
                                c.drawText(n, MARGIN + 14 - num.measureText(n), base, num);
                            }
                        });
                        y += 2;
                        break;
                    }
                    case NOTE: {
                        int pad = 11;
                        StaticLayout l = layout(styled(b.text, false), note, width - pad * 2 - 4, 1.25f, false);
                        room(Math.min(l.getHeight(), 40) + pad * 2 + 8);
                        y += 6;
                        float boxTop = y;
                        drawBox(boxTop, pad);
                        y += pad;
                        lines(l, MARGIN + pad + 4, () -> drawBox(lineTop, lineH + 0.5f));
                        drawBox(y, pad);
                        y += pad + 10;
                        break;
                    }
                    case TABLE:
                        table(b.rows);
                        break;
                    default: {
                        StaticLayout l = layout(styled(b.text, false), body, width, 1.3f, true);
                        if (c == null) newPage();
                        else if (y + Math.min(l.getHeight(), 2 * l.getLineBottom(0)) > bottom) newPage();
                        else y += 7;
                        lines(l, MARGIN, null);
                    }
                }
            }
            if (c != null) pages.finish();
            return page;
        }

        void drawBox(float from, float h) {
            fill.setColor(0xFFE8F6FA);
            c.drawRect(MARGIN, from, PAGE_W - MARGIN, from + h, fill);
            fill.setColor(CYAN);
            c.drawRect(MARGIN, from, MARGIN + 3, from + h, fill);
        }

        void table(List<String[]> rows) {
            int cols = columns(rows);
            float[] share = shares(rows, cols);
            TextPaint cellP = paint(10f, regular, INK);
            float pad = 5;
            float[] xs = new float[cols + 1];
            xs[0] = MARGIN;
            for (int i = 0; i < cols; i++) xs[i + 1] = xs[i] + width * share[i];
            xs[cols] = PAGE_W - MARGIN;
            Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
            line.setColor(LINE);
            line.setStrokeWidth(0.6f);
            line.setStyle(Paint.Style.STROKE);
            List<StaticLayout[]> laid = new ArrayList<>();
            List<Float> heights = new ArrayList<>();
            for (int r = 0; r < rows.size(); r++) {
                String[] row = rows.get(r);
                boolean header = r == 0 && rows.size() > 1;
                StaticLayout[] cells = new StaticLayout[cols];
                float h = 0;
                for (int i = 0; i < cols; i++) {
                    String t = i < row.length ? row[i] : "";
                    cells[i] = layout(styled(t, header), cellP, (int) (xs[i + 1] - xs[i] - pad * 2), 1.18f, false);
                    h = Math.max(h, cells[i].getHeight());
                }
                laid.add(cells);
                heights.add(h + pad * 2);
            }
            boolean hasHeader = rows.size() > 1;
            room(heights.get(0) + (hasHeader && heights.size() > 1 ? heights.get(1) : 0) + 8);
            y += 8;
            for (int r = 0; r < laid.size(); r++) {
                float h = heights.get(r);
                if (y + h > bottom) {
                    newPage();
                    if (hasHeader && r > 0) drawRow(laid.get(0), heights.get(0), xs, pad, true, 0, line);
                }
                drawRow(laid.get(r), h, xs, pad, hasHeader && r == 0, r, line);
            }
            y += 10;
        }

        void drawRow(StaticLayout[] cells, float h, float[] xs, float pad, boolean header, int r, Paint line) {
            RectF box = new RectF(xs[0], y, xs[xs.length - 1], y + h);
            if (header) {
                fill.setColor(0xFFDDF3F8);
                c.drawRect(box, fill);
            } else if (r % 2 == 0) {
                fill.setColor(0xFFF7F9FB);
                c.drawRect(box, fill);
            }
            for (int i = 0; i < cells.length; i++) {
                c.save();
                c.translate(xs[i] + pad, y + pad);
                if (header) {
                    // El encabezado va en el color de los títulos.
                    cells[i].getPaint().setColor(0xFF0B4F5A);
                }
                cells[i].draw(c);
                cells[i].getPaint().setColor(INK);
                c.restore();
            }
            c.drawRect(box, line);
            for (int i = 1; i < xs.length - 1; i++) c.drawLine(xs[i], y, xs[i], y + h, line);
            y += h;
        }
    }
}
