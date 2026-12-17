package com.often591.modify;

import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ConversionPrefixTest {
    @Test public void shortReadsRespectLimit() throws IOException {
        InputStream input=new ByteArrayInputStream(new byte[]{1,2,3,4}){
            @Override public int read(byte[] b,int off,int len){return super.read(b,off,1);}
        };
        byte[] prefix=new byte[3];
        assertEquals(3,FileDetector.readPrefix(input,prefix));
        assertArrayEquals(new byte[]{1,2,3},prefix);
        assertEquals(4,input.read());
    }
    @Test(expected=InterruptedIOException.class) public void zeroReadIsNotSuccessfulEof() throws IOException {
        InputStream input=new ByteArrayInputStream(new byte[]{1,2}){
            @Override public int read(byte[] b,int off,int len){return off==0?super.read(b,off,1):0;}
        };
        FileDetector.readPrefix(input,new byte[8]);
    }
    @Test public void emptyFileIsNotAReadFailure() throws IOException {
        assertEquals(0,FileDetector.readPrefix(new ByteArrayInputStream(new byte[0]),new byte[8]));
    }
}
