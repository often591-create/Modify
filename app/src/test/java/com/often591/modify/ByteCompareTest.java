package com.often591.modify;
import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ByteCompareTest {
    private FileIntegrity.Result hash(byte[] data)throws Exception{
        return FileIntegrity.read(new ByteArrayInputStream(data),()->false,n->{});
    }
    private ByteCompare check(byte[] a,byte[] b)throws Exception{
        ByteArrayInputStream slow=new ByteArrayInputStream(b){
            public synchronized int read(byte[] data,int off,int len){return super.read(data,off,Math.min(len,7));}
        };
        return ByteCompare.scan(new ByteArrayInputStream(a),slow,hash(a),hash(b),()->false,n->{});
    }
    @Test public void crossesBlocksAndHandlesDifferentLengths()throws Exception{
        byte[] a=new byte[65537],b=new byte[65540];
        b[65535]=b[65536]=(byte)255;
        ByteCompare data=check(a,b);
        assertEquals(5,data.differences);assertEquals(1,data.segments);assertEquals(2,data.blocks);
        assertEquals(65539,data.last);assertEquals(65535,data.ranges.get(0).start);
        assertTrue(data.ranges.get(0).left.toString().contains("··"));
        assertTrue(data.ranges.get(0).right.toString().startsWith("FF FF"));
    }
    @Test public void distributionIncludesUnpreviewedTailAndLongestRun()throws Exception{
        byte[] a=new byte[513],b=new byte[530];
        for(int i=0;i<300;i+=2)b[i]=1;
        ByteCompare data=check(a,b);
        assertEquals(17,data.longest);assertEquals(513,data.longestStart);assertEquals(17,data.tail);
        long size=0,diffs=0;
        for(int i=0;i<data.bins();i++){
            size+=data.size(i);diffs+=data.changedBytes[i];
            assertTrue(data.changedBytes[i]<=data.size(i));
        }
        assertEquals(530,size);assertEquals(167,diffs);
        assertEquals(data.bins()+1,data.csv().split("\r\n").length);
        assertEquals(0,check(new byte[0],new byte[0]).bins());
    }
    @Test public void boundedPreview()throws Exception{
        byte[] b=new byte[400];for(int i=0;i<400;i+=2)b[i]=1;
        ByteCompare result=check(b,new byte[400]);
        assertEquals(200,result.segments);assertEquals(128,result.ranges.size());
        assertEquals(0,check(b,b).differences);assertEquals(-1,check(new byte[0],new byte[0]).last);
    }
    @Test public void staleAndCancelledReadsNeverReturnResults()throws Exception{
        byte[] input={1},stale={2};
        assertThrows(IOException.class,()->ByteCompare.scan(new ByteArrayInputStream(input),new ByteArrayInputStream(input),
            hash(stale),hash(input),()->false,n->{}));
        assertThrows(InterruptedIOException.class,()->ByteCompare.scan(new ByteArrayInputStream(input),new ByteArrayInputStream(input),
            hash(input),hash(input),()->true,n->{}));
    }
}
