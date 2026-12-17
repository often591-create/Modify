package com.often591.modify;

import java.util.*;

final class CaseNotes {
    final String sample;
    private final Map<Long,Integer> marks=new HashMap<>();
    CaseNotes(String id){sample=id;}
    private long key(IncidentIndex.Event e){return e.line*ReportEvidence.KINDS+e.kind;}
    int mark(IncidentIndex.Event e){return marks.getOrDefault(key(e),0);}
    int size(){return marks.size();}
    void set(IncidentIndex.Event e,int category){
        if(category<0||category>3)throw new IllegalArgumentException();
        if(category==0)marks.remove(key(e));else marks.put(key(e),category);
    }
    static boolean owns(IncidentIndex.Event e,String pkg){
        return !pkg.isEmpty()&&(e.owner.equals(pkg)||e.owner.startsWith(pkg+":"));
    }
    String summary(Collection<IncidentIndex.Event> events,String[] categories,String[] kinds){
        int[][] counts=new int[categories.length][kinds.length];
        for(IncidentIndex.Event e:events)counts[mark(e)][e.kind]++;
        StringBuilder result=new StringBuilder();
        for(int c=1;c<categories.length;c++){
            int total=0;
            for(int n:counts[c])total+=n;
            if(c>1)result.append("\n\n");
            result.append(categories[c]).append(" · ").append(total);
            for(int k=0;k<kinds.length;k++)if(counts[c][k]>0)
                result.append("\n  ").append(kinds[k]).append(" × ").append(counts[c][k]);
        }
        return result.toString();
    }
}
