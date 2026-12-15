package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Plain-text extraction from Office Open XML files (docx, pptx, xlsx). Streams the ZIP with hard limits and
 * uses a tiny tag scanner instead of an XML parser, so there are no entities to resolve, no DTDs and no network.
 */
final class OfficeText {
    /** Per-entry cap; the XML is held in memory as bytes and as a String. Tests lower it. */
    static int maxEntryBytes = 24 * 1024 * 1024;
    static final int MAX_ENTRIES = 5000;
    static final long MAX_OUTPUT_CHARS = 32L * 1024 * 1024;
    static final int MAX_SLIDES = 2000;
    static final int MAX_COLUMNS = 16384;
    static final long MAX_CELLS = 2_000_000L;

    interface Cancel { void check() throws IOException; }

    /** Reads wanted entries (by exact name) from the zip. Everything else is skipped without being stored. */
    private static java.util.Map<String, byte[]> read(File file, java.util.function.Predicate<String> wanted, Cancel cancel) throws IOException {
        java.util.Map<String, byte[]> found = new TreeMap<>();
        try (InputStream raw = new FileInputStream(file); ZipInputStream zip = new ZipInputStream(raw)) {
            ZipEntry entry; int seen = 0;
            while ((entry = zip.getNextEntry()) != null) {
                cancel.check();
                if (++seen > MAX_ENTRIES) throw new IOException("Office 文件内部条目过多");
                String name = entry.getName();
                if (entry.isDirectory() || !wanted.test(name)) continue;
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[16384];
                for (int n; (n = zip.read(chunk)) != -1; ) {
                    if (buf.size() + n > maxEntryBytes) throw new IOException("Office 文件内部内容过大");
                    buf.write(chunk, 0, n);
                }
                found.put(name, buf.toByteArray());
            }
        }
        return found;
    }

    private static String utf8(byte[] b) { return new String(b, java.nio.charset.StandardCharsets.UTF_8); }

    // ---- tag scanner -------------------------------------------------------------------------------------------

    /** Visits tags in order. For text, calls text(decodedText) between tags. */
    private interface Sink {
        void open(String name, String attrs, boolean selfClosing);
        void close(String name);
        void text(String raw);
    }

    private static void scan(String xml, Sink sink) {
        int i = 0, n = xml.length();
        while (i < n) {
            int lt = xml.indexOf('<', i);
            if (lt < 0) { if (i < n) sink.text(xml.substring(i)); return; }
            if (lt > i) sink.text(xml.substring(i, lt));
            if (xml.startsWith("<!--", lt)) { int e = xml.indexOf("-->", lt + 4); if (e < 0) return; i = e + 3; continue; }
            if (xml.startsWith("<![CDATA[", lt)) { int e = xml.indexOf("]]>", lt + 9); if (e < 0) return; sink.text(escape(xml.substring(lt + 9, e))); i = e + 3; continue; }
            int gt = xml.indexOf('>', lt + 1);
            if (gt < 0) return;
            String body = xml.substring(lt + 1, gt);
            i = gt + 1;
            if (body.isEmpty() || body.charAt(0) == '?' || body.charAt(0) == '!') continue;
            if (body.charAt(0) == '/') { sink.close(body.substring(1).trim()); continue; }
            boolean self = body.endsWith("/");
            if (self) body = body.substring(0, body.length() - 1);
            int sp = 0; while (sp < body.length() && !Character.isWhitespace(body.charAt(sp))) sp++;
            sink.open(body.substring(0, sp), body.substring(sp), self);
            if (self) sink.close(body.substring(0, sp));
        }
    }

    private static String escape(String s) { return s.replace("&", "&amp;"); }

    static String decode(String s) {
        if (s.indexOf('&') < 0) return s;
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '&') { out.append(c); continue; }
            int semi = s.indexOf(';', i);
            if (semi < 0 || semi - i > 10) { out.append(c); continue; }
            String ent = s.substring(i + 1, semi);
            String rep = null;
            switch (ent) {
                case "amp": rep = "&"; break; case "lt": rep = "<"; break; case "gt": rep = ">"; break;
                case "quot": rep = "\""; break; case "apos": rep = "'"; break;
                default:
                    try {
                        int cp = ent.startsWith("#x") || ent.startsWith("#X") ? Integer.parseInt(ent.substring(2), 16)
                                : ent.startsWith("#") ? Integer.parseInt(ent.substring(1)) : -1;
                        if (cp > 0 && cp <= 0x10FFFF && !(cp >= 0xD800 && cp <= 0xDFFF)) rep = new String(Character.toChars(cp));
                    } catch (NumberFormatException ignored) { }
            }
            if (rep == null) { out.append(c); continue; }
            out.append(rep); i = semi;
        }
        return out.toString();
    }

    private static String local(String qname) { int c = qname.indexOf(':'); return c < 0 ? qname : qname.substring(c + 1); }

    private static String attr(String attrs, String name) {
        int at = 0;
        while ((at = attrs.indexOf(name, at)) >= 0) {
            boolean boundary = at == 0 || Character.isWhitespace(attrs.charAt(at - 1)) || attrs.charAt(at - 1) == ':';
            int p = at + name.length();
            while (p < attrs.length() && Character.isWhitespace(attrs.charAt(p))) p++;
            if (boundary && p < attrs.length() && attrs.charAt(p) == '=') {
                p++; while (p < attrs.length() && Character.isWhitespace(attrs.charAt(p))) p++;
                if (p < attrs.length() && (attrs.charAt(p) == '"' || attrs.charAt(p) == '\'')) {
                    int e = attrs.indexOf(attrs.charAt(p), p + 1);
                    if (e > 0) return decode(attrs.substring(p + 1, e));
                }
            }
            at = p;
        }
        return null;
    }

    private static final class Limit {
        final StringBuilder out = new StringBuilder();
        void append(CharSequence s) throws IOException {
            if (out.length() + s.length() > MAX_OUTPUT_CHARS) throw new IOException("转换结果超过 32 MiB 限制");
            out.append(s);
        }
    }

    /** Collects paragraph text. textTag is the run-text element ("t"), paraTag the paragraph ("p"). */
    private static String paragraphs(String xml, String paraTag, Limit limit) throws IOException {
        final IOException[] failure = new IOException[1];
        final boolean[] inText = {false};
        scan(xml, new Sink() {
            public void open(String name, String attrs, boolean self) {
                String l = local(name);
                if (l.equals("t")) inText[0] = !self;
                else if (l.equals("tab")) add("\t");
                else if (l.equals("br") || l.equals("cr")) add("\n");
            }
            public void close(String name) {
                String l = local(name);
                if (l.equals("t")) inText[0] = false;
                else if (l.equals(paraTag)) add("\n");
            }
            public void text(String raw) { if (inText[0]) add(decode(raw)); }
            void add(String s) { if (failure[0] != null) return; try { limit.append(s); } catch (IOException e) { failure[0] = e; } }
        });
        if (failure[0] != null) throw failure[0];
        return limit.out.toString();
    }

    // ---- public conversions ------------------------------------------------------------------------------------

    static String docx(File file, Cancel cancel) throws IOException {
        java.util.Map<String, byte[]> parts = read(file, name -> name.equals("word/document.xml"), cancel);
        byte[] doc = parts.get("word/document.xml");
        if (doc == null) throw new IOException("不是有效的 Word 文档（缺少 word/document.xml）");
        return paragraphs(utf8(doc), "p", new Limit()).trim() + "\n";
    }

    static String pptx(File file, Cancel cancel) throws IOException {
        java.util.Map<String, byte[]> parts = read(file, name -> name.startsWith("ppt/slides/slide") && name.endsWith(".xml") && !name.contains("/_rels/"), cancel);
        TreeMap<Integer, byte[]> slides = new TreeMap<>();
        for (java.util.Map.Entry<String, byte[]> e : parts.entrySet()) {
            String num = e.getKey().substring("ppt/slides/slide".length(), e.getKey().length() - 4);
            try { slides.put(Integer.parseInt(num), e.getValue()); } catch (NumberFormatException ignored) { }
        }
        if (slides.isEmpty()) throw new IOException("不是有效的 PowerPoint 文件（没有找到幻灯片）");
        if (slides.size() > MAX_SLIDES) throw new IOException("幻灯片过多");
        Limit limit = new Limit();
        int shown = 0;
        for (java.util.Map.Entry<Integer, byte[]> e : slides.entrySet()) {
            cancel.check();
            limit.append("--- " + (++shown) + " ---\n");
            limit.append(paragraphs(utf8(e.getValue()), "p", new Limit()));
            limit.append("\n");
        }
        return limit.out.toString().trim() + "\n";
    }

    /** First worksheet as CSV. Dates stay as the serial numbers stored in the file. */
    static String xlsx(File file, Cancel cancel) throws IOException {
        java.util.Map<String, byte[]> parts = read(file, name -> name.equals("xl/sharedStrings.xml") || name.matches("xl/worksheets/sheet[0-9]+\\.xml"), cancel);
        String sheetName = null; int best = Integer.MAX_VALUE;
        for (String name : parts.keySet()) {
            if (!name.startsWith("xl/worksheets/")) continue;
            int num = Integer.parseInt(name.substring("xl/worksheets/sheet".length(), name.length() - 4));
            if (num < best) { best = num; sheetName = name; }
        }
        if (sheetName == null) throw new IOException("不是有效的 Excel 文件（没有找到工作表）");
        final List<String> shared = new ArrayList<>();
        byte[] ss = parts.get("xl/sharedStrings.xml");
        if (ss != null) sharedStrings(utf8(ss), shared);
        return sheet(utf8(parts.get(sheetName)), shared, cancel);
    }

    private static void sharedStrings(String xml, List<String> into) throws IOException {
        final StringBuilder cur = new StringBuilder(); final boolean[] inSi = {false}, inT = {false};
        scan(xml, new Sink() {
            public void open(String name, String attrs, boolean self) {
                String l = local(name);
                if (l.equals("si")) { inSi[0] = true; cur.setLength(0); }
                else if (l.equals("t") && inSi[0]) inT[0] = !self;
            }
            public void close(String name) {
                String l = local(name);
                if (l.equals("t")) inT[0] = false;
                else if (l.equals("si")) { inSi[0] = false; if (into.size() < 2_000_000) into.add(cur.toString()); }
            }
            public void text(String raw) { if (inT[0] && cur.length() < 1_000_000) cur.append(decode(raw)); }
        });
    }

    /** Column letters ("AB") to zero-based index; -1 if invalid. */
    static int column(String ref) {
        int col = 0, i = 0;
        for (; i < ref.length() && Character.isLetter(ref.charAt(i)); i++) {
            char c = Character.toUpperCase(ref.charAt(i));
            if (c < 'A' || c > 'Z') return -1;
            col = col * 26 + (c - 'A' + 1);
            if (col > MAX_COLUMNS) return -1;
        }
        return i == 0 ? -1 : col - 1;
    }

    private static String sheet(String xml, List<String> shared, Cancel cancel) throws IOException {
        final Limit limit = new Limit();
        final IOException[] failure = new IOException[1];
        final long[] cells = {0};
        final List<String> row = new ArrayList<>();
        final String[] type = {null}; final int[] col = {0}; final int[] nextCol = {0};
        final StringBuilder value = new StringBuilder(); final boolean[] inV = {false}, inT = {false}, inRow = {false};
        final int[] rows = {0}, nextRow = {0};
        scan(xml, new Sink() {
            public void open(String name, String attrs, boolean self) {
                if (failure[0] != null) return;
                String l = local(name);
                if (l.equals("row")) {
                    inRow[0] = true; row.clear(); nextCol[0] = 0;
                    String r = attr(attrs, "r");
                    int target = nextRow[0];
                    if (r != null) { try { target = Integer.parseInt(r) - 1; } catch (NumberFormatException ignored) { } }
                    if (target < nextRow[0]) target = nextRow[0];
                    if (target - nextRow[0] > 100000) { failure[0] = new IOException("工作表行号异常"); return; }
                    while (nextRow[0] < target) { emit(new ArrayList<>()); nextRow[0]++; }
                    if (self) { /* empty row handled at close */ }
                } else if (l.equals("c") && inRow[0]) {
                    type[0] = attr(attrs, "t"); value.setLength(0);
                    String ref = attr(attrs, "r");
                    int c = ref == null ? nextCol[0] : column(ref);
                    if (ref != null && c < 0) { failure[0] = new IOException("工作表单元格位置异常"); return; }
                    col[0] = c < 0 ? nextCol[0] : c;
                    if (col[0] >= MAX_COLUMNS) { failure[0] = new IOException("工作表列数过多"); return; }
                    nextCol[0] = col[0] + 1;
                    if (self) put(col[0], "");
                } else if (l.equals("v")) inV[0] = !self;
                else if (l.equals("t") && "inlineStr".equals(type[0])) inT[0] = !self;
            }
            public void close(String name) {
                if (failure[0] != null) return;
                String l = local(name);
                if (l.equals("v")) inV[0] = false;
                else if (l.equals("t")) inT[0] = false;
                else if (l.equals("c")) {
                    String v = value.toString();
                    if ("s".equals(type[0])) { try { int idx = Integer.parseInt(v.trim()); v = idx >= 0 && idx < shared.size() ? shared.get(idx) : ""; } catch (NumberFormatException e) { v = ""; } }
                    else if ("b".equals(type[0])) v = "1".equals(v.trim()) ? "TRUE" : "FALSE";
                    put(col[0], v);
                } else if (l.equals("row")) { emit(row); inRow[0] = false; nextRow[0]++; }
            }
            public void text(String raw) {
                if ((inV[0] || inT[0]) && value.length() < 1_000_000) value.append(decode(raw));
            }
            void put(int c, String v) {
                if (++cells[0] > MAX_CELLS) { failure[0] = new IOException("工作表单元格过多（上限 200 万）"); return; }
                while (row.size() <= c) row.add("");
                row.set(c, v);
            }
            void emit(List<String> r) {
                if (failure[0] != null) return;
                try {
                    if ((++rows[0] & 1023) == 0) cancel.check();
                    StringBuilder line = new StringBuilder();
                    for (int k = 0; k < r.size(); k++) { if (k > 0) line.append(','); line.append(csv(r.get(k))); }
                    line.append("\r\n");
                    limit.append(line);
                } catch (IOException e) { failure[0] = e; }
            }
        });
        if (failure[0] != null) throw failure[0];
        return limit.out.toString();
    }

    static String csv(String v) {
        if (v.isEmpty()) return "";
        boolean quote = false;
        for (int i = 0; i < v.length(); i++) { char c = v.charAt(i); if (c == ',' || c == '"' || c == '\n' || c == '\r') { quote = true; break; } }
        // Neutralise spreadsheet formula injection when the file is re-opened in a spreadsheet app.
        char first = v.charAt(0);
        if (first == '=' || first == '@' || ((first == '+' || first == '-') && !isNumber(v))) { v = "'" + v; quote = quote || false; }
        return quote ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }

    private static boolean isNumber(String v) {
        try { Double.parseDouble(v); return true; } catch (NumberFormatException e) { return false; }
    }
}
