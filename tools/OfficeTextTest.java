package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

public final class OfficeTextTest {
    static File zip(String... pairs) throws IOException {
        File f = File.createTempFile("office", ".zip"); f.deleteOnExit();
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            for (int i = 0; i < pairs.length; i += 2) { z.putNextEntry(new ZipEntry(pairs[i])); z.write(pairs[i + 1].getBytes(StandardCharsets.UTF_8)); z.closeEntry(); }
        }
        return f;
    }
    static final OfficeText.Cancel OK = () -> { };

    public static void main(String[] a) throws Exception {
        // DOCX: paragraphs, runs, tab, break, entities, CDATA, namespaces, ignored markup.
        String doc = "<?xml version=\"1.0\"?><w:document xmlns:w=\"x\"><w:body>"
                + "<w:p><w:r><w:t>Hello </w:t></w:r><w:r><w:t xml:space=\"preserve\">&amp; 世界</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>A</w:t><w:tab/><w:t>B</w:t><w:br/><w:t>C&#x41;&#66;</w:t></w:r></w:p>"
                + "<!-- <w:t>hidden</w:t> --><w:p><w:r><w:t><![CDATA[x<y]]></w:t></w:r></w:p><w:p/></w:body></w:document>";
        String t = OfficeText.docx(zip("word/document.xml", doc), OK);
        eq("Hello & 世界\nA\tB\nCAB\nx&lt;y".replace("&lt;", "<") + "\n", t.replaceAll("\n+$", "") + "\n", "docx text");
        expectFail(() -> OfficeText.docx(zip("foo.xml", "<a/>"), OK), "docx without document.xml");
        expectFail(() -> OfficeText.docx(zip(), OK), "empty zip");

        // PPTX: numeric slide ordering (slide10 after slide2), headers.
        File p = zip("ppt/slides/slide10.xml", "<p:sld><a:p><a:r><a:t>ten</a:t></a:r></a:p></p:sld>",
                "ppt/slides/slide2.xml", "<p:sld><a:p><a:r><a:t>two</a:t></a:r></a:p><a:p><a:r><a:t>line2</a:t></a:r></a:p></p:sld>",
                "ppt/slides/_rels/slide2.xml.rels", "<x/>");
        eq("--- 1 ---\ntwo\nline2\n\n--- 2 ---\nten\n", OfficeText.pptx(p, OK), "pptx");
        expectFail(() -> OfficeText.pptx(zip("a", "b"), OK), "pptx none");

        // XLSX: shared strings, numbers, booleans, inline strings, gaps in columns and rows, quoting, formula neutralising.
        String ss = "<sst><si><t>name</t></si><si><r><t>Zo</t></r><r><t>e, \"Q\"</t></r></si><si><t>=SUM(A1)</t></si></sst>";
        String sheet = "<worksheet><sheetData>"
                + "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"C1\"><v>3.5</v></c></row>"
                + "<row r=\"3\"><c r=\"A3\" t=\"s\"><v>1</v></c><c r=\"B3\" t=\"b\"><v>1</v></c><c r=\"C3\" t=\"inlineStr\"><is><t>in &amp; line</t></is></c><c r=\"D3\" t=\"s\"><v>2</v></c><c r=\"E3\"><v>-5</v></c></row>"
                + "</sheetData></worksheet>";
        File x = zip("xl/sharedStrings.xml", ss, "xl/worksheets/sheet2.xml", "<worksheet><sheetData/></worksheet>", "xl/worksheets/sheet1.xml", sheet);
        eq("name,,3.5\r\n\r\n\"Zoe, \"\"Q\"\"\",TRUE,in & line,'=SUM(A1),-5\r\n", OfficeText.xlsx(x, OK), "xlsx csv");
        check(OfficeText.column("A1") == 0 && OfficeText.column("AB7") == 27 && OfficeText.column("1") == -1 && OfficeText.column("ZZZZZ9") == -1, "column refs");
        expectFail(() -> OfficeText.xlsx(zip("xl/workbook.xml", "<x/>"), OK), "xlsx no sheet");

        // Limits and cancellation: huge row number, too many cells, oversized entry, cancel.
        expectFail(() -> OfficeText.xlsx(zip("xl/worksheets/sheet1.xml", "<worksheet><sheetData><row r=\"9999999\"><c r=\"A9999999\"><v>1</v></c></row></sheetData></worksheet>"), OK), "row jump");
        expectFail(() -> OfficeText.xlsx(zip("xl/worksheets/sheet1.xml", "<worksheet><sheetData><row r=\"1\"><c r=\"ZZZ1\"><v>1</v></c></row></sheetData></worksheet>"), OK), "column too large");
        final int[] calls = {0};
        expectFail(() -> OfficeText.docx(zip("word/document.xml", doc), () -> { if (++calls[0] > 0) throw new InterruptedIOException("cancel"); }), "cancel");
        File bigZip = File.createTempFile("big", ".zip"); bigZip.deleteOnExit();
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(bigZip))) {
            z.putNextEntry(new ZipEntry("word/document.xml"));
            byte[] chunk = new byte[1 << 20]; java.util.Arrays.fill(chunk, (byte) 'a');
            for (int i = 0; i < 3; i++) z.write(chunk);
            z.closeEntry();
        }
        OfficeText.maxEntryBytes = 2 << 20; // 3 MiB entry against a 2 MiB cap keeps the host heap small
        expectFail(() -> OfficeText.docx(bigZip, OK), "entry too large");
        OfficeText.maxEntryBytes = 24 * 1024 * 1024;
        // Entities are never resolved beyond the five predefined ones and numeric references (no XXE / billion laughs).
        eq("&xxe;\n", OfficeText.docx(zip("word/document.xml", "<!DOCTYPE d [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p>"), OK), "no entity expansion");
        check(OfficeText.csv("a").equals("a") && OfficeText.csv("").isEmpty() && OfficeText.csv("-1.5").equals("-1.5") && OfficeText.csv("@x").equals("'@x") && OfficeText.csv("+cmd").equals("'+cmd"), "csv cell rules");
        System.out.println("OfficeTextTest OK");
    }
    interface Thrower { void run() throws Exception; }
    static void expectFail(Thrower t, String what) { try { t.run(); } catch (IOException ok) { return; } catch (Exception e) { throw new AssertionError(what + ": wrong exception " + e); } throw new AssertionError(what + ": expected failure"); }
    static void eq(String e, String g, String w) { if (!e.equals(g)) throw new AssertionError(w + "\nexpected: " + e.replace("\r", "\\r").replace("\n", "\\n") + "\nactual:   " + g.replace("\r", "\\r").replace("\n", "\\n")); }
    static void check(boolean ok, String w) { if (!ok) throw new AssertionError(w); }
}
