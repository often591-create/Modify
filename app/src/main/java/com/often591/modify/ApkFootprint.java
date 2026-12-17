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
    final Map<Integer,Group> targets=new TreeMap<>(),bands=new TreeMap<>();
    static final int[] MIB={0,10,50,100,500};
    static int band(long bytes){
        if(bytes<=0)return -1;
        int bucket=0;
        while(bucket+1<MIB.length&&bytes>=MIB[bucket+1]*1048576L)bucket++;
        return bucket;
    }
    static Map<Integer,Group> matrix(long[] sizes,int[] sdk,int[] flags,int required){
        if(sizes.length!=sdk.length||sdk.length!=flags.length)throw new IllegalArgumentException();
        Map<Integer,Group> result=new TreeMap<>();
        for(int i=0;i<sizes.length;i++){
            if((flags[i]&required)!=required)continue;
            int target=Math.max(0,sdk[i]);
            if(target>Integer.MAX_VALUE/10-1)target=0;
            int key=target*10+band(sizes[i])+1;
            result.computeIfAbsent(key,k->new Group()).add(i,sizes[i]);
        }
        for(Group group:result.values())group.rows.sort((a,b)->Long.compare(sizes[b],sizes[a]));
        return result;
    }
    ApkFootprint(long[] sizes,int[] sdk){
        if(sizes.length!=sdk.length)throw new IllegalArgumentException();
        for(int i=0;i<sizes.length;i++)all.add(i,sizes[i]);
        all.rows.sort((a,b)->Long.compare(sizes[b],sizes[a]));
        long threshold=all.bytes-all.bytes/5;
        for(int i:all.rows){
            if(largest.bytes<threshold)largest.add(i,sizes[i]);
            bands.computeIfAbsent(band(sizes[i]),key->new Group()).add(i,sizes[i]);
            targets.computeIfAbsent(Math.max(0,sdk[i]),key->new Group()).add(i,sizes[i]);
        }
    }
}
