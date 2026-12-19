package com.often591.modify;

import java.io.IOException;
import java.util.Locale;
import java.util.regex.*;

/** Fixed queries only. No user-supplied command, connection attempt or automatic retry. */
final class FleetReading {
    interface Reader {String read(String query,int limit,int timeout) throws IOException;}
    static String collect(Reader client)throws IOException{
        String model=field(client.read("getprop ro.product.model",2048,4000));
        String os=field(client.read("getprop ro.build.version.release",2048,4000));
        String battery=client.read("dumpsys battery",16384,4000);
        Integer level=number(battery,"level"),scale=number(battery,"scale");
        Integer temp=number(battery,"temperature"),mv=number(battery,"voltage");
        String charge=level!=null&&scale!=null&&scale>0&&level>=0&&level<=scale?
            Math.round(level*100d/scale)+"%":"—";
        return model+" · Android "+os+"\n"+charge+"   "+
            (temp==null?"—":String.format(Locale.ROOT,"%.1f°C",temp/10d))+"   "+
            (mv==null||mv<=0?"—":mv+" mV");
    }
    private static String field(String text)throws IOException{
        String s=text.trim();
        if(s.isEmpty()||s.length()>160||Pattern.compile("[\\p{Cc}\\p{Cf}]").matcher(s).find())
            throw new IOException("Invalid device field");
        return s;
    }
    private static Integer number(String text,String label){
        Matcher m=Pattern.compile("(?m)^[ \\t]*"+label+":[ \\t]*(-?\\d{1,8})[ \\t]*\\r?$").matcher(text);
        return m.find()?Integer.valueOf(m.group(1)):null;
    }
}
