package com.often591.modify;
import java.time.ZoneId;
import org.junit.Test;
import static org.junit.Assert.*;

public class LocalCodecTest {
    private String convert(int i,String s)throws Exception{return LocalCodec.run(i,s,64,ZoneId.of("UTC"));}
    @Test public void byteTransformsRoundTrip()throws Exception{
        String source="測試 📱 z +/%\r\n";
        for(int i=2;i<=8;i+=2)assertEquals(source,convert(i+1,convert(i,source)));
        assertEquals("a+b",convert(9,"a+b"));
        assertThrows(Exception.class,()->convert(7,"FF"));
        assertThrows(Exception.class,()->convert(9,"%0"));
        assertThrows(Exception.class,()->convert(3,"/w=="));
    }
    @Test public void signedUnsignedAndEndian()throws Exception{
        assertTrue(convert(0,"-1").contains("18446744073709551615"));
        assertTrue(convert(0,"0x123456").contains("LE  5634120000000000"));
        assertTrue(LocalCodec.integer("0b10000000",8).contains("int8  -128"));
        assertThrows(IllegalArgumentException.class,()->LocalCodec.integer("-129",8));
        assertThrows(IllegalArgumentException.class,()->LocalCodec.integer("256",8));
    }
    @Test public void explicitTimes()throws Exception{
        assertEquals(convert(1,"0s"),convert(1,"1970-01-01T08:00:00+08:00"));
        assertTrue(convert(1,"-1ms").contains("-0.001"));
        assertThrows(Exception.class,()->convert(1,"2026-01-01T12:00:00"));
    }
    @Test public void preservesJsonLexemesAndDuplicateKeys()throws Exception{
        String json="{\"n\":123456789012345678909,\"n\":-1.2300e-2,\"x\":[true,null,\"a b\\\"c\"]}";
        assertEquals(json,convert(12,convert(11,json)));
        assertEquals("[{},[]]",convert(12,"[ { } , [ ] ]"));
    }
    @Test public void rejectsInvalidAndDeepJson(){
        for(String value:new String[]{"[1,]","{}a","01","{\"a\":NaN}","\"\\x\"","\"a\nb\"","{e:true}",
            String.join("",java.util.Collections.nCopies(70,"["))+"0"+String.join("",java.util.Collections.nCopies(70,"]"))})
            assertThrows(JsonLayout.Invalid.class,()->convert(11,value));
    }
}
