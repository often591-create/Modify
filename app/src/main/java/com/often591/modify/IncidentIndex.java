package com.often591.modify;

import java.io.*;
import java.util.*;
import java.util.regex.*;

/** Primary text only. File order, not wall-clock order. Raw log messages stay on disk. */
final class IncidentIndex implements ReportEvidence.Listener {
    static final int LIMIT=4096;
    static final class Event {
        final int kind;
        final long line,offset;
        final String stamp;
        String owner,exception="";
        Event(int kind,long line,long offset,String stamp,String owner){
            this.kind=kind;this.line=line;this.offset=offset;this.stamp=stamp;this.owner=owner;
        }
    }
    private static final Pattern PID=Pattern.compile("\\b(\\d{1,9})\\s+\\d{1,9}\\s+[EF]\\s+AndroidRuntime\\s*:");
    private static final Pattern PROCESS=Pattern.compile("\\bProcess: ([A-Za-z][\\w.]{0,179}(?::[\\w.]{1,60})?), PID: (\\d{1,9})\\b");
    private static final Pattern ERROR=Pattern.compile("(?:AndroidRuntime\\s*:\\s*|^)(?:Caused by: )?([\\w.$]{1,165}(?:Exception|Error))\\b");
    final Deque<Event> events=new ArrayDeque<>();
    final long[] totals=new long[ReportEvidence.KINDS];
    long count,skipped;
    private Event pending;
    private String pid;
    @Override public void marker(int kind,long line,long offset,String stamp,String owner,String text){
        if(events.size()==LIMIT)events.removeFirst();
        Event event=new Event(kind,line,offset,stamp,owner);
        events.addLast(event);totals[kind]++;count++;
        if(kind==2){
            Matcher process=PID.matcher(text);
            pid=process.find()?process.group(1):null;
            pending=pid==null?null:event;
        }
    }
    @Override public void context(long number,String text){
        if(pending==null)return;
        if(number-pending.line>16){pending=null;return;}
        if(!text.contains("AndroidRuntime"))return;
        Matcher log=PID.matcher(text);
        if(!log.find()||!pid.equals(log.group(1)))return;
        Matcher identity=PROCESS.matcher(text);
        if(identity.find()){
            if(pid.equals(identity.group(2))&&number-pending.line<=3)pending.owner=identity.group(1);
            else pending=null;
            return;
        }
        Matcher error=ERROR.matcher(text);
        if(error.find()&&(pending.exception.isEmpty()||text.contains("Caused by: ")))pending.exception=error.group(1);
    }
    static IncidentIndex scan(InputStream in,long expected,java.util.function.IntConsumer progress)throws IOException{
        ReportEvidence evidence=new ReportEvidence();
        IncidentIndex index=new IncidentIndex();evidence.listener=index;
        long bytes=0;
        int last=-1;
        byte[] buffer=new byte[65536];
        while(true){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int n=in.read(buffer);
            if(n<0)break;
            if(n==0||n>expected-bytes)throw new IOException("Unexpected report size");
            evidence.read(buffer,n);bytes+=n;
            int value=(int)(100*bytes/Math.max(1L,expected));
            if(value!=last){progress.accept(value);last=value;}
        }
        evidence.finish();
        if(bytes!=expected||evidence.binary)throw new IOException("Incomplete report");
        index.skipped=evidence.skipped;
        return index;
    }
    private static final int[][] GROUPS={{1,2,5},{0,6,13},{3,4,7},{8,9},{10,11}};
    static boolean includes(int kind,int type){
        if(kind>=-1)return kind==-1||kind==type;
        int group=-kind-2;
        if(group<0||group>=GROUPS.length)return false;
        for(int n:GROUPS[group])if(n==type)return true;
        return false;
    }
    static String hour(Event e){
        int i=e.stamp.indexOf(':');
        return i<0?"":e.stamp.substring(0,i).replace('T',' ')+":00";
    }
    List<Event> filter(int kind,String query,boolean reverse){
        List<Event> rows=new ArrayList<>();
        SmartQuery terms=new SmartQuery(query,false,false);
        for(Event e:events)if(includes(kind,e.kind)&&terms.matches(e.stamp+" "+e.owner+" "+e.exception+" "+e.line))rows.add(e);
        if(reverse)Collections.reverse(rows);
        return rows;
    }
}
