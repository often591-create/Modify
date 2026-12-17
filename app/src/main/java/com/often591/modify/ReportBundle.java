package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** All three import routes share decoding, limits, source identities and main-file selection. */
final class ReportBundle {
    static final int MAX_FILES=65536, MAX_SOURCES=4096;
    static final int TEXT=0, OTHER=1, BINARY=2, EMPTY=3, UNREADABLE=4, UNSAFE=5, INDEX=6;
    static final String INDEX_FILE="sources.dat";
    static final class Source {
        final String name;
        long bytes;
        int state;
        boolean primary;
        ReportEvidence evidence;
        File staged;
        byte[] sha;
        Source(String name,int state){this.name=name;this.state=state;}
    }
    final List<Source> sources=new ArrayList<>();
    final File dir;
    private long remaining;
    private final byte[] block=new byte[65536];
    private final Map<String,String> pointers=new HashMap<>();
    private boolean expected;
    boolean verified;
    private static boolean namedMain(String path){
        String name=leaf(path).toLowerCase(Locale.ROOT);
        return name.equals("dumpstate.txt")||name.equals("bugreport.txt")||
                (name.startsWith("bugreport-")||name.startsWith("bugreport_"))&&name.endsWith(".txt");
    }
    private int visited, textCount;
    int omitted;
    String kind="FILE";
    private String sample=UUID.randomUUID().toString();
    private int nameBytes;
    private int nested;
    volatile String phase="";
    static boolean reportZip(String path){
        String name=leaf(path).toLowerCase(Locale.ROOT);
        return name.endsWith(".zip")&&(name.contains("bugreport")||name.contains("bug_report")
                ||name.contains("bug-report")||name.startsWith("dumpstate"));
    }
    ReportBundle(File dir,long limit){this.dir=dir;remaining=limit;}
    static void check() throws InterruptedIOException {
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    static boolean candidate(String name){
        String lower=name.toLowerCase(Locale.ROOT);
        String leaf=lower.substring(lower.lastIndexOf('/')+1);
        if(leaf.endsWith(".pb")||leaf.endsWith(".zip")||leaf.endsWith(".gz")||leaf.endsWith(".bin")
                ||leaf.endsWith(".png")||leaf.endsWith(".jpg")||leaf.endsWith(".mp4"))return false;
        return leaf.endsWith(".txt")||leaf.endsWith(".log")||leaf.endsWith(".trace")||leaf.endsWith(".traces")
                ||leaf.endsWith(".dump")||leaf.endsWith(".report")||leaf.equals("report")||leaf.equals("system_log")
                ||leaf.endsWith(".out")||leaf.endsWith(".prop")||leaf.startsWith("logcat")
                ||leaf.matches(".+\\.(log|txt)\\.\\d{1,4}")||leaf.equals("kernel")
                ||leaf.equals("meminfo")||leaf.equals("kmsg")||leaf.startsWith("console-ramoops")
                ||leaf.startsWith("dmesg")||leaf.startsWith("tombstone_")||leaf.startsWith("anr_")
                ||leaf.startsWith("dumpstate")||leaf.startsWith("bugreport")||leaf.equals("last_kmsg")
                ||lower.contains("fs/cache/recovery/")||lower.contains("fs/mnt/rescue/")
                ||lower.contains("fs/data/anr/")||lower.contains("fs/data/tombstones/");
    }
    static String parent(String name){return name.substring(0,name.lastIndexOf('/')+1);}
    static String leaf(String name){return name.substring(name.lastIndexOf('/')+1);}
    private static boolean valid(String name){
        return name!=null&&BugReportFiles.safePath(name)&&!name.matches(".*[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}].*")
                &&name.indexOf('\n')<0&&name.indexOf('\r')<0;
    }
    private void account()throws IOException{
        check();
        if(++visited>MAX_FILES)throw new BugReportFiles.Invalid("tooManyEntries");
    }
    void skip(String name,int state)throws IOException{
        if(state==UNREADABLE&&(namedMain(name)||reportZip(name)||leaf(name).equalsIgnoreCase("main_entry.txt")))
            throw new BugReportFiles.Invalid("invalidMain");
        account();
        if(sources.size()<MAX_SOURCES&&nameBytes<1024*1024){
            String label=valid(name)?name:"—";
            sources.add(new Source(label,state));
            nameBytes+=label.length();
        }else omitted++;
    }
    void input(InputStream raw,String name)throws IOException{
        BufferedInputStream in=new BufferedInputStream(raw,65536);
        in.mark(4);
        int a=in.read(),b=in.read(),c=in.read(),d=in.read();
        in.reset();
        if(a=='P'&&b=='K'&&(c==3&&d==4||c==5&&d==6)){
            kind="ZIP";
            expected=name!=null&&reportZip(name);
            archive(in,"",0);
        }else if(a==0x1f&&b==0x8b&&c==8){
            String label=valid(name)?name:"report.txt";
            if(label.toLowerCase(Locale.ROOT).endsWith(".gz"))label=label.substring(0,label.length()-3);
            if(label.isEmpty()||label.toLowerCase(Locale.ROOT).endsWith(".tar"))throw new BugReportFiles.Invalid("invalidMain");
            long max=remaining;
            InputStream limited=new FilterInputStream(in){
                long budget=max;
                @Override public int read()throws IOException{
                    check();int value=super.read();
                    if(value>=0&&--budget<0)throw new BugReportFiles.Invalid("tooLarge");
                    return value;
                }
                @Override public int read(byte[] data,int off,int len)throws IOException{
                    check();int n=super.read(data,off,(int)Math.min(budget+1,len));
                    if(n>budget)throw new BugReportFiles.Invalid("tooLarge");
                    if(n>0)budget-=n;
                    return n;
                }
                @Override public void close(){}
            };
            try(GZIPInputStream gzip=new GZIPInputStream(limited,65536)){
                file(label,gzip,true);
            }
        }else{
            if(name!=null&&(name.toLowerCase(Locale.ROOT).endsWith(".zip")||name.toLowerCase(Locale.ROOT).endsWith(".gz")))
                throw new BugReportFiles.Invalid("invalidMain");
            file(valid(name)?name:"report.txt",in,true);
        }
    }
    private void archive(InputStream input,String prefix,int depth)throws IOException{
        // A nested inflater owns only its view of this entry, never the parent archive.
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(new FilterInputStream(input){
            @Override public void close(){}
        },65536))){
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                check();
                String name=prefix+entry.getName();
                if(entry.isDirectory()){account();drain(zip,null,null);}
                else if(valid(entry.getName())&&valid(name)&&reportZip(name))nested(name,zip,depth+1);
                else file(name,zip,false);
                zip.closeEntry();
            }
        }
    }
    private void nested(String name,InputStream input,int depth)throws IOException{
        account();
        if(depth>3||++nested>16)throw new BugReportFiles.Invalid("depth");
        phase="nested";
        // Charge the embedded ZIP and its expanded payload against the same global limit.
        InputStream limited=new FilterInputStream(input){
            @Override public int read(byte[] bytes,int off,int len)throws IOException{
                check();
                int n=super.read(bytes,off,(int)Math.min(len,remaining+1));
                if(n>remaining)throw new BugReportFiles.Invalid("tooLarge");
                if(n>0)remaining-=n;
                return n;
            }
        };
        int before=sources.size();
        archive(limited,name+"!/",depth);
        // ZipInputStream stops before the central directory. Consume the tail for CRC and quota checks.
        byte[] tail=new byte[8192];
        while(limited.read(tail,0,tail.length)>0)check();
        boolean found=false;
        for(int i=before;i<sources.size();i++){
            Source item=sources.get(i);
            if(item.state==TEXT&&item.evidence.dump){found=true;break;}
        }
        if(!found)throw new BugReportFiles.Invalid("nested");
        phase="";
    }
    private long drain(InputStream in,OutputStream out,ReportEvidence scan)throws IOException{
        long bytes=0;
        while(true){
            check();
            int n=in.read(block,0,(int)Math.min(remaining+1,block.length));
            if(n<0)break;
            if(n==0)throw new BugReportFiles.Invalid("emptyRead");
            if(n>remaining)throw new BugReportFiles.Invalid("tooLarge");
            remaining-=n;bytes+=n;
            if(scan!=null)scan.read(block,n);
            if(out!=null&&!scan.binary)out.write(block,0,n);
        }
        return bytes;
    }
    void file(String name,InputStream in,boolean single)throws IOException{
        if(valid(name)&&(namedMain(name)||leaf(name).equalsIgnoreCase("main_entry.txt")))expected=true;
        if(!single&&valid(name)&&reportZip(name)){nested(name,in,1);return;}
        if(!valid(name)||!single&&!candidate(name)){
            skip(name,valid(name)?OTHER:UNSAFE);
            drain(in,null,null);
            return;
        }
        account();
        if(++textCount>MAX_SOURCES||nameBytes+name.length()>2*1024*1024)
            throw new BugReportFiles.Invalid("tooManyEntries");
        nameBytes+=name.length();
        Source src=new Source(name,TEXT);
        File stage=new File(dir,"data-"+textCount);
        if(!stage.createNewFile())throw new BugReportFiles.Invalid("workdir");
        ReportEvidence scan=new ReportEvidence();
        java.security.MessageDigest digest=sha256();
        try(OutputStream out=new BufferedOutputStream(new java.security.DigestOutputStream(new FileOutputStream(stage),digest),65536)){
            PushbackInputStream stream=new PushbackInputStream(in,512);
            int first=stream.read(),second=stream.read();
            if(first==255&&second==254||first==254&&second==255){
                if(remaining<2)throw new BugReportFiles.Invalid("tooLarge");
                remaining-=2;
                src.bytes=decode(stream,out,scan,first==255);
            }else{
                if(second>=0)stream.unread(second);
                if(first>=0)stream.unread(first);
                int order=0;
                if(first==0||second==0){
                    int size=0;
                    while(size<512){
                        check();
                        int n=stream.read(block,size,512-size);
                        if(n<0)break;
                        if(n==0)throw new BugReportFiles.Invalid("emptyRead");
                        size+=n;
                    }
                    stream.unread(block,0,size);
                    order=byteOrder(block,size);
                }
                src.bytes=order==0?drain(stream,out,scan):decode(stream,out,scan,order==1);
            }
        }
        src.sha=digest.digest();
        scan.finish();
        if(!single&&leaf(name).equalsIgnoreCase("main_entry.txt")&&(scan.binary||src.bytes>4096||scan.damaged!=0||scan.padding!=0))
            throw new BugReportFiles.Invalid("invalidMain");
        if(src.bytes==0||scan.binary||scan.lines==scan.skipped&&scan.lines>0){
            src.state=src.bytes==0?EMPTY:BINARY;
            if(!stage.delete())throw new IOException();
        }else if(!single&&leaf(name).equalsIgnoreCase("main_entry.txt")){
            src.state=INDEX;
            if(src.bytes<=4096){
                try(BufferedReader r=new BufferedReader(new InputStreamReader(new FileInputStream(stage),StandardCharsets.UTF_8))){
                    String line=r.readLine();
                    if(line==null)throw new BugReportFiles.Invalid("invalidMain");
                    if(line.startsWith("\ufeff"))line=line.substring(1);
                    line=line.trim();
                    if(line.isEmpty()||!valid(line)||pointers.put(parent(name),parent(name)+line)!=null)
                        throw new BugReportFiles.Invalid("invalidMain");
                    while((line=r.readLine())!=null)if(!line.trim().isEmpty())
                        throw new BugReportFiles.Invalid("invalidMain");
                }
            }
            if(!stage.delete())throw new IOException();
        }else{
            src.staged=stage;
            src.evidence=scan;
        }
        sources.add(src);
    }
    // For BOM-less text, require a strong alternating ASCII pattern. Do not infer from padding alone.
    static int byteOrder(byte[] data,int size){
        int pairs=size/2,le=0,be=0;
        if(pairs<12)return 0;
        for(int i=0;i<pairs;i++){
            int a=data[2*i]&255,b=data[2*i+1]&255;
            if(b==0&&(a>=32&&a<=126||a==13||a==10||a==9))le++;
            if(a==0&&(b>=32&&b<=126||b==13||b==10||b==9))be++;
        }
        if(le*10>=pairs*8&&be==0)return 1;
        if(be*10>=pairs*8&&le==0)return 2;
        return 0;
    }
    // Keep both input bytes and the normalized UTF-8 staging file within the same quota.
    private long decode(InputStream stream,OutputStream out,ReportEvidence scan,boolean little)throws IOException{
        long limit=remaining;
        Reader reader=new InputStreamReader(stream,little?StandardCharsets.UTF_16LE:StandardCharsets.UTF_16BE);
        char[] chars=new char[8193];
        long written=0,read=0;
        int carry=0;
        while(true){
            check();
            int n=reader.read(chars,carry,8192);
            if(n<0)break;
            read+=2L*n;
            int length=n+carry;
            carry=Character.isHighSurrogate(chars[length-1])?1:0;
            length-=carry;
            byte[] data=new String(chars,0,length).getBytes(StandardCharsets.UTF_8);
            written+=data.length;
            if(Math.max(read,written)>limit)throw new BugReportFiles.Invalid("tooLarge");
            scan.read(data,data.length);
            if(!scan.binary)out.write(data);
            if(carry!=0)chars[0]=chars[length];
        }
        remaining-=Math.max(read,written);
        return written;
    }
    private int rank(Source s){
        if(!s.evidence.dump){
            for(long count:s.evidence.counts)if(count>0)return 2;
            return 1;
        }
        if(pointers.containsValue(s.name))return 6;
        if(namedMain(s.name))return 5;
        return 4;
    }
    File finish()throws IOException{
        check();
        Source main=null;
        Set<String> targets=new HashSet<>(pointers.values());
        Set<String> matched=new HashSet<>();
        boolean named=false;
        for(Source s:sources){
            if(namedMain(s.name))named=true;
            if(targets.contains(s.name)&&(s.evidence==null||!s.evidence.dump||!matched.add(s.name)))
                throw new BugReportFiles.Invalid("invalidMain");
        }
        if(!matched.equals(targets))throw new BugReportFiles.Invalid("invalidMain");
        int best=0;
        for(Source s:sources)if(s.state==TEXT){
            if(!targets.isEmpty()&&!targets.contains(s.name))continue;
            if(targets.isEmpty()&&named&&!namedMain(s.name))continue;
            int score=rank(s);
            if(nested>0&&score>=4&&s.name.contains("!/"))score+=10;
            if(main==null||score>best||score==best&&(s.bytes>main.bytes||
                    s.bytes==main.bytes&&s.name.compareTo(main.name)<0)){best=score;main=s;}
        }
        verified=best>=4;
        if(!verified&&(expected||nested>0||named))throw new BugReportFiles.Invalid("invalidMain");
        if(!verified&&!"FILE".equals(kind)&&best<2)throw new BugReportFiles.Invalid("noText");
        if(main==null)throw new BugReportFiles.Invalid("noText");
        main.primary=true;
        // Only a fixed local path goes to the native reader. Never pass an archive-supplied path.
        File target=new File(dir,"report.txt");
        move(main.staged,target);
        String base=parent(main.name);
        for(Source src:sources){
            check();
            if(src.primary||src.staged==null)continue;
            if(src.name.startsWith(base+"FS/")){
                String relative=src.name.substring(base.length());
                if((relative.startsWith("FS/data/anr/")||relative.startsWith("FS/data/tombstones/")
                        ||relative.startsWith("FS/cache/recovery/")||relative.startsWith("FS/mnt/rescue/"))
                        &&relative.length()<512&&relative.matches("[A-Za-z0-9_./@+ -]+")){
                    File dst=new File(dir,relative);
                    if(!dst.getCanonicalPath().startsWith(dir.getCanonicalPath()+File.separator))throw new IOException();
                    if(!dst.getParentFile().isDirectory()&&!dst.getParentFile().mkdirs())throw new IOException();
                    if(!dst.exists()){move(src.staged,dst);continue;}
                }
            }
            if(!src.staged.delete())throw new IOException();
        }
        sources.sort((x,y)->x.primary!=y.primary?(x.primary?-1:1):x.state!=y.state?
                Integer.compare(x.state,y.state):x.name.compareTo(y.name));
        save();
        if(target.length()!=main.bytes)throw new BugReportFiles.Invalid("invalidMain");
        return target;
    }
    private static void move(File from,File to)throws IOException{
        if(to.exists()||!from.renameTo(to))throw new BugReportFiles.Invalid("workdir");
    }
    private void save()throws IOException{
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(new File(dir,INDEX_FILE))))){
            out.writeInt(0x4d525035);out.writeUTF(sample);out.writeUTF(kind);out.writeInt(omitted);out.writeInt(sources.size());
            out.write(sources.get(0).sha);
            for(Source s:sources){
                check();
                out.writeUTF(s.name);out.writeLong(s.bytes);out.writeInt(s.state);out.writeBoolean(s.primary);
                if(s.state!=TEXT)continue;
                ReportEvidence e=s.evidence;
                out.writeLong(e.lines);out.writeLong(e.skipped);out.writeBoolean(e.dump);
                out.writeLong(e.padding);out.writeLong(e.damaged);
                for(int i=0;i<ReportEvidence.KINDS;i++){
                    out.writeLong(e.counts[i]);out.writeLong(e.firstLine[i]);
                    out.writeLong(e.firstOffset[i]);out.writeLong(e.lastOffset[i]);
                    out.writeUTF(e.stamps[i]==null?"":e.stamps[i]);
                    out.writeUTF(e.owners[i]==null?"":e.owners[i]);
                    out.writeLong(e.lastLine[i]);out.writeUTF(e.lastStamp[i]==null?"":e.lastStamp[i]);
                }
                out.writeInt(e.affected.size());
                for(Map.Entry<String,Integer> app:e.affected.entrySet()){out.writeUTF(app.getKey());out.writeInt(app.getValue());}
                out.writeInt(e.facts.size());
                for(Map.Entry<String,String> fact:e.facts.entrySet()){out.writeUTF(fact.getKey());out.writeUTF(fact.getValue());}
            }
        }
    }
    private static java.security.MessageDigest sha256()throws IOException{
        try{return java.security.MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
    }
    static ReportBundle load(File dir)throws IOException{return load(dir,null);}
    static ReportBundle load(File dir,java.util.function.IntConsumer progress)throws IOException{
        File f=new File(dir,INDEX_FILE);
        if(f.length()>32L*1024*1024)throw new IOException();
        ReportBundle bundle=new ReportBundle(dir,0);
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(f)))){
            int version=in.readInt();
            if(version<0x4d525033||version>0x4d525035)throw new IOException();
            bundle.sample=in.readUTF();
            bundle.kind=in.readUTF();bundle.omitted=in.readInt();
            int n=in.readInt();
            if(n<=0||n>MAX_SOURCES*2)throw new IOException();
            byte[] hash=null;
            if(version==0x4d525035){hash=new byte[32];in.readFully(hash);}
            for(int j=0;j<n;j++){
                check();
                String name=in.readUTF();long size=in.readLong();
                Source s=new Source(name,in.readInt());s.primary=in.readBoolean();s.bytes=size;
                if(s.state<0||s.state>INDEX||s.primary!=(j==0)||j==0&&s.state!=TEXT)throw new IOException();
                bundle.sources.add(s);
                if(s.state!=TEXT)continue;
                ReportEvidence e=new ReportEvidence();s.evidence=e;
                e.lines=in.readLong();e.skipped=in.readLong();e.dump=in.readBoolean();
                if(version>=0x4d525034){
                    if(s.primary)s.sha=hash;
                    e.padding=in.readLong();e.damaged=in.readLong();
                    if(s.primary)bundle.verified=e.dump;
                }
                for(int i=0;i<ReportEvidence.KINDS;i++){
                    e.counts[i]=in.readLong();e.firstLine[i]=in.readLong();
                    e.firstOffset[i]=in.readLong();e.lastOffset[i]=in.readLong();
                    e.stamps[i]=in.readUTF();e.owners[i]=in.readUTF();
                    e.lastLine[i]=in.readLong();e.lastStamp[i]=in.readUTF();
                }
                int apps=in.readInt();if(apps<0||apps>32)throw new IOException();
                for(int i=0;i<apps;i++)e.affected.put(in.readUTF(),in.readInt());
                int facts=in.readInt();if(facts<0||facts>64)throw new IOException();
                for(int i=0;i<facts;i++)e.facts.put(in.readUTF(),in.readUTF());
            }
            if(in.read()!=-1)throw new IOException();
        }
        Source main=bundle.sources.get(0);
        File report=new File(dir,"report.txt");
        if(!report.isFile()||main.bytes<=0||main.bytes!=report.length())throw new IOException();
        if(main.sha!=null){
            java.security.MessageDigest digest=sha256();
            try(InputStream input=new FileInputStream(report)){
                byte[] block=new byte[131072];long bytes=0;int last=-1,n;
                while((n=input.read(block))!=-1){
                    check();
                    if(n==0||(bytes+=n)>main.bytes)throw new IOException();
                    digest.update(block,0,n);
                    int pct=(int)(bytes*100d/main.bytes);
                    if(progress!=null&&pct>last){last=pct;progress.accept(pct);}
                }
                if(bytes!=main.bytes||!java.security.MessageDigest.isEqual(digest.digest(),main.sha))throw new IOException();
            }
        }
        if(!bundle.current())throw new IOException();
        return bundle;
    }

    String sampleId(){return sample;}
    boolean current(){
        try(DataInputStream in=new DataInputStream(new FileInputStream(new File(dir,INDEX_FILE)))){
            int version=in.readInt();
            return version>=0x4d525033&&version<=0x4d525035&&sample.equals(in.readUTF());
        }catch(IOException missing){return false;}
    }
    // Two lines on either side, bounded even if adjacent records are extremely long.
    String context(long offset,long number)throws IOException{
        try(RandomAccessFile file=new RandomAccessFile(new File(dir,"report.txt"),"r")){
            if(!current()||offset<0||offset>=file.length())throw new IOException();
            long start=Math.max(0,offset-8192);
            byte[] bytes=new byte[(int)Math.min(file.length()-start,32768)];
            file.seek(start);file.readFully(bytes);
            int mark=(int)(offset-start),from=mark;
            for(int i=0;i<2&&from>0;i++){
                int p=from-1;
                while(p>0&&bytes[p-1]!='\n')p--;
                if(p==0&&start>0)break;
                from=p;number--;
            }
            StringBuilder result=new StringBuilder();
            int after=0;
            while(from<bytes.length&&after<3){
                int end=from;
                while(end<bytes.length&&bytes[end]!='\n')end++;
                if(from>=mark)after++;
                String value=new String(bytes,from,Math.min(4096,end-from),StandardCharsets.UTF_8)
                        .replaceAll("[\\p{Cc}\\p{Cf}]"," ");
                result.append(from==mark?"▶ ":"  ").append(number++).append("  ").append(value);
                if(end-from>4096||end==bytes.length&&start+end<file.length())result.append('…');
                result.append('\n');from=end+1;
            }
            return result.toString();
        }
    }
}
