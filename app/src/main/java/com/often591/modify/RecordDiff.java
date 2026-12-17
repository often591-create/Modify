package com.often591.modify;

import java.util.*;

/** Keyed display records only. Never carry a restore operation or a writable file handle. */
final class RecordDiff {
    final Map<String,String> rows=new TreeMap<>();
    void put(String key,String value){
        if(key==null||key.isEmpty()||value==null||rows.containsKey(key))throw new IllegalArgumentException();
        rows.put(key,value);
    }
    List<String> compare(RecordDiff next,boolean includeEqual){
        SortedSet<String> keys=new TreeSet<>(rows.keySet());
        keys.addAll(next.rows.keySet());
        List<String> lines=new ArrayList<>();
        for(String key:keys){
            String a=rows.get(key),b=next.rows.get(key);
            boolean same=Objects.equals(a,b);
            if(!same||includeEqual)lines.add((same?"= ":a==null?"+ ":b==null?"− ":"Δ ")+key+
                "\nA  "+(a==null?"—":a)+"\nB  "+(b==null?"—":b));
        }
        return lines;
    }
    static Map<String,List<Integer>> collisions(List<String> paths){
        Map<String,List<Integer>> grouped=new TreeMap<>();
        for(int i=0;i<paths.size();i++){
            String key=paths.get(i);
            if(key!=null&&!key.isEmpty())grouped.computeIfAbsent(key,k->new ArrayList<>()).add(i);
        }
        grouped.values().removeIf(ids->ids.size()<2);
        return grouped;
    }
}
