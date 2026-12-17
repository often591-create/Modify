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
    private final long[] chunks=new long[LIMIT],lastChunks=new long[LIMIT];
    private final int[] sizes=new int[LIMIT],lastSizes=new int[LIMIT];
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
    static final class Filter {
        final String query,required,excluded;
        final boolean exact;
        private final String primary,include,omit;
        Filter(String query,boolean exact,String required,String excluded){
            this.query=query.trim();this.required=required.trim();this.excluded=excluded.trim();this.exact=exact;
            if(this.query.length()<2||this.query.length()>128||this.required.length()>128||this.excluded.length()>128)
                throw new IllegalArgumentException();
            primary=fold(this.query);include=fold(this.required);omit=fold(this.excluded);
        }
        String fold(String text){return exact?text:text.toLowerCase(Locale.ROOT);}
        boolean contradictory(){return !omit.isEmpty()&&(primary.contains(omit)||include.contains(omit));}
    }
    private Filter filter;
    Filter filter(){return filter;}
    private boolean paging;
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
        page.filter=filter;
        page.read(input,point[0],point[1]);
        if(page.count!=Math.min(LIMIT,count-first))throw new IOException("Report changed");
        return page;
    }
    String term(){return filter.query;}
    boolean matchCase(){return filter.exact;}
    private int position(String text,String folded){
        String query=filter.query;
        if(folded.length()==text.length()&&filter.primary.length()==query.length())return folded.indexOf(filter.primary);
        // A lowercase mapping can expand a character. Keep indices in the original string.
        for(int i=0;i<=text.length()-query.length();i++)
            if(text.regionMatches(true,i,query,0,query.length()))return i;
        return -1;
    }
    private String preview(String text,int at){
        int from=Math.max(0,at-100),end=Math.min(text.length(),at+filter.query.length()+100);
        if(from>0&&Character.isLowSurrogate(text.charAt(from)))from--;
        if(end<text.length()&&Character.isLowSurrogate(text.charAt(end)))end++;
        return (from>0?"…":"")+text.substring(from,end)+(end<text.length()?"…":"");
    }
    long focus(RandomAccessFile file,int row,boolean tail)throws IOException{
        int slot=tail?tailIndex(row):row;
        long start=tail?lastChunks[slot]:chunks[slot];
        int size=tail?lastSizes[slot]:sizes[slot];
        byte[] data=new byte[size];
        file.seek(start);file.readFully(data);
        String text=new String(data,StandardCharsets.UTF_8);
        int at=position(text,filter.fold(text));
        if(at<0||!preview(text,at).equals(tail?lastText[slot]:excerpts.get(row)))throw new IOException("Report changed");
        if(at==0)return start;
        java.nio.ByteBuffer bytes=java.nio.ByteBuffer.wrap(data);
        // Count actual input bytes, including malformed sequences replaced during decoding.
        java.nio.charset.CharsetDecoder decoder=StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE);
        java.nio.CharBuffer prefix=java.nio.CharBuffer.allocate(at);
        decoder.decode(bytes,prefix,true);
        if(prefix.hasRemaining())throw new IOException("Invalid position");
        return start+bytes.position();
    }
    // Keep only the first hit until the entire line passes the optional filters.
    private String pending;
    private long pendingChunk;
    private int pendingSize;
    private boolean included,rejected;
    private void examine(byte[] data,int size,long chunk){
        if(size==0||rejected||pending!=null&&included&&filter.omit.isEmpty())return;
        String text=new String(data,0,size,StandardCharsets.UTF_8);
        String folded=filter.fold(text);
        if(!filter.omit.isEmpty()&&folded.contains(filter.omit)){rejected=true;return;}
        if(!included)included=filter.include.isEmpty()||folded.contains(filter.include);
        if(pending!=null)return;
        int at=position(text,folded);
        if(at<0)return;
        pendingChunk=chunk;pendingSize=size;pending=preview(text,at);
    }
    private void accept(long start,long number){
        if(rejected||!included||pending==null)return;
        if(remaining>0){remaining--;return;}
        if(!paging)checkpoint(start,number);
        int tail=(int)(count%LIMIT);
        lastChunks[tail]=pendingChunk;lastSizes[tail]=pendingSize;
        lastLines[tail]=number;lastOffsets[tail]=start;lastText[tail]=pending;
        if(count++<LIMIT){
            chunks[tail]=pendingChunk;sizes[tail]=pendingSize;
            offsets.add(start);lines.add(number);
            excerpts.add(pending);
        }
    }
    static LogLookup verifiedScan(InputStream stream,String query,boolean exact,byte[] expected)throws IOException{
        return verifiedScan(stream,new Filter(query,exact,"",""),expected);
    }
    static LogLookup verifiedScan(InputStream stream,Filter criteria,byte[] expected)throws IOException{
        LogLookup result=new LogLookup();result.filter=criteria;
        if(expected==null)return result.read(stream,0,1);
        java.security.MessageDigest digest;
        try{digest=java.security.MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException error){throw new IOException(error);}
        result.read(new java.security.DigestInputStream(stream,digest),0,1);
        if(!java.security.MessageDigest.isEqual(expected,digest.digest()))throw new IOException("Report changed");
        return result;
    }
    static LogLookup scan(InputStream stream,String query)throws IOException{
        return scan(stream,query,false);
    }
    static LogLookup scan(InputStream stream,String query,boolean exact)throws IOException{
        return verifiedScan(stream,query,exact,null);
    }
    // A valid UTF-8 character split by the chunk boundary must not turn into
    // a spurious U+FFFD match. Incomplete bytes are covered by the overlap.
    private static int completePrefix(byte[] line,int used){
        int last=used-1;
        while(last>used-4&&(line[last]&0xc0)==0x80)last--;
        int lead=line[last]&255;
        int width=lead>=0xf0&&lead<=0xf4?4:lead>=0xe0&&lead<=0xef?3:lead>=0xc2&&lead<=0xdf?2:1;
        return last+width>used?last:used;
    }
    private LogLookup read(InputStream stream,long cursor,long number)throws IOException{
        byte[] block=new byte[65536],line=new byte[16384];
        long start=cursor;
        int used=0;
        boolean longLine=false,skip=false;
        while(true){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int n=stream.read(block);
            if(n==0)throw new IOException();
            boolean end=n<0;
            for(int i=0;i<(end?1:n);i++){
                byte b=end?10:block[i];
                if(b=='\n'){
                    if(!skip)examine(line,used,cursor+i-used);
                    accept(start,number);
                    pending=null;included=rejected=false;
                    if(paging&&count==LIMIT)return this;
                    if(longLine)continued++;
                    used=0;longLine=skip=false;start=cursor+i+1;number++;
                }else if(!skip){
                    if(used==line.length){
                        longLine=true;
                        examine(line,completePrefix(line,used),cursor+i-used);
                        skip=rejected||pending!=null&&included&&filter.omit.isEmpty();
                        if(skip)continue;
                        // Preserve more than the longest UTF-8 query and any split code point.
                        used=1024;
                        while((line[line.length-used]&0xc0)==0x80&&used>1021)used--;
                        System.arraycopy(line,line.length-used,line,0,used);
                    }
                    line[used++]=b;
                }
            }
            if(end)return this;
            cursor+=n;
        }
    }
}
