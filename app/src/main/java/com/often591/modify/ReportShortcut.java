package com.often591.modify;

import java.util.Locale;

/** Local report commands. Treat text following the first separator as literal. */
final class ReportShortcut {
    enum Kind { TEXT, LINE }
    static final String EXTRA="report.shortcut";
    final Kind kind;
    final String value;
    final long line;
    private ReportShortcut(Kind kind,String value,long line){
        this.kind=kind;this.value=value;this.line=line;
    }
    boolean valid(){
        if(kind==Kind.LINE)return line>0;
        if(value.length()<2||value.length()>128)return false;
        for(int i=0;i<value.length();i++)if(Character.isISOControl(value.charAt(i)))return false;
        return true;
    }
    static ReportShortcut parse(String raw){
        if(raw==null)return null;
        int split=raw.indexOf(':'),wide=raw.indexOf('：');
        if(wide>=0&&(split<0||wide<split))split=wide;
        if(split<1)return null;
        String key=raw.substring(0,split).trim().toLowerCase(Locale.ROOT);
        String value=raw.substring(split+1).trim();
        if(key.equals("log"))return new ReportShortcut(Kind.TEXT,value,0);
        if(!key.equals("line"))return null;
        long number=0;
        if(value.length()<=18){
            for(int i=0;i<value.length();i++){
                int digit=Character.digit(value.charAt(i),10);
                if(digit<0){number=0;break;}
                number=number*10+digit;
            }
        }
        return new ReportShortcut(Kind.LINE,value,number);
    }
}
