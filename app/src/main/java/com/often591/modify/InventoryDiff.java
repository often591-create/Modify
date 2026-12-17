package com.often591.modify;

import java.util.*;

/** Compares the entire visible inventory. Absence alone does not establish removal. */
final class InventoryDiff {
    final int[] totals=new int[3];
    final List<String> packages=new ArrayList<>(),descriptions=new ArrayList<>();
    static String encode(long... metrics){
        StringBuilder out=new StringBuilder();
        for(long value:metrics){
            if(out.length()>0)out.append(',');
            out.append(value);
        }
        return out.toString();
    }
    private static String value(String raw){
        return raw.equals("-1")?"?":raw;
    }
    InventoryDiff(Map<String,?> before,Map<String,String> now,String[] types,String[] fields){
        Set<String> keys=new TreeSet<>(before.keySet());
        keys.addAll(now.keySet());
        for(String key:keys){
            Object stored=before.get(key);
            if(stored!=null&&!(stored instanceof String))throw new IllegalArgumentException();
            String old=(String)stored,current=now.get(key);
            if(Objects.equals(old,current))continue;
            int category=old==null?0:current==null?1:2;
            String[] from=old==null?null:old.split(",",-1);
            String[] to=current==null?null:current.split(",",-1);
            if(from!=null&&from.length!=fields.length||to!=null&&to.length!=fields.length)
                throw new IllegalArgumentException();
            StringBuilder change=new StringBuilder(types[category]).append(" · ").append(key);
            for(int i=0;i<fields.length;i++){
                if(from!=null&&to!=null&&from[i].equals(to[i]))continue;
                change.append('\n').append(fields[i]).append("  ");
                if(from!=null)change.append(value(from[i]));
                if(category==2)change.append(" → ");
                if(to!=null)change.append(value(to[i]));
            }
            totals[category]++;packages.add(key);descriptions.add(change.toString());
        }
    }
}
