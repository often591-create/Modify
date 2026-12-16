package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded, memory-only results, in original line order. */
final class LogLookup {
    static final int LIMIT=100;
    final List<Long> offsets=new ArrayList<>(),lines=new ArrayList<>();
    final List<String> excerpts=new ArrayList<>();
    private final long[] lastLines=new long[LIMIT],lastOffsets=new long[LIMIT];
    private final String[] lastText=new String[LIMIT];
    int tailIndex(int row){return (int)((count-1-row)%LIMIT);}
    long number(int row,boolean tail){return tail?lastLines[tailIndex(row)]:lines.get(row);}
    long offset(int row,boolean tail){return tail?lastOffsets[tailIndex(row)]:offsets.get(row);}
    String snippet(int row,boolean tail){
        return (tail?lastText[tailIndex(row)]:excerpts.get(row)).replaceAll("[\\p{Cc}\\p{Cf}]"," ");
    }
    long count,continued;
    private boolean match(byte[] data,int size,String term,long start,long number){
        if(size==0)return false;
        String text=new String(data,0,size,StandardCharsets.UTF_8);
        int at=text.toLowerCase(Locale.ROOT).indexOf(term);
        if(at<0)return false;
        at=Math.min(at,text.length());
        int from=Math.max(0,at-100),end=Math.min(text.length(),at+term.length()+100);
        String snippet=(from>0?"…":"")+text.substring(from,end)+(end<text.length()?"…":"");
        int tail=(int)(count%LIMIT);
        lastLines[tail]=number;lastOffsets[tail]=start;lastText[tail]=snippet;
        if(count++<LIMIT){
            offsets.add(start);lines.add(number);
            excerpts.add(snippet);
        }
        return true;
    }
    static LogLookup scan(InputStream stream,String query)throws IOException{
        String term=query.trim().toLowerCase(Locale.ROOT);
        if(term.length()<2||term.length()>128)throw new IllegalArgumentException();
        LogLookup result=new LogLookup();
        byte[] block=new byte[65536],line=new byte[16384];
        long cursor=0,start=0,number=1;
        int used=0;
        boolean longLine=false,matched=false;
        while(true){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int n=stream.read(block);
            if(n==0)throw new IOException();
            boolean end=n<0;
            for(int i=0;i<(end?1:n);i++){
                byte b=end?10:block[i];
                if(b=='\n'){
                    if(!matched)result.match(line,used,term,start,number);
                    if(longLine)result.continued++;
                    used=0;longLine=matched=false;start=cursor+i+1;number++;
                }else if(!matched){
                    if(used==line.length){
                        longLine=true;
                        matched=result.match(line,used,term,start,number);
                        // Preserve more than the longest UTF-8 query and any split code point.
                        used=1024;
                        System.arraycopy(line,line.length-used,line,0,used);
                    }
                    line[used++]=b;
                }
            }
            if(end)return result;
            cursor+=n;
        }
    }
}
