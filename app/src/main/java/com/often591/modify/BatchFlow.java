package com.often591.modify;

import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Deterministic, read-only inspection. Each row can fail without losing other results. */
final class BatchFlow {
    static final int TYPE=1, SHA512=2, DUPLICATES=4, CHANGES=8;
    static final int MAX=48;
    interface Source {
        String name(int i) throws IOException;
        InputStream open(int i) throws IOException;
    }
    static final class Row {
        String name="",kind="",sha="",extra="",status="";
        long bytes;
        int duplicate,retries;
        boolean ok(){return !sha.isEmpty();}
    }
    static List<Row> run(Source source,int count,int flags,Map<Integer,String> baseline,
                         BooleanSupplier cancelled,IntConsumer complete)throws InterruptedIOException{
        return run(source,count,flags,baseline,cancelled,complete,null);
    }
    interface Recovery {
        void waitBeforeRetry() throws InterruptedIOException;
        default int limit(){return 1;}
    }
    static List<Row> run(Source source,int count,int flags,Map<Integer,String> baseline,
                         BooleanSupplier cancelled,IntConsumer complete,Recovery recovery)throws InterruptedIOException{
        if(count<1||count>MAX||flags<0||flags>15)throw new IllegalArgumentException();
        List<Row> result=new ArrayList<>();
        Map<String,Integer> known=new HashMap<>();
        byte[] prefix=(flags&TYPE)==0?null:new byte[16384];
        byte[] scratch=new byte[128*1024];
        for(int i=0;i<count;i++){
            if(cancelled.getAsBoolean())throw new InterruptedIOException();
            Row row;
            for(int attempt=0;;attempt++){
            row=new Row();row.retries=attempt;
            row.name="#"+(i+1);
            try{
                String name=BenchPolicy.clean(source.name(i));
                if(!name.isEmpty())row.name=name;
                InputStream raw=source.open(i);
                if(raw==null)throw new FileNotFoundException();
                FileIntegrity.Result hash;
                try(InputStream input=raw){
                    int n=0;
                    if(prefix!=null){
                        n=FileDetector.readPrefix(input,prefix);
                        row.kind=FileDetector.detect(prefix,n,"",row.name).kind.name();
                    }
                    hash=FileIntegrity.readPrefixed(input,cancelled,bytes->{},
                            (flags&(SHA512|DUPLICATES))!=0,prefix,n,scratch);
                }
                row.bytes=hash.bytes;
                row.sha=hash.sha256;
                if((flags&SHA512)!=0)row.extra=hash.sha512;
                if((flags&DUPLICATES)!=0){
                    Integer match=known.putIfAbsent(hash.sha256+hash.sha512,i+1);
                    if(match!=null)row.duplicate=match;
                }
                String previous=baseline.get(i);
                row.status=(flags&CHANGES)==0?"OK":previous==null?"NEW":previous.equals(row.sha)?"SAME":"CHANGED";
            }catch(SecurityException denied){row.status="ACCESS";}
            catch(IOException failure){
                if(cancelled.getAsBoolean())throw new InterruptedIOException();
                if(recovery!=null&&attempt<Math.min(3,recovery.limit())&&!(failure instanceof FileNotFoundException)){
                    recovery.waitBeforeRetry();
                    if(cancelled.getAsBoolean())throw new InterruptedIOException();
                    continue;
                }
                row.status="READ";
            }catch(RuntimeException failure){row.status="READ";}
            break;
            }
            if(cancelled.getAsBoolean())throw new InterruptedIOException();
            result.add(row);complete.accept(i+1);
        }
        return result;
    }
    private static String quote(String value){
        if(!value.isEmpty()&&"=+@-".indexOf(value.charAt(0))>=0)value="'"+value;
        return "\""+value.replace("\"","\"\"")+"\"";
    }
    static String csv(List<Row> rows){
        StringBuilder out=new StringBuilder("index,name,type,bytes,sha256,sha512,duplicate_of,status\r\n");
        int i=0;
        for(Row row:rows)out.append(++i).append(',').append(quote(row.name)).append(',').append(row.kind)
            .append(',').append(row.ok()?row.bytes:"").append(',').append(row.sha).append(',').append(row.extra)
            .append(',').append(row.duplicate>0?row.duplicate:"").append(',').append(row.status).append("\r\n");
        return out.toString();
    }
    static String html(String value){
        return value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;");
    }
    static String report(String title,long time,List<Row> rows){
        int ok=0,duplicate=0,changed=0;
        long max=1,total=0;
        for(Row r:rows)if(r.ok()){
            ok++;max=Math.max(max,r.bytes);total+=r.bytes;
            if(r.duplicate>0)duplicate++;
            if("CHANGED".equals(r.status))changed++;
        }
        StringBuilder b=new StringBuilder("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width, initial-scale=1'><title>Modify</title><style>body{font:16px/1.5 system-ui;margin:5% auto;max-width:850px;padding:0 18px;color:#182b48;overflow-wrap:anywhere}header{padding:24px;background:#152848;color:white;border-radius:18px}article{border-bottom:1px solid #cdd6e3;padding:16px 0}i{display:block;background:#128578;height:7px;border-radius:4px}code{font-size:13px}</style><header>MODIFY &nbsp; / &nbsp; ")
            .append(new Date(time)).append("<h1>").append(html(title)).append("</h1>OK ").append(ok).append(" / ").append(rows.size())
            .append(" &nbsp; · &nbsp; ").append(total).append(" B &nbsp; · &nbsp; Δ ").append(changed).append(" &nbsp; · &nbsp; ≡ ").append(duplicate).append("</header>");
        int n=0;
        for(Row r:rows){
            b.append("<article><strong>#").append(++n).append(" &nbsp; ").append(html(r.name)).append("</strong> · ").append(html(r.status));
            if(r.duplicate>0)b.append(" ≡ #").append(r.duplicate);
            if(r.ok())b.append("<p>").append(html(r.kind)).append(" · ").append(r.bytes).append(" B</p><i style='width:")
                .append(100d*r.bytes/max).append("%'></i><p><code>SHA-256 &nbsp; ").append(html(r.sha)).append("</code></p>");
            if(!r.extra.isEmpty())b.append("<code>SHA-512 &nbsp; ").append(html(r.extra)).append("</code>");
            b.append("</article>");
        }
        return b.toString();
    }
}