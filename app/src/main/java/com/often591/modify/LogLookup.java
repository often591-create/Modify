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
    // Retain one byte offset and line number per 100 matches, thinning on very large files.
    private static final int MAX_POINTS=4096;
    private final List<long[]> points=new ArrayList<>();
    private long stride=LIMIT,remaining;
    private String query;
    private boolean exact,paging;
    private void checkpoint(long start,long number){
        if(count%stride!=0)return;
        if(points.size()==MAX_POINTS){
            for(int i=0;i<MAX_POINTS/2;i++)points.set(i,points.get(i*2));
            points.subList(MAX_POINTS/2,MAX_POINTS).clear();
            stride*=2;
        }
        points.add(new long[]{start,number});
    }
    LogLookup page(FileInputStream input,long first)throws IOException{
        if(first<0||first>=count||paging)throw new IllegalArgumentException();
        int index=(int)(first/stride);
        long[] point=points.get(index);
        input.getChannel().position(point[0]);
        LogLookup page=new LogLookup();
        page.paging=true;page.remaining=first-index*stride;
        page.query=query;page.exact=exact;
        page.read(input,point[0],point[1]);
        if(page.count!=Math.min(LIMIT,count-first))throw new IOException("Report changed");
        return page;
    }
    private boolean match(byte[] data,int size,String term,long start,long number){
        if(size==0)return false;
        String text=new String(data,0,size,StandardCharsets.UTF_8);
        int at=(exact?text:text.toLowerCase(Locale.ROOT)).indexOf(term);
        if(at<0)return false;
        if(remaining>0){remaining--;return true;}
        if(!paging)checkpoint(start,number);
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
        return scan(stream,query,false);
    }
    static LogLookup scan(InputStream stream,String query,boolean exact)throws IOException{
        String raw=query.trim();
        if(raw.length()<2||raw.length()>128)throw new IllegalArgumentException();
        LogLookup result=new LogLookup();
        result.exact=exact;result.query=exact?raw:raw.toLowerCase(Locale.ROOT);
        return result.read(stream,0,1);
    }
    private LogLookup read(InputStream stream,long cursor,long number)throws IOException{
        LogLookup result=this;
        String term=query;
        byte[] block=new byte[65536],line=new byte[16384];
        long start=cursor;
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
                    if(paging&&count==LIMIT)return this;
                    if(longLine)result.continued++;
                    used=0;longLine=matched=false;start=cursor+i+1;number++;
                }else if(!matched){
                    if(used==line.length){
                        longLine=true;
                        matched=result.match(line,used,term,start,number);
                        if(paging&&count==LIMIT)return this;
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
