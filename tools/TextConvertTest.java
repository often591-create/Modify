package com.often591.modify;
import java.io.*;
import java.util.*;
public final class TextConvertTest {
    public static void main(String[] args)throws Exception{
        List<List<String>> rows=TextConvert.csv("name,note\r\n\"甲,乙\",\"a\"\"b\"\r\n\"line\nbreak\",");
        if(rows.size()!=3||!rows.get(1).equals(Arrays.asList("甲,乙","a\"b"))||!rows.get(2).equals(Arrays.asList("line\nbreak","")))throw new AssertionError(rows);
        StringWriter out=new StringWriter();TextConvert.csvCell(out,"x,\"y\"");
        if(!out.toString().equals("\"x,\"\"y\"\"\""))throw new AssertionError(out);
        if(!TextConvert.html("<script>&").contains("&lt;script&gt;&amp;"))throw new AssertionError("HTML not escaped");
        for(String bad:new String[]{"\"unfinished","a\"b","\"a\"b"})try{TextConvert.csv(bad);throw new AssertionError("accepted "+bad);}catch(IOException expected){}
        if(!TextConvert.csv("a,\n").equals(Collections.singletonList(Arrays.asList("a",""))))throw new AssertionError("trailing cell");
        if(TextConvert.csv("").size()!=0)throw new AssertionError("empty");
        StringWriter table=new StringWriter();
        TextConvert.table("001,<script>&,\n\"a,b\",\"c\nd\"",table,()->false);
        if(!table.toString().contains("<td>001</td><td>&lt;script&gt;&amp;</td><td></td>")
                ||!table.toString().contains("<td>a,b</td><td>c\nd</td>"))throw new AssertionError(table);
        try{TextConvert.table("a,b",table,()->true);throw new AssertionError("cancel");}
        catch(java.io.InterruptedIOException expected){}
        System.out.println("TextConvert tests passed");
    }
}
