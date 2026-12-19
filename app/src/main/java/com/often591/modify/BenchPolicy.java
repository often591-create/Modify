package com.often591.modify;

import java.util.List;

/** Selection order determines which copy to keep. Unknown and failed reads are never equal. */
final class BenchPolicy {
    private static final java.util.regex.Pattern UNSAFE_NAME=java.util.regex.Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Zl}\\p{Zp}/\\\\]");
    private BenchPolicy() {}
    static int[] keepers(Groups groups){
        int[] keep=new int[groups.sets+1];
        java.util.Arrays.fill(keep,-1);
        for(int i=0;i<groups.group.length;i++){
            int g=groups.group[i];
            if(g>0&&keep[g]<0)keep[g]=i;
        }
        return keep;
    }
    static boolean[] deselect(Groups groups,int[] keep){
        if(keep.length!=groups.sets+1)throw new IllegalArgumentException();
        for(int g=1;g<keep.length;g++)
            if(keep[g]<0||keep[g]>=groups.group.length||groups.group[keep[g]]!=g)throw new IllegalArgumentException();
        boolean[] remove=new boolean[groups.group.length];
        for(int i=0;i<remove.length;i++)remove[i]=groups.group[i]!=0&&keep[groups.group[i]]!=i;
        return remove;
    }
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
        return UNSAFE_NAME.matcher(name.substring(0,length)).replaceAll("_").trim();
    }
}
