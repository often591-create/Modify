package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** Stream one source without retaining its lines. Counts are evidence, not distinct incidents. */
final class ReportEvidence {
    interface Listener {
        void marker(int type,long line,long offset,String stamp,String owner,String text);
        void context(long line,long offset,String text);
    }
    Listener listener;
    static final int KINDS=14;
    static final int MAX_LINE=16384;
    final long[] counts=new long[KINDS];
    final long[] firstLine=new long[KINDS];
    final long[] firstOffset=new long[KINDS],lastOffset=new long[KINDS];
    private long cursor,lineOffset;
    final String[] stamps=new String[KINDS];
    final String[] owners=new String[KINDS];
    final long[] lastLine=new long[KINDS];
    final String[] lastStamp=new String[KINDS];
    final Map<String,Integer> affected=new HashMap<>();
    final Map<String,String> facts=new TreeMap<>();
    long lines, skipped;
    boolean binary, dump;
    private static final Pattern STAMP=Pattern.compile("^(?:\\d{4}-)?\\d\\d-\\d\\d[ T]\\d\\d:\\d\\d:\\d\\d(?:\\.\\d{1,9})?");
    private static final Pattern PACKAGE=Pattern.compile("(?:am_(?:anr|crash|kill)\\s*:\\s*\\[\\d+,\\s*\\d+,\\s*|ANR in |Process: |Cmdline: )([a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z0-9_]+)+(?:\\:[a-zA-Z0-9_]+)?)(?=[,\\s\\]]|$)");
    private static final Pattern PROP=Pattern.compile("^\\[(ro\\.(?:product\\.(?:manufacturer|model|brand|device|cpu\\.abi)|build\\.version\\.(?:sdk|release|security_patch)|hardware|board\\.platform|boot\\.bootreason))\\]: \\[([^\\p{C}\\[\\]]{1,96})\\]\\s*$");
    private static final Pattern MEM=Pattern.compile("^(MemTotal|MemAvailable|SwapTotal|SwapFree):\\s*(\\d{1,15}) kB\\s*$");
    private static final Pattern SIGNAL=Pattern.compile("^signal (?:4|5|6|7|8|11|31) \\(SIG[A-Z]+\\)");
    private static final Pattern LOG=Pattern.compile("\\b(am_anr|am_crash|am_kill|am_low_memory)\\s*:");
    private static final Pattern BATTERY=Pattern.compile("^\\s*(level|scale|voltage|temperature|health|status|charge counter):\\s*(-?\\d{1,12})\\s*$",Pattern.CASE_INSENSITIVE);
    private int batteryRemaining;
    private long exceptionLine=-5;
    private static final Pattern CAPTURE=Pattern.compile("^== dumpstate: (\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})");
    private static final Pattern BUILD=Pattern.compile("^(ro\\.(?:product\\.(?:model|device|brand|manufacturer)|build\\.version\\.(?:release|sdk|security_patch)|hardware|board\\.platform))=([^\\p{C}]{1,96})$");
    private void hit(int type,String line){
        Matcher time=STAMP.matcher(line);
        lastLine[type]=lines;
        lastOffset[type]=lineOffset;
        lastStamp[type]=time.find()?time.group():"";
        Matcher owner=PACKAGE.matcher(line);
        String pkg=owner.find()&&owner.group(1).length()<=180?owner.group(1):"";
        if(listener!=null)listener.marker(type,lines,lineOffset,lastStamp[type],pkg,line);
        if(!pkg.isEmpty()&&(affected.size()<32||affected.containsKey(pkg)))
            affected.put(pkg,affected.getOrDefault(pkg,0)+1);
        if(counts[type]++!=0)return;
        firstLine[type]=lines;
        firstOffset[type]=lineOffset;
        stamps[type]=lastStamp[type];
        owners[type]=pkg;
    }

    final long[] structure=new long[4];
    int structureCount(){
        int count=0;
        for(long number:structure)if(number>0)count++;
        return count;
    }
    int extraFields(){return facts.size()-(facts.containsKey("captured")?1:0);}
    private void mark(int index){
        markers|=1<<index;
        if(structure[index]==0)structure[index]=lines;
    }
    private static int section(String s){
        if(s.startsWith("== dumpstate:"))return 0;
        if(s.startsWith("Build fingerprint:")||s.startsWith("Build: "))return 1;
        if(s.startsWith("DUMP OF SERVICE "))return 2;
        if(s.startsWith("------ SYSTEM LOG")||s.startsWith("------ EVENT LOG")||
                s.startsWith("------ SYSTEM PROPERTIES")||s.startsWith("------ DUMPSYS"))return 3;
        return -1;
    }
    private void parse(String s){
        int index=section(s);
        if(index>=0)mark(index);
        if(s.startsWith("== dumpstate:")){
            Matcher m=CAPTURE.matcher(s);
            if(m.find())facts.putIfAbsent("captured",m.group(1));
        }
        if(s.startsWith("DUMP OF SERVICE "))batteryRemaining=0;
        if(s.contains("Current Battery Service state:"))batteryRemaining=28;
        else if(batteryRemaining>0){
            batteryRemaining--;
            Matcher b=BATTERY.matcher(s);
            if(b.matches()) facts.putIfAbsent("battery."+b.group(1).toLowerCase(Locale.ROOT),b.group(2));
        }
        if(s.startsWith("Linux version ")){
            String[] kernel=s.split("\\s+",4);
            if(kernel.length>=3&&kernel[2].matches("[a-zA-Z0-9._+-]{1,100}"))
                facts.putIfAbsent("kernel",kernel[2]);
        }
        if(s.startsWith("[ro.")){
            Matcher m=PROP.matcher(s);
            if(m.matches())facts.putIfAbsent(m.group(1),m.group(2));
        }else if(s.startsWith("ro.")){
            Matcher m=BUILD.matcher(s);
            if(m.matches())facts.putIfAbsent(m.group(1),m.group(2));
        }else if(s.startsWith("Mem")||s.startsWith("Swap")){
            Matcher m=MEM.matcher(s);
            if(m.matches())facts.putIfAbsent(m.group(1),m.group(2)+" kB");
        }
        if(s.contains("am_")){
            Matcher m=LOG.matcher(s);
            if(m.find())switch(m.group(1)){
                case "am_anr":hit(0,s);break;
                case "am_crash":hit(1,s);break;
                case "am_low_memory":hit(3,s);break;
                case "am_kill":hit(4,s);break;
            }
        }
        if(s.contains("ANR in ")&&!s.contains("am_anr"))hit(0,s);
        if(s.contains("FATAL EXCEPTION:")){
            hit(2,s);exceptionLine=lines;
        }else if(lines-exceptionLine<=3&&s.contains("Process: ")){
            Matcher owner=PACKAGE.matcher(s);
            if(owner.find()&&owner.group(1).length()<=180){
                String pkg=owner.group(1);
                if(firstLine[2]==exceptionLine)owners[2]=pkg;
                if(affected.size()<32||affected.containsKey(pkg))affected.put(pkg,affected.getOrDefault(pkg,0)+1);
                exceptionLine=-5;
            }
        }
        if(s.contains("Fatal signal ")||s.startsWith("signal ")&&SIGNAL.matcher(s).find())hit(5,s);
        if(s.contains("WATCHDOG KILLING SYSTEM PROCESS")||s.contains("WATCHDOG TIMEOUT"))hit(6,s);
        if(s.contains("java.lang.OutOfMemoryError")||s.contains("Out of memory: Killed process"))hit(7,s);
        if(s.contains("No space left on device")||s.contains("ENOSPC ("))hit(8,s);
        if(s.contains("I/O error")||s.contains("EXT4-fs error")||s.contains("F2FS-fs error"))hit(9,s);
        if(s.contains("thermal shutdown")||s.contains("THERMAL_STATUS_CRITICAL")||s.contains("THERMAL_STATUS_EMERGENCY"))hit(10,s);
        if(s.contains("Kernel panic")||s.contains("kernel panic"))hit(11,s);
        if(s.contains("UnknownHostException")||s.contains("EAI_AGAIN")||s.contains("DNS_PROBE_FINISHED"))hit(12,s);
        if(s.contains("Input dispatching timed out"))hit(13,s);
    }
    private void accept(byte[] line,int length,boolean overlong){
        lines++;
        if(overlong){skipped++;return;}
        if(length>0&&line[length-1]=='\r')length--;
        if(length==0)return;
        String value=new String(line,0,length,StandardCharsets.UTF_8);
        if(value.indexOf('\ufffd')>=0){
            damaged++;
            int bad=0;
            for(int i=0;i<value.length();i++)if(value.charAt(i)=='\ufffd')bad++;
            if(bad*5>value.length()){skipped++;return;}
            value=value.replace('\ufffd',' ');
        }
        if(lines==1&&value.startsWith("\ufeff"))value=value.substring(1);
        if(value.trim().isEmpty())return;
        readable++;
        if(lines<=32&&value.startsWith(" "))value=value.trim();
        if(listener!=null)listener.context(lines,lineOffset,value);
        parse(value);
    }
    private byte[] line;
    private int used;
    private boolean overlong;
    long padding,damaged;
    private long readable,controls;
    private int markers;
    void read(byte[] data,int length){
        if(binary)return;
        if(line==null)line=new byte[MAX_LINE];
        for(int i=0;i<length;i++){
            byte b=data[i];
            if(b>=0&&b<32&&b!='\r'&&b!='\n'&&b!='\t'){
                // Normalize the cache copy only, without shifting event offsets.
                if(b==0)padding++;
                else controls++;
                data[i]=b=' ';
            }
            if(b=='\n'){
                accept(line,used,overlong);
                lineOffset=cursor+i+1;
                used=0;overlong=false;
            }else if(used<line.length)line[used++]=b;
            else overlong=true;
        }
        cursor+=length;
    }
    void finish(){
        if(used!=0||overlong)accept(line,used,overlong);
        line=null;
        dump=sufficientStructure(markers)&&readable>=2&&readable>=skipped;
        binary=readable==0||controls*10>cursor||padding>0&&(!dump||padding*4>cursor);
        if(binary)dump=false;
    }
    private boolean sufficientStructure(int bits){
        int signals=Integer.bitCount(bits);
        if(extraFields()>0)signals++;
        // A standalone fingerprint in a tombstone does not identify a bug report.
        return bits!=0&&signals>=2&&((bits&~2)!=0||
                facts.containsKey("MemTotal")&&facts.containsKey("ro.product.model"));
    }
    void restoreStructure(long[] saved)throws IOException{
        int bits=0;
        for(int i=0;i<structure.length;i++){
            long number=saved[i];
            if(number<0||number>lines)throw new IOException();
            if(number==0)continue;
            for(int j=0;j<i;j++)if(saved[j]==number)throw new IOException();
            bits|=1<<i;
        }
        if(dump&&!sufficientStructure(bits))throw new IOException();
        System.arraycopy(saved,0,structure,0,structure.length);
    }
    void verifyStructure(File source,ReportLineMap map)throws IOException{
        if(map.lines()!=lines)throw new IOException();
        try(RandomAccessFile file=new RandomAccessFile(source,"r")){
            byte[] data=new byte[MAX_LINE+1];
            for(int i=0;i<structure.length;i++){
                long number=structure[i];
                if(number==0)continue;
                long pos=map.offset(file,number);
                file.seek(pos);
                int size=(int)Math.min(data.length,file.length()-pos);
                file.readFully(data,0,size);
                int n=0;
                while(n<size&&data[n]!='\n')n++;
                if(n>MAX_LINE)throw new IOException();
                ReportEvidence check=new ReportEvidence();
                check.lines=number-1;
                check.accept(data,n,false);
                if(check.structure[i]!=number)throw new IOException();
            }
        }
    }
}
