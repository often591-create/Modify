package com.often591.modify;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** Strict bounded text and CSV parser; fields are strings, no implicit type coercion. */
final class TextConvert {
    static final int MAX_BYTES=4*1024*1024,MAX_CELLS=100000;
    static String read(File file)throws IOException{
        if(file.length()>MAX_BYTES)throw new IOException("文本转换上限 4 MiB");
        byte[] bytes=new byte[(int)file.length()];
        try(DataInputStream in=new DataInputStream(new FileInputStream(file))){in.readFully(bytes);if(in.read()!=-1)throw new IOException("输入发生变化");}
        return decode(bytes);
    }
    static String decode(byte[] bytes)throws IOException{
        Charset charset=StandardCharsets.UTF_8;int offset=0;
        if(bytes.length>=3&&(bytes[0]&255)==239&&(bytes[1]&255)==187&&(bytes[2]&255)==191)offset=3;
        else if(bytes.length>=2&&(bytes[0]&255)==255&&(bytes[1]&255)==254){charset=StandardCharsets.UTF_16LE;offset=2;}
        else if(bytes.length>=2&&(bytes[0]&255)==254&&(bytes[1]&255)==255){charset=StandardCharsets.UTF_16BE;offset=2;}
        try{return charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes,offset,bytes.length-offset)).toString();}
        catch(CharacterCodingException e){throw new IOException("文本不是有效 UTF-8 或带 BOM 的 UTF-16",e);}
    }
    static List<List<String>> csv(String text)throws IOException{
        List<List<String>> rows=new ArrayList<>();List<String> row=new ArrayList<>();
        StringBuilder cell=new StringBuilder();boolean quoted=false,closed=false,started=false;
        int cells=0;
        for(int i=0;i<=text.length();i++){
            boolean eof=i==text.length();char c=eof?0:text.charAt(i);
            if(quoted){
                if(eof)throw new IOException("CSV 引号未结束");
                if(c=='"'){
                    if(i+1<text.length()&&text.charAt(i+1)=='"'){cell.append('"');i++;}
                    else{quoted=false;closed=true;}
                }else cell.append(c);
                continue;
            }
            if(eof&&!started&&row.isEmpty()&&cell.length()==0)break;
            if(eof||c==','||c=='\r'||c=='\n'){
                if(++cells>MAX_CELLS)throw new IOException("CSV 单元格超过 100000");
                row.add(cell.toString());cell.setLength(0);closed=false;
                if(c==','&&!eof){started=true;continue;}
                rows.add(row);row=new ArrayList<>();started=false;
                if(c=='\r'&&i+1<text.length()&&text.charAt(i+1)=='\n')i++;
                if(eof)break;
                continue;
            }
            if(closed)throw new IOException("CSV 闭合引号后有非法字符");
            if(c=='"'){if(cell.length()!=0)throw new IOException("CSV 非法引号");quoted=true;started=true;}
            else{cell.append(c);started=true;}
        }
        return rows;
    }
    static void csvCell(Writer out,String text)throws IOException{
        out.write('"');for(int i=0;i<text.length();i++){char c=text.charAt(i);if(c=='"')out.write('"');out.write(c);}out.write('"');
    }
    static void table(String text, Writer out, java.util.function.BooleanSupplier cancelled) throws IOException {
        List<List<String>> rows = csv(text);
        out.write("<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width'>"
                +"<title>Modify · CSV</title><style>body{font:16px system-ui;color:#153448}"
                +"table{border-collapse:collapse}td{border:1px solid #b7cbd3;padding:.5em;white-space:pre-wrap;"
                +"overflow-wrap:anywhere;max-width:40em}tr:nth-child(even){background:#edf6f8}</style></head><body><table>");
        for (List<String> row : rows) {
            if (cancelled.getAsBoolean()) throw new InterruptedIOException();
            out.write("<tr>");
            for (String cell : row) {
                out.write("<td>");
                for (int i=0; i<cell.length(); i++) {
                    if ((i & 16383)==0 && cancelled.getAsBoolean()) throw new InterruptedIOException();
                    char c = cell.charAt(i);
                    if (c=='&') out.write("&amp;");
                    else if (c=='<') out.write("&lt;");
                    else if (c=='>') out.write("&gt;");
                    else out.write(c);
                }
                out.write("</td>");
            }
            out.write("</tr>");
        }
        out.write("</table></body></html>");
    }
    static String html(String text){
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>Modify</title></head><body><pre style=\"white-space:pre-wrap\">"+
            text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;")+"</pre></body></html>";
    }
}
