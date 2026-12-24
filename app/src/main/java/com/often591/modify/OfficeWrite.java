package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Minimal Office Open XML writers: plain paragraphs (docx) and one worksheet (xlsx). Plain Java. */
final class OfficeWrite {
    private static final String HEAD="<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    private static final String REL="http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PKG="http://schemas.openxmlformats.org/package/2006/";

    static String xml(String s){
        StringBuilder out=new StringBuilder(s.length());
        for(int i=0;i<s.length();){
            int c=s.codePointAt(i);i+=Character.charCount(c);
            if(c=='&')out.append("&amp;");else if(c=='<')out.append("&lt;");else if(c=='>')out.append("&gt;");
            else if(c=='\t'||c=='\n'||c=='\r'||c>=32&&c<0xD800||c>0xDFFF&&c<0xFFFE||c>=0x10000)out.appendCodePoint(c);
        }
        return out.toString();
    }
    private static void entry(ZipOutputStream zip,String name,String body)throws IOException{
        zip.putNextEntry(new ZipEntry(name));zip.write(body.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
    private static void base(ZipOutputStream zip,String overrides,String main)throws IOException{
        entry(zip,"[Content_Types].xml",HEAD+"<Types xmlns=\""+PKG+"content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>"+overrides+"</Types>");
        entry(zip,"_rels/.rels",HEAD+"<Relationships xmlns=\""+PKG+"relationships\"><Relationship Id=\"rId1\" Type=\""+REL+"/officeDocument\" Target=\""+main+"\"/></Relationships>");
    }
    static void docx(String text,OutputStream out)throws IOException{
        ZipOutputStream zip=new ZipOutputStream(out);
        base(zip,"<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>","word/document.xml");
        zip.putNextEntry(new ZipEntry("word/document.xml"));
        Writer w=new OutputStreamWriter(zip,StandardCharsets.UTF_8);
        w.write(HEAD+"<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>");
        for(String line:text.split("\r\n|\r|\n",-1)){
            w.write("<w:p>");
            String[] parts=line.split("\t",-1);
            for(int i=0;i<parts.length;i++){
                if(i>0)w.write("<w:r><w:tab/></w:r>");
                if(!parts[i].isEmpty())w.write("<w:r><w:t xml:space=\"preserve\">"+xml(parts[i])+"</w:t></w:r>");
            }
            w.write("</w:p>");
        }
        w.write("</w:body></w:document>");w.flush();zip.closeEntry();zip.finish();
    }
    static String column(int index){
        StringBuilder s=new StringBuilder();
        for(int i=index+1;i>0;i=(i-1)/26)s.insert(0,(char)('A'+(i-1)%26));
        return s.toString();
    }
    /** Only numbers Excel keeps exactly; codes such as 007 or long identifiers stay text. */
    static boolean number(String v){
        return v.length()<=15&&v.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?");
    }
    static void xlsx(List<List<String>> rows,OutputStream out)throws IOException{
        for(List<String> row:rows){
            if(row.size()>16384)throw new IOException("超过 Excel 列数上限");
            for(String v:row)if(v.length()>32767)throw new IOException("单元格超过 Excel 的 32767 字上限");
        }
        ZipOutputStream zip=new ZipOutputStream(out);
        base(zip,"<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>","xl/workbook.xml");
        entry(zip,"xl/workbook.xml",HEAD+"<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\""+REL+"\"><sheets><sheet name=\"Sheet1\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        entry(zip,"xl/_rels/workbook.xml.rels",HEAD+"<Relationships xmlns=\""+PKG+"relationships\"><Relationship Id=\"rId1\" Type=\""+REL+"/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
        zip.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
        Writer w=new OutputStreamWriter(zip,StandardCharsets.UTF_8);
        w.write(HEAD+"<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        for(int r=0;r<rows.size();r++){
            w.write("<row r=\""+(r+1)+"\">");
            List<String> row=rows.get(r);
            for(int c=0;c<row.size();c++){
                String v=row.get(c),ref=column(c)+(r+1);
                if(number(v))w.write("<c r=\""+ref+"\"><v>"+v+"</v></c>");
                else w.write("<c r=\""+ref+"\" t=\"inlineStr\"><is><t xml:space=\"preserve\">"+xml(v)+"</t></is></c>");
            }
            w.write("</row>");
        }
        w.write("</sheetData></worksheet>");w.flush();zip.closeEntry();zip.finish();
    }
    private OfficeWrite(){}
}
