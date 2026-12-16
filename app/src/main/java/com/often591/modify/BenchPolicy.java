package com.often591.modify;

import java.util.List;

/** Selection order determines which copy to keep. Unknown and failed reads are never equal. */
final class BenchPolicy {
    private BenchPolicy() {}
    static final class Groups {
        final int[] group;
        final boolean[] extra;
        int copies, sets;
        long bytes;
        Groups(int n){ group=new int[n]; extra=new boolean[n]; }
    }
    static Groups group(List<FileIntegrity.Result> results) {
        Groups g=new Groups(results.size());
        for(int i=0;i<results.size();i++){
            FileIntegrity.Result r=results.get(i);
            if(r==null)continue;
            for(int j=0;j<i;j++){
                if(!r.sameContent(results.get(j)))continue;
                if(g.group[j]==0)g.group[j]=++g.sets;
                g.group[i]=g.group[j];g.extra[i]=true;g.copies++;
                g.bytes=Long.MAX_VALUE-g.bytes<r.bytes?Long.MAX_VALUE:g.bytes+r.bytes;
                break;
            }
        }
        return g;
    }
    static String clean(String name){
        if(name==null)return "";
        int length=Math.min(name.length(),256);
        if(length>0&&Character.isHighSurrogate(name.charAt(length-1)))length--;
        return name.substring(0,length).replaceAll("[\\p{Cntrl}\\p{Cf}\\p{Zl}\\p{Zp}/\\\\]","_").trim();
    }
}
