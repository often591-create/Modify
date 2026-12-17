package com.often591.modify;

import java.util.*;

final class ApkFootprint {
    static final class Group {
        final List<Integer> rows=new ArrayList<>();
        long bytes;
        int missing;
        void add(int index,long size){
            rows.add(index);
            if(size<=0)missing++;
            else bytes=Math.addExact(bytes,size);
        }
    }
    final Group all=new Group(),largest=new Group();
    final Map<Integer,Group> targets=new TreeMap<>();
    ApkFootprint(long[] sizes,int[] sdk){
        if(sizes.length!=sdk.length)throw new IllegalArgumentException();
        for(int i=0;i<sizes.length;i++)all.add(i,sizes[i]);
        all.rows.sort((a,b)->Long.compare(sizes[b],sizes[a]));
        long threshold=all.bytes-all.bytes/5;
        for(int i:all.rows){
            if(largest.bytes<threshold)largest.add(i,sizes[i]);
            targets.computeIfAbsent(Math.max(0,sdk[i]),key->new Group()).add(i,sizes[i]);
        }
    }
}
