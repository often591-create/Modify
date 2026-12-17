package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
public class SumFileTest {
    @Test public void roundTripRejectsAmbiguity()throws Exception{
        FileIntegrity.Result digest=FileIntegrity.read(new ByteArrayInputStream(new byte[]{1}),()->false,n->{});
        List<FileIntegrity.Result> values=Arrays.asList(digest,digest);
        List<String> names=Arrays.asList("報告.zip","test.log");
        String encoded=BenchManifest.encode(names,values);
        assertNotNull(encoded);
        String read=BenchManifest.read(new ByteArrayInputStream(encoded.getBytes(StandardCharsets.UTF_8)));
        assertTrue(BenchManifest.parse(read).review(names,values).exact());
        assertNull(BenchManifest.encode(Arrays.asList("a","a"),values));
        assertNull(BenchManifest.encode(Arrays.asList("a",null),values));
        assertNull(BenchManifest.encode(Arrays.asList("a","../a"),values));
    }
    @Test public void oversizedInputCannotTruncate()throws Exception{
        assertNull(BenchManifest.read(new ByteArrayInputStream(new byte[BenchManifest.MAX_TEXT+1])));
    }
    @Test(expected=IOException.class) public void malformedUtf8()throws Exception{
        BenchManifest.read(new ByteArrayInputStream(new byte[]{(byte)0xff}));
    }
}
