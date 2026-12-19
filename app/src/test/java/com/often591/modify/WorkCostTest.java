package com.often591.modify;

import static org.junit.Assert.*;
import java.io.*;
import java.util.*;
import java.security.MessageDigest;
import org.junit.Test;

public class WorkCostTest {
    @Test public void mixedLengthBatchIncludesPrefixOnceAndNeverLeaksPreviousBytes() throws Exception {
        int[] lengths={300000,0,1,511,512,513,16383,16384,16385,131072,7};
        byte[][] data=new byte[lengths.length][];
        for(int i=0;i<data.length;i++){
            data[i]=new byte[lengths[i]];
            new Random(i).nextBytes(data[i]);
        }
        BatchFlow.Source source=new BatchFlow.Source(){
            public String name(int i){return "mix"+i+".bin";}
            public InputStream open(int i){
                return new ByteArrayInputStream(data[i]){
                    @Override public synchronized int read(byte[] b,int off,int len){
                        return super.read(b,off,Math.min(311,len));
                    }
                    @Override public synchronized void reset(){throw new AssertionError("Cannot rewind");}
                };
            }
        };
        for(int flags:new int[]{0,1,2,15}){
            List<BatchFlow.Row> rows=BatchFlow.run(source,data.length,flags,Collections.emptyMap(),()->false,n->{});
            for(int i=0;i<data.length;i++){
                BatchFlow.Row row=rows.get(i);
                assertEquals(data[i].length,row.bytes);
                assertEquals(FileIntegrity.hex(MessageDigest.getInstance("SHA-256").digest(data[i])),row.sha);
                if((flags&2)!=0)assertEquals(FileIntegrity.hex(MessageDigest.getInstance("SHA-512").digest(data[i])),row.extra);
                if((flags&1)!=0){
                    byte[] prefix=Arrays.copyOf(data[i],Math.min(16384,data[i].length));
                    assertEquals(FileDetector.detect(prefix,prefix.length,"",row.name).kind.name(),row.kind);
                }
            }
        }
    }

    @Test public void prefixProgressCancellationDoesNotReadAgain() throws Exception {
        boolean[] stop={false};
        try {
            FileIntegrity.readPrefixed(new InputStream(){
                public int read(){throw new AssertionError("cancelled");}
            },()->stop[0],n->{assertEquals(3,n);stop[0]=true;},true,new byte[3],3,new byte[512]);
            fail();
        } catch(InterruptedIOException expected){assertTrue(stop[0]);}
    }

    @Test public void stopwatchKeepsTenthsAndLargeHourValues(){
        for(long time:new long[]{0,99,100,999,1000,59999,60000,3599999,3600000,360000000,Long.MAX_VALUE}){
            long s=time/1000;
            assertEquals(String.format(Locale.ROOT,"%02d:%02d:%02d.%d",s/3600,s/60%60,s%60,time/100%10),
                    SessionClock.label(time));
        }
    }
}
