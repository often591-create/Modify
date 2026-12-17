package com.often591.modify;

import java.util.*;

final class PermissionDrift {
    static final class Entry {
        final AccessPolicy.Row before,now;
        final List<Integer> indices=new ArrayList<>();
        Entry(AccessPolicy.Row before,AccessPolicy.Row now){this.before=before;this.now=now;}
        AccessPolicy.Row identity(){return now==null?before:now;}
    }
    final Map<AccessPolicy.Delta,List<Entry>> groups=new EnumMap<>(AccessPolicy.Delta.class);
    void add(AccessPolicy.Row before,AccessPolicy.Row now,boolean tracking,int filter){
        if(!tracking)return;
        Map<AccessPolicy.Delta,Entry> byKind=new EnumMap<>(AccessPolicy.Delta.class);
        for(int i=0;i<AccessPolicy.NAMES.length;i++){
            if(filter>=0&&filter!=i)continue;
            AccessPolicy.Delta kind=AccessPolicy.delta(before,now,i,true);
            if(kind==AccessPolicy.Delta.NONE)continue;
            Entry item=byKind.get(kind);
            if(item==null){
                item=new Entry(before,now);byKind.put(kind,item);
                groups.computeIfAbsent(kind,k->new ArrayList<>()).add(item);
            }
            item.indices.add(i);
        }
    }
}
