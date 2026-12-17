package com.often591.modify;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** ZIP directory accounting only: no decompression or classes loaded from inspected apps. */
final class ApkSpace {
    static final int TOP=100,MAX_ENTRIES=200000;
    static final class Size {
        long packed,raw;int count;
        void add(long p,long n){
            packed=Math.addExact(packed,p);raw=Math.addExact(raw,n);count++;
        }
    }
    static final class Item {
        final String part,name;
        final long packed,raw;
        Item(String part,String name,long packed,long raw){
            this.part=part;this.name=clean(name);this.packed=packed;this.raw=raw;
        }
    }
    private static final Comparator<Item> ORDER=Comparator.comparingLong((Item e)->e.packed)
        .thenComparing(e->e.part).thenComparing(e->e.name);
    final Size total=new Size();
    final Size[] groups=new Size[7];
    final Map<String,Size> abi=new TreeMap<>(),parts=new LinkedHashMap<>();
    private final PriorityQueue<Item> top=new PriorityQueue<>(ORDER);
    private int visited;
    long bytes;
    ApkSpace(){for(int i=0;i<groups.length;i++)groups[i]=new Size();}
    List<Item> largest(){
        List<Item> copy=new ArrayList<>(top);copy.sort(ORDER.reversed());return copy;
    }
    static String clean(String s){
        return s.substring(0,Math.min(200,s.length())).replaceAll("\\p{C}"," ");
    }
    static int kind(String name){
        if(name.startsWith("classes")&&name.endsWith(".dex")&&name.indexOf('/')<0)return 0;
        if(name.startsWith("lib/"))return 1;
        if(name.startsWith("res/")||name.equals("resources.arsc"))return 2;
        if(name.startsWith("assets/"))return 3;
        if(name.startsWith("META-INF/"))return 4;
        return name.equals("AndroidManifest.xml")?5:6;
    }
    void inspect(File file,String part)throws IOException{
        if(parts.containsKey(part))throw new IOException();
        Size section=new Size();parts.put(part,section);
        long length=file.length();
        try(ZipFile zip=new ZipFile(file)){
            Enumeration<? extends ZipEntry> listing=zip.entries();
            while(listing.hasMoreElements()){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(++visited>MAX_ENTRIES)throw new IOException();
                ZipEntry e=listing.nextElement();if(e.isDirectory())continue;
                String key=e.getName();long packed=e.getCompressedSize(),raw=e.getSize();
                if(key.length()>4096||packed<0||raw<0||packed>length)throw new IOException();
                int category=kind(key);
                if(category==1){
                    int end=key.indexOf('/',4);
                    String arch=end>4&&end<=48?clean(key.substring(4,end)):"?";
                    if(!abi.containsKey(arch)&&abi.size()>=64)arch="?";
                    abi.computeIfAbsent(arch,k->new Size()).add(packed,raw);
                }
                groups[category].add(packed,raw);section.add(packed,raw);total.add(packed,raw);
                if(top.size()<TOP||packed>=top.peek().packed){
                    top.offer(new Item(part,key,packed,raw));if(top.size()>TOP)top.poll();
                }
            }
        }
        if(section.packed>length||section.count==0||file.length()!=length)throw new IOException();
        bytes=Math.addExact(bytes,length);
    }
}
