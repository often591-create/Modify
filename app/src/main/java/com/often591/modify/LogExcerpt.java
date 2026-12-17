package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** A bounded window centred on the matching bytes, not the beginning of a long record. */
final class LogExcerpt {
    final String text;
    final int from,to;
    final long byteOffset;

    LogExcerpt(RandomAccessFile file,LogLookup matches,int row,boolean tail,int radius)throws IOException{
        this(file,matches.number(row,tail),matches.offset(row,tail),matches.focus(file,row,tail),matches.term().length(),radius);
    }
    LogExcerpt(RandomAccessFile file,long line,long offset,int radius)throws IOException{
        this(file,line,offset,offset,0,radius);
    }
    private LogExcerpt(RandomAccessFile file,long line,long lineStart,long focus,int length,int radius)throws IOException{
        if(radius<0||radius>30)throw new IllegalArgumentException();
        byteOffset=focus;
        long start=Math.max(0,byteOffset-16384);
        int mark=(int)(byteOffset-start);
        if(byteOffset<lineStart||byteOffset>=file.length())throw new IOException();
        byte[] raw=new byte[(int)Math.min(file.length()-start,mark+16384)];
        file.seek(start);file.readFully(raw);
        int begin=(int)Math.max(0,lineStart-start);
        int p=begin;
        long current=line;
        while(p>0&&line-current<radius){
            if(raw[p-1]!='\n')throw new IOException();
            int previous=p-1;
            while(previous>0&&raw[previous-1]!='\n')previous--;
            if(previous==0&&start>0)break;
            p=previous;current--;
        }
        StringBuilder out=new StringBuilder();
        int hit=-1,highlightEnd=-1;
        while(p<raw.length&&current<=line+radius){
            int end=p;
            while(end<raw.length&&raw[end]!='\n')end++;
            boolean selected=current==line;
            if(selected&&(mark<p||mark>end||mark==end&&length>0))throw new IOException();
            int lineLabel=out.length();
            out.append(selected?"▶ ":"  ").append(current).append("  ");
            int left=selected?Math.max(p,mark-768):p;
            if(left>p||selected&&start>lineStart){
                out.append('…');
                while(left<mark&&(raw[left]&0xc0)==0x80)left++;
            }
            int right=Math.min(end,selected?mark+3072:left+1024);
            if(right<end)while(right>left&&(raw[right]&0xc0)==0x80)right--;
            if(selected){
                append(out,raw,left,mark);hit=out.length();
                append(out,raw,mark,right);
                if(out.length()-hit<length)throw new IOException();
                if(length==0){highlightEnd=hit;hit=lineLabel;}
                else highlightEnd=hit+length;
            }else append(out,raw,left,right);
            if(right<end||end==raw.length&&start+end<file.length())out.append('…');
            out.append('\n');
            p=end+1;current++;
        }
        if(hit<0)throw new IOException();
        text=out.toString();from=hit;to=highlightEnd;
    }
    private static void append(StringBuilder out,byte[] bytes,int from,int to){
        String value=new String(bytes,from,to-from,StandardCharsets.UTF_8);
        for(int i=0;i<value.length();){
            int cp=value.codePointAt(i);
            int size=Character.charCount(cp);
            if(Character.isISOControl(cp)||Character.getType(cp)==Character.FORMAT){
                for(int n=0;n<size;n++)out.append(' ');
            }else out.appendCodePoint(cp);
            i+=size;
        }
    }
}
