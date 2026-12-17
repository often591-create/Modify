package com.often591.modify;
import java.util.*;
import java.nio.charset.StandardCharsets;

final class LineChanges {
    private static final int LIMIT=100;
    final List<String> preview=new ArrayList<>();
    int added,removed;
    static String[] split(String text){
        if(text==null||text.length()>131072||text.trim().isEmpty()||text.getBytes(StandardCharsets.UTF_8).length>131072)return null;
        String[] rows=text.split("\\r?\\n",4002);
        if(rows.length>4001||rows.length==4001&&!rows[4000].isEmpty())return null;
        return rows[rows.length-1].isEmpty()?Arrays.copyOf(rows,rows.length-1):rows;
    }
    LineChanges(String[] before,String[] after){
        Map<String,Integer> tally=new LinkedHashMap<>();
        for(String row:before)tally.put(row,tally.getOrDefault(row,0)-1);
        for(String row:after)tally.put(row,tally.getOrDefault(row,0)+1);
        for(Map.Entry<String,Integer> item:tally.entrySet()){
            int delta=item.getValue();
            if(delta>0)added+=delta;else removed-=delta;
            if(delta!=0&&preview.size()<LIMIT){
                String line=item.getKey();
                if(line.length()>256)line=line.substring(0,256)+"…";
                preview.add((delta>0?"+":"−")+Math.abs(delta)+"  "+line.replaceAll("[\\p{Cc}\\p{Cf}]"," "));
            }
        }
    }
}
