package com.often591.modify;

import java.util.*;
final class StorageProfile {
    static final long MIB=1L<<20;
    static int band(long size){
        return size<0?0:size==0?1:size<MIB?2:size<10*MIB?3:size<100*MIB?4:size<1024*MIB?5:6;
    }
    static String suffix(String name){
        if(name==null)return "";
        int dot=name.lastIndexOf('.');
        if(dot<1||name.length()-dot>13||dot==name.length()-1)return "";
        String ext=name.substring(dot+1);
        for(int i=0;i<ext.length();i++)if(!Character.isLetterOrDigit(ext.charAt(i)))return "";
        return "."+ext.toLowerCase(Locale.ROOT);
    }
    static class Group {
        final String key;
        long bytes;
        int items,unknown;
        boolean overflow;
        Group(String key){this.key=key;}
        long weight(boolean count){return count?items:bytes;}
    }
    private final Map<String,Group> groups=new TreeMap<>();
    void add(String key,long bytes){
        Group g=groups.computeIfAbsent(key,Group::new);
        g.items++;
        if(bytes<0)g.unknown++;
        else if(Long.MAX_VALUE-g.bytes<bytes){g.overflow=true;g.bytes=Long.MAX_VALUE;}
        else g.bytes+=bytes;
    }
    List<Group> sorted(boolean count){
        List<Group> rows=new ArrayList<>(groups.values());
        rows.sort((a,b)->Long.compare(b.weight(count),a.weight(count)));
        return rows;
    }
}
