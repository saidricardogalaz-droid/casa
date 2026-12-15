package com.jueves.asistente;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Presentaciones de PowerPoint (.pptx) hechas a mano en OpenXML, con el mismo diseño que Jueves en el PC:
 * portada oscura, diapositivas claras con distintos diseños (lista, tarjetas, dos columnas, cifra grande,
 * cita, gráfico) y gráficos reales de PowerPoint (barras, líneas y anillo) que se pueden editar.
 */
final class Slides {

    static final String MIME = "application/vnd.openxmlformats-officedocument.presentationml.presentation";

    static final class Chart {
        String kind = "bar", unit = "", title = "";
        List<String> labels = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<List<Double>> values = new ArrayList<>();
    }

    static final class Slide {
        String type = "bullets", title = "", text = "", number = "", author = "", leftTitle = "", rightTitle = "";
        List<String> bullets = new ArrayList<>(), left = new ArrayList<>(), right = new ArrayList<>();
        Chart chart;
    }

    static final class Deck {
        String title = "", subtitle = "", kicker = "", coverPrompt = "";
        List<Slide> items = new ArrayList<>();
        byte[] cover;
    }

    private Slides() {
    }

    // ------------------------------------------------------------ lo que se le pide a Gemini

    static final String PROMPT =
            "Armas presentaciones de PowerPoint en español neutro que se ven profesionales y bien pensadas, no hechas a la ligera. Sin guion largo. "
            + "Responde SOLO con un JSON válido, sin texto antes ni después, con esta forma: "
            + "{\"title\":\"\",\"subtitle\":\"\",\"kicker\":\"tema en 1 a 3 palabras\",\"cover_image\":\"descripción en inglés de una foto o ilustración para la portada, sin texto\",\"slides\":[...]} "
            + "Cada diapositiva tiene \"type\" y sus campos: "
            + "bullets: {\"title\",\"bullets\":[3 a 5 frases cortas con datos concretos]}; "
            + "cards: {\"title\",\"bullets\":[3 elementos con forma «Nombre: explicación corta»]}; "
            + "two: {\"title\",\"left_title\",\"left\":[...],\"right_title\",\"right\":[...]} para comparar; "
            + "big: {\"title\",\"number\":\"una cifra corta como 71 % o 1969\",\"text\":\"qué significa, una frase\"}; "
            + "chart: {\"title\",\"text\":\"la conclusión del gráfico en una frase\",\"chart\":{\"kind\":\"bar|line|pie\",\"unit\":\"\",\"labels\":[...],\"series\":[{\"name\":\"\",\"values\":[números]}]}} solo con datos reales y conocidos, nunca inventados; pie lleva una sola serie; "
            + "quote: {\"text\":\"cita textual real\",\"author\":\"\"}; "
            + "end: {\"title\":\"Conclusión o Gracias\",\"bullets\":[2 o 3 ideas para recordar]}. "
            + "Haz de 7 a 11 diapositivas (o las que pida la persona), variando los tipos para que no sean todas listas; usa chart cuando haya datos de verdad y termina con end. "
            + "Textos cortos: títulos de máximo 7 palabras y viñetas de máximo 16 palabras. Si un dato no es seguro, no lo pongas.";

    /** Para un gráfico suelto (una imagen). */
    static final String CHART_PROMPT =
            "Preparas los datos de un gráfico en español neutro. Responde SOLO con un JSON válido, sin texto antes ni después: "
            + "{\"title\":\"título corto\",\"text\":\"la conclusión en una frase\",\"source\":\"de dónde vienen los datos, en pocas palabras\","
            + "\"kind\":\"bar|line|pie\",\"unit\":\"\",\"labels\":[...],\"series\":[{\"name\":\"\",\"values\":[números]}]} "
            + "Elige el tipo que mejor cuenta la historia: line para cosas en el tiempo, pie para partes de un total (una sola serie), bar para comparar. "
            + "Usa datos reales y conocidos, nunca inventados; si la persona da los datos, usa los suyos tal cual. "
            + "Entre 3 y 12 etiquetas cortas y hasta 4 series.";

    private static String clean(String s) {
        return Doc.clean(s == null ? "" : s).replace("—", ", ").replace("–", "-").trim();
    }

    private static JSONObject parseObject(String json) throws Exception {
        int a = json.indexOf('{'), b = json.lastIndexOf('}');
        if (a < 0 || b <= a) throw new Gemini.GeminiException("No me salió bien. Prueba pedírmelo otra vez.");
        return new JSONObject(json.substring(a, b + 1));
    }

    private static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            String s = clean(a.optString(i, ""));
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    static Chart chartFrom(JSONObject c) {
        if (c == null) return null;
        Chart ch = new Chart();
        ch.kind = c.optString("kind", "bar").toLowerCase(Locale.ROOT);
        ch.unit = clean(c.optString("unit", ""));
        ch.title = clean(c.optString("title", ""));
        ch.labels = strings(c.optJSONArray("labels"));
        JSONArray series = c.optJSONArray("series");
        if (series != null) {
            for (int i = 0; i < series.length(); i++) {
                JSONObject se = series.optJSONObject(i);
                if (se == null) continue;
                JSONArray v = se.optJSONArray("values");
                List<Double> vals = new ArrayList<>();
                if (v != null) {
                    for (int k = 0; k < v.length(); k++) {
                        Object o = v.opt(k);
                        double d = Double.NaN;
                        if (o instanceof Number) d = ((Number) o).doubleValue();
                        else if (o != null) {
                            try {
                                d = Double.parseDouble(o.toString().replace(",", ".").replaceAll("[^0-9.eE+-]", ""));
                            } catch (NumberFormatException ignored) {
                            }
                        }
                        vals.add(d);
                    }
                }
                ch.names.add(clean(se.optString("name", "")));
                ch.values.add(vals);
            }
        }
        return fix(ch) ? ch : null;
    }

    static Deck fromJson(String json, String fallbackTitle) throws Exception {
        JSONObject o = parseObject(json);
        Deck d = new Deck();
        d.title = clean(o.optString("title", ""));
        d.subtitle = clean(o.optString("subtitle", ""));
        d.kicker = clean(o.optString("kicker", ""));
        d.coverPrompt = o.optString("cover_image", "").trim();
        if (d.title.isEmpty()) d.title = Creator.capital(fallbackTitle);
        JSONArray slides = o.optJSONArray("slides");
        if (slides != null) {
            for (int i = 0; i < slides.length(); i++) {
                JSONObject s = slides.optJSONObject(i);
                if (s == null) continue;
                Slide x = new Slide();
                x.type = s.optString("type", "bullets").toLowerCase(Locale.ROOT);
                x.title = clean(s.optString("title", ""));
                x.text = clean(s.optString("text", ""));
                x.number = clean(s.optString("number", ""));
                x.author = clean(s.optString("author", ""));
                x.leftTitle = clean(s.optString("left_title", ""));
                x.rightTitle = clean(s.optString("right_title", ""));
                x.bullets = strings(s.optJSONArray("bullets"));
                x.left = strings(s.optJSONArray("left"));
                x.right = strings(s.optJSONArray("right"));
                x.chart = chartFrom(s.optJSONObject("chart"));
                if (x.type.equals("chart") && x.chart == null) x.type = "bullets";
                if (x.type.equals("two") && (x.left.isEmpty() || x.right.isEmpty())) {
                    x.type = "bullets";
                    x.bullets = new ArrayList<>(x.left);
                    x.bullets.addAll(x.right);
                }
                if (x.type.equals("big") && x.number.isEmpty()) x.type = "bullets";
                if (x.type.equals("quote") && x.text.isEmpty()) continue;
                boolean list = x.type.equals("bullets") || x.type.equals("cards");
                if (list && x.bullets.isEmpty() && !x.text.isEmpty()) x.bullets.add(x.text);
                if (list && x.bullets.isEmpty()) continue;
                if (x.type.equals("cards") && (x.bullets.size() < 2 || x.bullets.size() > 4)) x.type = "bullets";
                if (x.bullets.size() > 6) x.bullets = new ArrayList<>(x.bullets.subList(0, 6));
                d.items.add(x);
            }
        }
        if (d.items.isEmpty()) throw new Gemini.GeminiException("No me salió bien la presentación. Prueba pedírmela otra vez.");
        return d;
    }

    /**
     * Sin Gemini: arma la presentación desde un texto con formato de Doc (por ejemplo, un artículo de
     * Wikipedia): cada sección es una diapositiva con sus ideas principales.
     */
    static Deck fromText(String text, String fallbackTitle) {
        List<Doc.Block> blocks = Doc.parse(text, fallbackTitle);
        Deck d = new Deck();
        d.title = clean(blocks.get(0).text);
        d.kicker = "Resumen";
        d.subtitle = "Lo principal sobre " + d.title.toLowerCase(TextTools.ES);
        Slide cur = null;
        List<String> intro = new ArrayList<>();
        for (int i = 1; i < blocks.size(); i++) {
            Doc.Block b = blocks.get(i);
            if (b.kind == Doc.H1 || b.kind == Doc.H2) {
                if (cur != null && !cur.bullets.isEmpty()) d.items.add(cur);
                if (d.items.size() >= 8) break;
                cur = new Slide();
                cur.title = clean(Doc.plain(b.text));
                continue;
            }
            if (b.kind == Doc.TABLE || b.kind == Doc.TITLE) continue;
            List<String> target = cur == null ? intro : cur.bullets;
            if (target.size() >= 5) continue;
            String plain = clean(Doc.plain(b.text));
            if (b.kind == Doc.PARA || b.kind == Doc.NOTE) {
                for (String sentence : plain.split("(?<=[.!?])\\s+")) {
                    if (target.size() >= (b.kind == Doc.PARA ? 4 : 5)) break;
                    String t = sentence.trim();
                    if (t.length() < 25) continue;
                    if (t.length() > 150) t = t.substring(0, t.lastIndexOf(' ', 147) > 60 ? t.lastIndexOf(' ', 147) : 147) + "…";
                    target.add(t);
                }
            } else if (!plain.isEmpty()) {
                target.add(plain.length() > 150 ? plain.substring(0, 147) + "…" : plain);
            }
        }
        if (cur != null && !cur.bullets.isEmpty() && d.items.size() < 9) d.items.add(cur);
        if (!intro.isEmpty()) {
            Slide first = new Slide();
            first.title = "Qué es";
            first.bullets = take(intro, 4);
            d.items.add(0, first);
        }
        Slide end = new Slide();
        end.type = "end";
        end.title = "Para recordar";
        for (Slide s : d.items) if (!s.bullets.isEmpty() && end.bullets.size() < 3) end.bullets.add(s.bullets.get(0));
        d.items.add(end);
        return d;
    }

    /** Deja el gráfico coherente: mismas cantidades, sin valores vacíos. false si no sirve. */
    static boolean fix(Chart c) {
        if (!c.kind.equals("line") && !c.kind.equals("pie")) c.kind = "bar";
        List<String> names = new ArrayList<>();
        List<List<Double>> vals = new ArrayList<>();
        int max = c.kind.equals("pie") ? 1 : 4;
        for (int i = 0; i < c.values.size() && vals.size() < max; i++) {
            List<Double> v = c.values.get(i);
            boolean any = false;
            for (Double d : v) if (d != null && !d.isNaN()) any = true;
            if (!any) continue;
            names.add(i < c.names.size() ? c.names.get(i) : "");
            vals.add(v);
        }
        if (vals.isEmpty()) return false;
        int longest = 0;
        for (List<Double> v : vals) longest = Math.max(longest, v.size());
        int n = Math.min(c.labels.isEmpty() ? longest : c.labels.size(), 16);
        while (c.labels.size() < n) c.labels.add(String.valueOf(c.labels.size() + 1));
        c.labels = new ArrayList<>(c.labels.subList(0, n));
        for (int i = 0; i < vals.size(); i++) {
            List<Double> v = new ArrayList<>();
            for (int k = 0; k < n; k++) {
                Double d = k < vals.get(i).size() ? vals.get(i).get(k) : null;
                v.add(d == null || d.isNaN() ? 0d : d);
            }
            vals.set(i, v);
            if (names.get(i).isEmpty()) names.set(i, "Serie " + (i + 1));
        }
        c.names = names;
        c.values = vals;
        if (c.kind.equals("pie")) {
            for (double d : vals.get(0)) {
                if (d < 0) {
                    c.kind = "bar";
                    break;
                }
            }
        }
        return n >= 2;
    }

    // ------------------------------------------------------------ diseño

    private static final long W = 12192000, H = 6858000, M = 640080;   // 16:9 y margen de 0,7"
    private static final String DARK = "0B1620", DARK2 = "12222E", INK = "14202A", SOFT = "5B6B78", PAPER = "F6F8FA",
            CARD = "FFFFFF", ACCENT = "0E9DB8", ACCENT2 = "E89B2F", LINE = "DCE3E8", ICE = "7AD7F0";
    static final String[] SERIES = {ACCENT, ACCENT2, "3F5B73", "6CC5A0", "B5677D", "8E9AA6"};
    private static final String FONT = "Segoe UI", FONT_B = "Segoe UI Semibold";

    private static final String NS = "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" "
            + "xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\"";
    private static final String HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    private static final String GROUP = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>"
            + "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/>"
            + "<a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>";
    private static final String EMPTY_TREE = "<p:spTree>" + GROUP + "</p:spTree>";

    static void write(Deck d, OutputStream os) throws Exception {
        ZipOutputStream zip = new ZipOutputStream(os);
        List<String> slides = new ArrayList<>();
        List<String> charts = new ArrayList<>();
        int n = 0;
        String coverExt = null;

        // portada
        {
            n++;
            List<String> rels = new ArrayList<>();
            String img = null;
            if (d.cover != null && d.cover.length > 1000) {
                coverExt = (d.cover[0] & 0xFF) == 0x89 ? "png" : "jpeg";
                rels.add(rel("rId2", "image", "../media/image1." + coverExt));
                img = "rId2";
            }
            entry(zip, "ppt/slides/slide" + n + ".xml", coverXml(d, img));
            entry(zip, "ppt/slides/_rels/slide" + n + ".xml.rels", slideRels(rels));
            slides.add("slide" + n);
        }
        for (Slide s : d.items) {
            n++;
            List<String> rels = new ArrayList<>();
            String chartRel = null;
            if (s.type.equals("chart") && s.chart != null) {
                String cn = "chart" + (charts.size() + 1);
                charts.add(cn);
                entry(zip, "ppt/charts/" + cn + ".xml", chartXml(s.chart));
                rels.add(rel("rId2", "chart", "../charts/" + cn + ".xml"));
                chartRel = "rId2";
            }
            entry(zip, "ppt/slides/slide" + n + ".xml", slideXml(s, n, chartRel));
            entry(zip, "ppt/slides/_rels/slide" + n + ".xml.rels", slideRels(rels));
            slides.add("slide" + n);
        }
        if (coverExt != null) {
            ZipEntry e = new ZipEntry("ppt/media/image1." + coverExt);
            e.setMethod(ZipEntry.STORED);
            e.setSize(d.cover.length);
            CRC32 crc = new CRC32();
            crc.update(d.cover);
            e.setCrc(crc.getValue());
            zip.putNextEntry(e);
            zip.write(d.cover);
            zip.closeEntry();
        }

        StringBuilder ct = new StringBuilder(HEAD
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Default Extension=\"png\" ContentType=\"image/png\"/><Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>"
                + over("/ppt/presentation.xml", "presentationml.presentation.main+xml")
                + over("/ppt/slideMasters/slideMaster1.xml", "presentationml.slideMaster+xml")
                + over("/ppt/slideLayouts/slideLayout1.xml", "presentationml.slideLayout+xml")
                + over("/ppt/theme/theme1.xml", "theme+xml")
                + over("/ppt/presProps.xml", "presentationml.presProps+xml")
                + over("/ppt/viewProps.xml", "presentationml.viewProps+xml")
                + over("/ppt/tableStyles.xml", "presentationml.tableStyles+xml")
                + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>"
                + over("/docProps/app.xml", "extended-properties+xml"));
        for (String s : slides) ct.append(over("/ppt/slides/" + s + ".xml", "presentationml.slide+xml"));
        for (String c : charts) ct.append(over("/ppt/charts/" + c + ".xml", "drawingml.chart+xml"));
        ct.append("</Types>");
        entry(zip, "[Content_Types].xml", ct.toString());

        entry(zip, "_rels/.rels", rels(
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"ppt/presentation.xml\"/>"
                        + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                        + "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties\" Target=\"docProps/app.xml\"/>"));
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        String now = iso.format(new Date());
        entry(zip, "docProps/core.xml", HEAD + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" "
                + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" "
                + "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"><dc:title>" + x(d.title) + "</dc:title>"
                + "<dc:creator>Jueves</dc:creator><dcterms:created xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:created>"
                + "<dcterms:modified xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:modified></cp:coreProperties>");
        entry(zip, "docProps/app.xml", HEAD + "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\">"
                + "<Application>Jueves</Application><Slides>" + slides.size() + "</Slides></Properties>");

        StringBuilder pr = new StringBuilder(rel("rId1", "slideMaster", "slideMasters/slideMaster1.xml"));
        for (int i = 0; i < slides.size(); i++) pr.append(rel("rId" + (i + 10), "slide", "slides/" + slides.get(i) + ".xml"));
        pr.append(rel("rId2", "theme", "theme/theme1.xml")).append(rel("rId3", "presProps", "presProps.xml"))
                .append(rel("rId4", "viewProps", "viewProps.xml")).append(rel("rId5", "tableStyles", "tableStyles.xml"));
        entry(zip, "ppt/_rels/presentation.xml.rels", rels(pr.toString()));

        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < slides.size(); i++) ids.append("<p:sldId id=\"").append(256 + i).append("\" r:id=\"rId").append(i + 10).append("\"/>");
        entry(zip, "ppt/presentation.xml", HEAD + "<p:presentation " + NS + " saveSubsetFonts=\"1\">"
                + "<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:sldIdLst>" + ids
                + "</p:sldIdLst><p:sldSz cx=\"" + W + "\" cy=\"" + H + "\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>");
        entry(zip, "ppt/presProps.xml", HEAD + "<p:presentationPr " + NS + "/>");
        entry(zip, "ppt/viewProps.xml", HEAD + "<p:viewPr " + NS + "><p:normalViewPr><p:restoredLeft sz=\"15620\"/>"
                + "<p:restoredTop sz=\"94660\"/></p:normalViewPr><p:gridSpacing cx=\"76200\" cy=\"76200\"/></p:viewPr>");
        entry(zip, "ppt/tableStyles.xml", HEAD + "<a:tblStyleLst xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
                + "def=\"{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}\"/>");
        entry(zip, "ppt/slideMasters/slideMaster1.xml", HEAD + "<p:sldMaster " + NS + "><p:cSld><p:bg><p:bgPr><a:solidFill>"
                + "<a:srgbClr val=\"" + PAPER + "\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>" + EMPTY_TREE + "</p:cSld>"
                + "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" "
                + "accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>"
                + "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst>"
                + "<p:txStyles><p:titleStyle><a:lvl1pPr><a:defRPr sz=\"3600\"><a:solidFill><a:schemeClr val=\"tx1\"/></a:solidFill>"
                + "<a:latin typeface=\"+mj-lt\"/></a:defRPr></a:lvl1pPr></p:titleStyle><p:bodyStyle><a:lvl1pPr><a:defRPr sz=\"2000\">"
                + "<a:solidFill><a:schemeClr val=\"tx1\"/></a:solidFill><a:latin typeface=\"+mn-lt\"/></a:defRPr></a:lvl1pPr></p:bodyStyle>"
                + "<p:otherStyle><a:lvl1pPr><a:defRPr sz=\"1800\"><a:solidFill><a:schemeClr val=\"tx1\"/></a:solidFill>"
                + "<a:latin typeface=\"+mn-lt\"/></a:defRPr></a:lvl1pPr></p:otherStyle></p:txStyles></p:sldMaster>");
        entry(zip, "ppt/slideMasters/_rels/slideMaster1.xml.rels", rels(rel("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml")
                + rel("rId2", "theme", "../theme/theme1.xml")));
        entry(zip, "ppt/slideLayouts/slideLayout1.xml", HEAD + "<p:sldLayout " + NS + " type=\"blank\" preserve=\"1\">"
                + "<p:cSld name=\"En blanco\">" + EMPTY_TREE + "</p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>");
        entry(zip, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", rels(rel("rId1", "slideMaster", "../slideMasters/slideMaster1.xml")));
        entry(zip, "ppt/theme/theme1.xml", themeXml());
        zip.finish();
    }

    private static String over(String part, String type) {
        return "<Override PartName=\"" + part + "\" ContentType=\"application/vnd.openxmlformats-officedocument." + type + "\"/>";
    }

    private static void entry(ZipOutputStream zip, String name, String content) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String rels(String inner) {
        return HEAD + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" + inner + "</Relationships>";
    }

    private static String rel(String id, String type, String target) {
        return "<Relationship Id=\"" + id + "\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/"
                + type + "\" Target=\"" + target + "\"/>";
    }

    private static String slideRels(List<String> more) {
        StringBuilder b = new StringBuilder(rel("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"));
        for (String s : more) b.append(s);
        return rels(b.toString());
    }

    static String x(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : (s == null ? "" : s).toCharArray()) {
            if (c == '<') sb.append("&lt;");
            else if (c == '>') sb.append("&gt;");
            else if (c == '&') sb.append("&amp;");
            else if (c == '"') sb.append("&quot;");
            else if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') continue;
            else sb.append(c);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ piezas de una diapositiva

    private static final Pattern NAMED = Pattern.compile("^([^:]{2,40}):\\s+(.+)$");

    private static final class Tree {
        final StringBuilder sb = new StringBuilder();
        int id = 2;

        Tree rect(long x, long y, long w, long h, String fill) {
            return rect(x, y, w, h, fill, "rect", 0, null, 100);
        }

        Tree rect(long x, long y, long w, long h, String fill, String geom, int adj, String line, int alpha) {
            String av = adj > 0 ? "<a:avLst><a:gd name=\"adj\" fmla=\"val " + adj + "\"/></a:avLst>" : "<a:avLst/>";
            String a = alpha < 100 ? "<a:alpha val=\"" + alpha * 1000 + "\"/>" : "";
            String fl = fill == null ? "<a:noFill/>" : "<a:solidFill><a:srgbClr val=\"" + fill + "\">" + a + "</a:srgbClr></a:solidFill>";
            String ln = line == null ? "<a:ln><a:noFill/></a:ln>"
                    : "<a:ln w=\"19050\"><a:solidFill><a:srgbClr val=\"" + line + "\">" + a + "</a:srgbClr></a:solidFill></a:ln>";
            int i = id++;
            sb.append("<p:sp><p:nvSpPr><p:cNvPr id=\"").append(i).append("\" name=\"Forma ").append(i)
                    .append("\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x=\"").append(x).append("\" y=\"").append(y)
                    .append("\"/><a:ext cx=\"").append(w).append("\" cy=\"").append(h).append("\"/></a:xfrm><a:prstGeom prst=\"")
                    .append(geom).append("\">").append(av).append("</a:prstGeom>").append(fl).append(ln).append("</p:spPr></p:sp>");
            return this;
        }

        Tree text(long x, long y, long w, long h, List<String> paras, int size, String color, boolean bold) {
            return text(x, y, w, h, paras, size, color, bold, "l", "t", false, 0, false, null, 0);
        }

        Tree text(long x, long y, long w, long h, List<String> paras, int size, String color, boolean bold, String align,
                  String anchor, boolean bullets, int spaceAfter, boolean italic, String font, int lineSpacing) {
            int i = id++;
            sb.append("<p:sp><p:nvSpPr><p:cNvPr id=\"").append(i).append("\" name=\"Texto ").append(i)
                    .append("\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x=\"").append(x)
                    .append("\" y=\"").append(y).append("\"/><a:ext cx=\"").append(w).append("\" cy=\"").append(h)
                    .append("\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/></p:spPr><p:txBody>")
                    .append("<a:bodyPr wrap=\"square\" lIns=\"0\" tIns=\"0\" rIns=\"0\" bIns=\"0\" anchor=\"").append(anchor)
                    .append("\"><a:noAutofit/></a:bodyPr><a:lstStyle/>");
            String face = font != null ? font : bold ? FONT_B : FONT;
            for (String p : paras) {
                sb.append("<a:p><a:pPr algn=\"").append(align).append('"')
                        .append(bullets ? " marL=\"342900\" indent=\"-342900\"" : "").append('>');
                if (lineSpacing > 0) sb.append("<a:lnSpc><a:spcPct val=\"").append(lineSpacing * 1000).append("\"/></a:lnSpc>");
                if (spaceAfter > 0) sb.append("<a:spcAft><a:spcPts val=\"").append(spaceAfter * 100).append("\"/></a:spcAft>");
                if (bullets) sb.append("<a:buClr><a:srgbClr val=\"" + ACCENT + "\"/></a:buClr><a:buSzPct val=\"110000\"/>"
                        + "<a:buFont typeface=\"Arial\"/><a:buChar char=\"•\"/>");
                else sb.append("<a:buNone/>");
                sb.append("</a:pPr>");
                Matcher m = bullets ? NAMED.matcher(p) : null;
                if (m != null && m.matches()) {
                    run(m.group(1) + ": ", size, color, true, italic, FONT_B);
                    run(m.group(2), size, color, false, italic, face);
                } else {
                    run(p, size, color, bold, italic, face);
                }
                sb.append("</a:p>");
            }
            sb.append("</p:txBody></p:sp>");
            return this;
        }

        void run(String t, int size, String color, boolean bold, boolean italic, String face) {
            sb.append("<a:r><a:rPr lang=\"es-CL\" sz=\"").append(size * 100).append('"').append(bold ? " b=\"1\"" : "")
                    .append(italic ? " i=\"1\"" : "").append(" dirty=\"0\"><a:solidFill><a:srgbClr val=\"").append(color)
                    .append("\"/></a:solidFill><a:latin typeface=\"").append(face).append("\"/><a:cs typeface=\"").append(face)
                    .append("\"/></a:rPr><a:t>").append(x(t)).append("</a:t></a:r>");
        }

        Tree picture(String rel, long x, long y, long w, long h, int cl, int ct, int cr, int cb) {
            int i = id++;
            sb.append("<p:pic><p:nvPicPr><p:cNvPr id=\"").append(i).append("\" name=\"Imagen ").append(i)
                    .append("\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr><p:blipFill>")
                    .append("<a:blip r:embed=\"").append(rel).append("\"/><a:srcRect l=\"").append(cl).append("\" t=\"").append(ct)
                    .append("\" r=\"").append(cr).append("\" b=\"").append(cb).append("\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>")
                    .append("<p:spPr><a:xfrm><a:off x=\"").append(x).append("\" y=\"").append(y).append("\"/><a:ext cx=\"").append(w)
                    .append("\" cy=\"").append(h).append("\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic>");
            return this;
        }

        Tree chartFrame(String rel, long x, long y, long w, long h) {
            int i = id++;
            sb.append("<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"").append(i).append("\" name=\"Gráfico ").append(i)
                    .append("\"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x=\"").append(x).append("\" y=\"")
                    .append(y).append("\"/><a:ext cx=\"").append(w).append("\" cy=\"").append(h).append("\"/></p:xfrm><a:graphic>")
                    .append("<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/chart\">")
                    .append("<c:chart xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\" r:id=\"").append(rel)
                    .append("\"/></a:graphicData></a:graphic></p:graphicFrame>");
            return this;
        }

        String xml(String bg) {
            return HEAD + "<p:sld " + NS + "><p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"" + bg + "\"/></a:solidFill>"
                    + "<a:effectLst/></p:bgPr></p:bg><p:spTree>" + GROUP + sb + "</p:spTree></p:cSld>"
                    + "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr><p:transition spd=\"med\"><p:fade/></p:transition></p:sld>";
        }
    }

    private static List<String> one(String s) {
        List<String> l = new ArrayList<>();
        l.add(s);
        return l;
    }

    private static List<String> take(List<String> l, int n) {
        return l.size() <= n ? l : new ArrayList<>(l.subList(0, n));
    }

    /** Tamaño de letra según el largo, para que nada se salga del cuadro. */
    static int fit(String s, int big, int small, int longLen) {
        int n = s == null ? 0 : s.length();
        if (n <= longLen / 2) return big;
        if (n >= longLen) return small;
        return big - (big - small) * (n - longLen / 2) / (longLen / 2);
    }

    static int fitList(List<String> items, int big, int small) {
        int total = items.size() * 25;
        for (String i : items) total += i.length();
        if (total < 160) return big;
        if (total > 520) return small;
        return big - (big - small) * (total - 160) / 360;
    }

    private static String coverXml(Deck d, String img) {
        Tree t = new Tree();
        long textW = img != null ? 6000000 : W - 2 * M - 1200000;
        if (img != null) {
            // foto a la derecha, recortada sin deformarla
            long px = 6700000, pw = W - px;
            int[] wh = imageSize(d.cover);
            int cl = 0, cr = 0, ct = 0, cb = 0;
            if (wh[0] > 0 && wh[1] > 0) {
                double box = (double) pw / H, pic = (double) wh[0] / wh[1];
                if (pic > box) cl = cr = (int) ((1 - box / pic) / 2 * 100000);
                else ct = cb = (int) ((1 - pic / box) / 2 * 100000);
            }
            t.picture(img, px, 0, pw, H, cl, ct, cr, cb);
            t.rect(px, 0, 900000, H, DARK, "rect", 0, null, 55);
            t.rect(px - 2, 0, 38100, H, ACCENT);
        } else {
            // anillos que recuerdan al planeta de Jueves
            t.rect(8100000, 1300000, 4800000, 4800000, null, "ellipse", 0, ACCENT, 35);
            t.rect(8700000, 1900000, 3600000, 3600000, null, "ellipse", 0, ICE, 22);
            t.rect(9700000, 2900000, 1600000, 1600000, ACCENT, "ellipse", 0, null, 18);
            t.rect(9300000, 3500000, 3000000, 30000, ACCENT2, "rect", 0, null, 70);
        }
        t.rect(M, 1950000, 720000, 54000, ACCENT);
        if (!d.kicker.isEmpty()) t.text(M, 1500000, textW, 380000, one(d.kicker.toUpperCase(TextTools.ES)), 14, ICE, true);
        t.text(M, 2200000, textW, 2000000, one(d.title), fit(d.title, 48, 34, 70), "FFFFFF", true, "l", "t", false, 0, false, null, 92);
        if (!d.subtitle.isEmpty()) t.text(M, 4350000, textW, 900000, one(d.subtitle), 18, "B9C6CF", false);
        t.text(M, H - 900000, textW, 400000, one(new SimpleDateFormat("d 'de' MMMM 'de' yyyy", TextTools.ES).format(new Date())),
                12, "7F93A1", false);
        return t.xml(DARK);
    }

    private static void header(Tree t, String title, int n) {
        t.rect(M, 560000, 520000, 45720, ACCENT);
        t.text(M, 700000, W - 2 * M, 900000, one(title), fit(title, 32, 26, 60), INK, true);
        t.text(W - M - 1200000, H - 520000, 1200000, 300000, one(String.valueOf(n)), 11, SOFT, false, "r", "t", false, 0, false, null, 0);
    }

    private static String slideXml(Slide s, int n, String chartRel) {
        Tree t = new Tree();
        long top = 1750000, bodyH = H - top - 800000, bodyW = W - 2 * M;
        switch (s.type) {
            case "cards": {
                header(t, s.title, n);
                int k = s.bullets.size();
                long gap = 280000, cw = (bodyW - gap * (k - 1)) / k, ch = Math.min(bodyH - 100000, 3600000);
                for (int i = 0; i < k; i++) {
                    long x = M + i * (cw + gap);
                    Matcher m = NAMED.matcher(s.bullets.get(i));
                    boolean named = m.matches();
                    String head = named ? m.group(1) : String.format(Locale.ROOT, "%02d", i + 1);
                    String body = named ? m.group(2) : s.bullets.get(i);
                    String col = i % 2 == 0 ? ACCENT : ACCENT2;
                    t.rect(x, top, cw, ch, CARD, "roundRect", 6000, LINE, 100);
                    t.rect(x, top, cw, 70000, col);
                    t.text(x + 300000, top + 380000, cw - 600000, 500000, one(String.format(Locale.ROOT, "%02d", i + 1)), 28, col, true);
                    t.text(x + 300000, top + 1050000, cw - 600000, 800000, one(head), fit(head, 22, 17, 40), INK, true);
                    t.text(x + 300000, top + 1850000, cw - 600000, ch - 2100000, one(body), fit(body, 19, 14, 160), SOFT, false,
                            "l", "t", false, 0, false, null, 112);
                }
                return t.xml(PAPER);
            }
            case "two": {
                header(t, s.title, n);
                long gap = 400000, cw = (bodyW - gap) / 2;
                long boxH = Math.min(bodyH, 1500000 + Math.max(s.left.size(), s.right.size()) * 650000L);
                List<String> all = new ArrayList<>(s.left);
                all.addAll(s.right);
                int size = fitList(all, 22, 15);
                for (int side = 0; side < 2; side++) {
                    long x = M + side * (cw + gap);
                    String head = side == 0 ? s.leftTitle : s.rightTitle;
                    List<String> items = side == 0 ? s.left : s.right;
                    t.rect(x, top, cw, boxH, CARD, "roundRect", 5000, LINE, 100);
                    t.rect(x + 320000, top + 330000, 90000, 420000, side == 0 ? ACCENT : ACCENT2);
                    t.text(x + 520000, top + 330000, cw - 820000, 450000, one(head.isEmpty() ? (side == 0 ? "A" : "B") : head), 20, INK,
                            true, "l", "ctr", false, 0, false, null, 0);
                    t.text(x + 320000, top + 1000000, cw - 640000, boxH - 1200000, take(items, 6), size, INK, false, "l", "t", true,
                            10, false, null, 105);
                }
                return t.xml(PAPER);
            }
            case "big": {
                t.rect(0, 0, W, H, DARK2);
                t.rect(M, 1300000, 520000, 45720, ACCENT2);
                t.text(M, 1450000, bodyW, 500000, one(s.title.toUpperCase(TextTools.ES)), 14, ICE, true);
                t.text(M, 2000000, bodyW, 2200000, one(s.number), fit(s.number, 120, 72, 14), "FFFFFF", true, "l", "t", false, 0,
                        false, null, 90);
                t.text(M, 4350000, bodyW - 2000000, 1200000, one(s.text), fit(s.text, 24, 18, 140), "C9D5DD", false, "l", "t",
                        false, 0, false, null, 110);
                t.text(W - M - 1200000, H - 520000, 1200000, 300000, one(String.valueOf(n)), 11, "7F93A1", false, "r", "t", false,
                        0, false, null, 0);
                return t.xml(DARK2);
            }
            case "quote": {
                t.text(M, 500000, 1500000, 1500000, one("“"), 160, ACCENT, true, "l", "t", false, 0, false, "Georgia", 0);
                t.text(M + 400000, 2000000, bodyW - 800000, 2600000, one(s.text), fit(s.text, 34, 24, 220), INK, false, "l", "t",
                        false, 0, true, "Georgia", 110);
                if (!s.author.isEmpty()) t.text(M + 400000, 4800000, bodyW - 800000, 450000, one(s.author), 16, SOFT, true);
                t.rect(M + 400000, 4700000, 520000, 30000, ACCENT2);
                t.text(W - M - 1200000, H - 520000, 1200000, 300000, one(String.valueOf(n)), 11, SOFT, false, "r", "t", false, 0,
                        false, null, 0);
                return t.xml(PAPER);
            }
            case "chart": {
                header(t, s.title, n);
                long cw = !s.text.isEmpty() ? bodyW * 64 / 100 : bodyW;
                t.rect(M, top, cw, bodyH, CARD, "roundRect", 4000, LINE, 100);
                t.chartFrame(chartRel, M + 150000, top + 150000, cw - 300000, bodyH - 300000);
                if (!s.text.isEmpty()) {
                    long x = M + cw + 380000, w = bodyW - cw - 380000;
                    t.rect(x, top, 60000, 1400000, ACCENT2);
                    t.text(x + 260000, top, w - 260000, bodyH, one(s.text), fit(s.text, 22, 16, 160), INK, false, "l", "t", false,
                            0, false, null, 115);
                }
                return t.xml(PAPER);
            }
            case "end": {
                String title = s.title.isEmpty() ? "Gracias" : s.title;
                t.rect(M, 1500000, 720000, 54000, ACCENT);
                t.text(M, 1700000, bodyW, 1100000, one(title), fit(title, 44, 32, 50), "FFFFFF", true);
                if (!s.bullets.isEmpty()) {
                    t.text(M, 3000000, bodyW - 2500000, 3000000, take(s.bullets, 4), fitList(s.bullets, 24, 16), "C9D5DD", false,
                            "l", "t", true, 12, false, null, 110);
                }
                t.rect(9300000, 2600000, 3200000, 3200000, null, "ellipse", 0, ACCENT, 30);
                t.rect(10100000, 3400000, 1600000, 1600000, ACCENT, "ellipse", 0, null, 16);
                return t.xml(DARK);
            }
            default: {
                header(t, s.title, n);
                int size = fitList(s.bullets, 26, 16);
                t.rect(M, top, 60000, Math.min(bodyH, 400000 + s.bullets.size() * 620000L), ACCENT);
                t.text(M + 380000, top, bodyW - 380000 - (!s.text.isEmpty() ? 3600000 : 0), bodyH, s.bullets, size, INK, false,
                        "l", "t", true, 14, false, null, 108);
                if (!s.text.isEmpty()) {
                    long x = W - M - 3300000;
                    t.rect(x, top, 3300000, 2300000, "E8F6FA", "roundRect", 8000, null, 100);
                    t.text(x + 300000, top + 300000, 2700000, 1700000, one(s.text), fit(s.text, 18, 14, 160), INK, false, "l", "t",
                            false, 0, false, null, 112);
                }
                return t.xml(PAPER);
            }
        }
    }

    // ------------------------------------------------------------ gráfico real de PowerPoint

    static String num(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        return new java.math.BigDecimal(v).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static boolean hasDecimals(Chart c) {
        for (List<Double> s : c.values) for (double v : s) if (Math.abs(v - Math.rint(v)) > 0.001) return true;
        return false;
    }

    static String chartXml(Chart c) {
        StringBuilder sb = new StringBuilder(HEAD + "<c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\" "
                + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<c:roundedCorners val=\"0\"/><c:chart><c:autoTitleDeleted val=\"1\"/><c:plotArea><c:layout/>");
        boolean pie = c.kind.equals("pie"), line = c.kind.equals("line");
        if (pie) sb.append("<c:doughnutChart><c:varyColors val=\"1\"/>");
        else if (line) sb.append("<c:lineChart><c:grouping val=\"standard\"/><c:varyColors val=\"0\"/>");
        else sb.append("<c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/><c:varyColors val=\"0\"/>");
        int n = c.labels.size();
        String fmt = pie ? "0%" : c.unit.equals("%") ? "0\"%\"" : hasDecimals(c) ? "#,##0.0" : "#,##0";
        for (int si = 0; si < c.values.size(); si++) {
            List<Double> vals = c.values.get(si);
            String col = SERIES[si % SERIES.length];
            char letter = (char) ('B' + si);
            sb.append("<c:ser><c:idx val=\"").append(si).append("\"/><c:order val=\"").append(si).append("\"/><c:tx><c:strRef><c:f>Hoja1!$")
                    .append(letter).append("$1</c:f><c:strCache><c:ptCount val=\"1\"/><c:pt idx=\"0\"><c:v>").append(x(c.names.get(si)))
                    .append("</c:v></c:pt></c:strCache></c:strRef></c:tx>");
            if (line) {
                sb.append("<c:spPr><a:ln w=\"38100\" cap=\"rnd\"><a:solidFill><a:srgbClr val=\"").append(col)
                        .append("\"/></a:solidFill><a:round/></a:ln></c:spPr><c:marker><c:symbol val=\"circle\"/><c:size val=\"7\"/>")
                        .append("<c:spPr><a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill><a:ln w=\"25400\"><a:solidFill>")
                        .append("<a:srgbClr val=\"").append(col).append("\"/></a:solidFill></a:ln></c:spPr></c:marker>");
            } else if (!pie) {
                sb.append("<c:spPr><a:solidFill><a:srgbClr val=\"").append(col)
                        .append("\"/></a:solidFill><a:ln><a:noFill/></a:ln></c:spPr><c:invertIfNegative val=\"0\"/>");
            }
            if (pie) {
                sb.append("<c:spPr><a:ln w=\"19050\"><a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill></a:ln></c:spPr>");
                for (int i = 0; i < n; i++) {
                    sb.append("<c:dPt><c:idx val=\"").append(i).append("\"/><c:bubble3D val=\"0\"/><c:spPr><a:solidFill><a:srgbClr val=\"")
                            .append(SERIES[i % SERIES.length]).append("\"/></a:solidFill><a:ln w=\"19050\"><a:solidFill>")
                            .append("<a:srgbClr val=\"FFFFFF\"/></a:solidFill></a:ln></c:spPr></c:dPt>");
                }
            }
            // etiquetas con el valor (en anillo: porcentaje)
            sb.append("<c:dLbls><c:numFmt formatCode=\"").append(x(fmt)).append("\" sourceLinked=\"0\"/><c:spPr><a:noFill/><a:ln><a:noFill/>")
                    .append("</a:ln></c:spPr><c:txPr><a:bodyPr/><a:lstStyle/><a:p><a:pPr><a:defRPr sz=\"").append(pie ? "1400" : "1100")
                    .append("\" b=\"1\"><a:solidFill><a:srgbClr val=\"").append(pie ? "FFFFFF" : INK)
                    .append("\"/></a:solidFill><a:latin typeface=\"" + FONT + "\"/></a:defRPr></a:pPr><a:endParaRPr lang=\"es-CL\"/>")
                    .append("</a:p></c:txPr>").append(pie ? "" : "<c:dLblPos val=\"" + (line ? "t" : "outEnd") + "\"/>")
                    .append("<c:showLegendKey val=\"0\"/><c:showVal val=\"").append(pie ? 0 : 1).append("\"/><c:showCatName val=\"0\"/>")
                    .append("<c:showSerName val=\"0\"/><c:showPercent val=\"").append(pie ? 1 : 0).append("\"/><c:showBubbleSize val=\"0\"/></c:dLbls>");
            sb.append("<c:cat><c:strRef><c:f>Hoja1!$A$2:$A$").append(n + 1).append("</c:f><c:strCache><c:ptCount val=\"").append(n).append("\"/>");
            for (int i = 0; i < n; i++) sb.append("<c:pt idx=\"").append(i).append("\"><c:v>").append(x(c.labels.get(i))).append("</c:v></c:pt>");
            sb.append("</c:strCache></c:strRef></c:cat><c:val><c:numRef><c:f>Hoja1!$").append(letter).append("$2:$").append(letter)
                    .append('$').append(n + 1).append("</c:f><c:numCache><c:formatCode>General</c:formatCode><c:ptCount val=\"").append(n).append("\"/>");
            for (int i = 0; i < n; i++) sb.append("<c:pt idx=\"").append(i).append("\"><c:v>").append(num(vals.get(i))).append("</c:v></c:pt>");
            sb.append("</c:numCache></c:numRef></c:val>");
            if (line) sb.append("<c:smooth val=\"0\"/>");
            sb.append("</c:ser>");
        }
        String axisText = "<c:txPr><a:bodyPr/><a:lstStyle/><a:p><a:pPr><a:defRPr sz=\"1100\"><a:solidFill><a:srgbClr val=\"" + SOFT
                + "\"/></a:solidFill><a:latin typeface=\"" + FONT + "\"/></a:defRPr></a:pPr><a:endParaRPr lang=\"es-CL\"/></a:p></c:txPr>";
        if (pie) {
            sb.append("<c:firstSliceAng val=\"0\"/><c:holeSize val=\"55\"/></c:doughnutChart>");
        } else {
            sb.append(line ? "<c:marker val=\"1\"/>" : "<c:gapWidth val=\"70\"/><c:overlap val=\"-10\"/>");
            sb.append("<c:axId val=\"111\"/><c:axId val=\"222\"/>").append(line ? "</c:lineChart>" : "</c:barChart>");
            sb.append("<c:catAx><c:axId val=\"111\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/>")
                    .append("<c:axPos val=\"b\"/><c:numFmt formatCode=\"General\" sourceLinked=\"0\"/><c:majorTickMark val=\"none\"/>")
                    .append("<c:minorTickMark val=\"none\"/><c:tickLblPos val=\"low\"/><c:spPr><a:ln w=\"12700\"><a:solidFill>")
                    .append("<a:srgbClr val=\"" + LINE + "\"/></a:solidFill></a:ln></c:spPr>").append(axisText)
                    .append("<c:crossAx val=\"222\"/><c:crosses val=\"autoZero\"/><c:auto val=\"1\"/><c:lblAlgn val=\"ctr\"/>")
                    .append("<c:lblOffset val=\"100\"/><c:noMultiLvlLbl val=\"0\"/></c:catAx>");
            sb.append("<c:valAx><c:axId val=\"222\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/>")
                    .append("<c:axPos val=\"l\"/><c:majorGridlines><c:spPr><a:ln w=\"9525\"><a:solidFill><a:srgbClr val=\"" + LINE + "\"/>")
                    .append("</a:solidFill><a:prstDash val=\"dash\"/></a:ln></c:spPr></c:majorGridlines><c:numFmt formatCode=\"")
                    .append(x(fmt)).append("\" sourceLinked=\"0\"/><c:majorTickMark val=\"none\"/><c:minorTickMark val=\"none\"/>")
                    .append("<c:tickLblPos val=\"nextTo\"/><c:spPr><a:ln><a:noFill/></a:ln></c:spPr>").append(axisText)
                    .append("<c:crossAx val=\"111\"/><c:crosses val=\"autoZero\"/><c:crossBetween val=\"between\"/></c:valAx>");
        }
        sb.append("<c:spPr><a:noFill/><a:ln><a:noFill/></a:ln></c:spPr></c:plotArea>");
        if (pie || c.values.size() > 1) {
            sb.append("<c:legend><c:legendPos val=\"").append(pie ? "r" : "b").append("\"/><c:overlay val=\"0\"/>")
                    .append(axisText.replace("sz=\"1100\"", pie ? "sz=\"1400\"" : "sz=\"1200\"")).append("</c:legend>");
        }
        sb.append("<c:plotVisOnly val=\"1\"/><c:dispBlanksAs val=\"gap\"/></c:chart><c:spPr><a:noFill/><a:ln><a:noFill/></a:ln></c:spPr>")
                .append("<c:txPr><a:bodyPr/><a:lstStyle/><a:p><a:pPr><a:defRPr><a:latin typeface=\"" + FONT + "\"/></a:defRPr></a:pPr>")
                .append("<a:endParaRPr lang=\"es-CL\"/></a:p></c:txPr></c:chartSpace>");
        return sb.toString();
    }

    // ------------------------------------------------------------ tema

    private static String clr(String name, String hex) {
        return "<a:" + name + "><a:srgbClr val=\"" + hex + "\"/></a:" + name + ">";
    }

    private static String themeXml() {
        String solid = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>";
        return HEAD + "<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" name=\"Jueves\"><a:themeElements>"
                + "<a:clrScheme name=\"Jueves\">" + clr("dk1", INK) + clr("lt1", "FFFFFF") + clr("dk2", DARK) + clr("lt2", PAPER)
                + clr("accent1", ACCENT) + clr("accent2", ACCENT2) + clr("accent3", "3F5B73") + clr("accent4", "6CC5A0")
                + clr("accent5", "B5677D") + clr("accent6", "8E9AA6") + clr("hlink", ACCENT) + clr("folHlink", "3F5B73") + "</a:clrScheme>"
                + "<a:fontScheme name=\"Jueves\"><a:majorFont><a:latin typeface=\"" + FONT_B + "\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/>"
                + "</a:majorFont><a:minorFont><a:latin typeface=\"" + FONT + "\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme>"
                + "<a:fmtScheme name=\"Jueves\"><a:fillStyleLst>" + solid + solid + solid + "</a:fillStyleLst>"
                + "<a:lnStyleLst><a:ln w=\"6350\">" + solid + "</a:ln><a:ln w=\"12700\">" + solid + "</a:ln><a:ln w=\"19050\">" + solid
                + "</a:ln></a:lnStyleLst><a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/>"
                + "</a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst><a:bgFillStyleLst>" + solid + solid
                + solid + "</a:bgFillStyleLst></a:fmtScheme></a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>";
    }

    // ------------------------------------------------------------ tamaño de una imagen sin abrirla

    static int[] imageSize(byte[] b) {
        try {
            if (b == null || b.length < 24) return new int[]{0, 0};
            if ((b[0] & 0xFF) == 0x89 && b[1] == 0x50) {
                return new int[]{((b[16] & 0xFF) << 24) | ((b[17] & 0xFF) << 16) | ((b[18] & 0xFF) << 8) | (b[19] & 0xFF),
                        ((b[20] & 0xFF) << 24) | ((b[21] & 0xFF) << 16) | ((b[22] & 0xFF) << 8) | (b[23] & 0xFF)};
            }
            if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) {
                int i = 2;
                while (i + 9 < b.length) {
                    if ((b[i] & 0xFF) != 0xFF) {
                        i++;
                        continue;
                    }
                    int mk = b[i + 1] & 0xFF;
                    int len = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
                    if (mk >= 0xC0 && mk <= 0xCF && mk != 0xC4 && mk != 0xC8 && mk != 0xCC) {
                        return new int[]{((b[i + 7] & 0xFF) << 8) | (b[i + 8] & 0xFF), ((b[i + 5] & 0xFF) << 8) | (b[i + 6] & 0xFF)};
                    }
                    i += 2 + len;
                }
            }
        } catch (Exception ignored) {
        }
        return new int[]{0, 0};
    }
}
