package com.often591.modify;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.*;

public class StudioTest {
    static BatchFlow.Source fixture(String... docs){
        return new BatchFlow.Source(){
            public String name(int i){return i==0?"=1+3,report.txt":"Doc"+i;}
            public InputStream open(int i)throws IOException{
                if(docs[i]==null)throw new FileNotFoundException();
                if(docs[i].equals("deny"))throw new SecurityException();
                return new ByteArrayInputStream(docs[i].getBytes("UTF-8"));
            }
        };
    }
    @Test public void workflowAllOptionsKeepRowsAndPreviousHashes()throws Exception{
        Map<Integer,String> before=new HashMap<>();
        List<BatchFlow.Row> rows=BatchFlow.run(fixture("hello",null,"hello","deny","other"),5,15,before,()->false,n->{});
        assertEquals(5,rows.size());assertEquals(1,rows.get(2).duplicate);
        assertEquals("READ",rows.get(1).status);assertEquals("ACCESS",rows.get(3).status);
        assertEquals("NEW",rows.get(4).status);assertEquals(128,rows.get(0).extra.length());
        assertEquals(5,rows.get(0).bytes);assertFalse(rows.get(0).kind.isEmpty());
        before.put(0,rows.get(0).sha);before.put(1,rows.get(0).sha);
        rows=BatchFlow.run(fixture("hello","changed"),2,8,before,()->false,n->{});
        assertEquals("SAME",rows.get(0).status);assertEquals("CHANGED",rows.get(1).status);
        assertEquals("",rows.get(0).kind);assertEquals("",rows.get(0).extra);
    }
    @Test public void readPrefixDoesNotChangeTheHash()throws Exception{
        for(int bytes:new int[]{0,1,16383,16384,16385,65536,131073}){
            char[] chars=new char[bytes];Arrays.fill(chars,'x');
            String input=new String(chars);String expected=null;
            for(int mask=0;mask<=15;mask++){
                List<BatchFlow.Row> rows=BatchFlow.run(fixture(input,input),2,mask,new HashMap<>(),()->false,n->{});
                BatchFlow.Row row=rows.get(1);
                assertEquals(bytes,row.bytes);assertTrue(row.ok());
                if(expected==null)expected=row.sha;
                assertEquals(expected,row.sha);assertEquals((mask&4)==0?0:1,row.duplicate);
                assertEquals((mask&2)==0?0:128,row.extra.length());
            }
        }
    }
    @Test public void cancellationDoesNotPublishAPartialReport(){
        AtomicBoolean stopped=new AtomicBoolean();
        assertThrows(InterruptedIOException.class,()->BatchFlow.run(fixture("a","b"),2,0,new HashMap<>(),stopped::get,n->stopped.set(true)));
        for(int count:new int[]{-1,0,49})assertThrows(IllegalArgumentException.class,()->BatchFlow.run(fixture("a"),count,0,new HashMap<>(),()->false,n->{}));
    }
    @Test public void reportEscapesMarkupAndSpreadsheetFormulae()throws Exception{
        List<BatchFlow.Row> rows=BatchFlow.run(fixture("text","deny"),2,15,new HashMap<>(),()->false,n->{});
        String csv=BatchFlow.csv(rows);
        assertTrue(csv.contains("\"'=1+3,report.txt\""));
        assertTrue(csv.contains("ACCESS"));assertEquals(3,csv.split("\r\n").length);
        String html=BatchFlow.report("<img onerror=\"x\">",12,rows);
        assertFalse(html.contains("<img"));assertTrue(html.contains("&lt;img"));assertTrue(html.contains("OK 1 / 2"));
        assertTrue(html.contains(rows.get(0).sha));
    }
    @Test public void metricReportOmitsDisabledAndMissingValues(){
        String html=MetricReport.html(Arrays.asList(10L,20L,30L),
            Arrays.asList(new double[]{20},new double[]{Double.NaN},new double[]{60}),1);
        assertFalse(html.contains("NaN"));assertFalse(html.contains("<th>RAM"));
        assertTrue(html.contains("2/3"));assertTrue(html.contains("40.0"));
        assertFalse(html.contains("stroke-width='2'"));
        assertThrows(IllegalArgumentException.class,()->MetricReport.html(Collections.emptyList(),Collections.emptyList(),1));
    }
    @Test public void windowMetricsRespectActualTimeAndMissingGPU(){
        PulseBoard.Frames f=new PulseBoard.Frames();
        for(int n=1;n<=100;n++)f.add(n*1000000L,16000000,n%2==0?5000000:-1,0);
        assertArrayEquals(new double[]{50,5,95,84},f.consume(2000),1e-8);
        double[] idle=f.consume(1000);assertEquals(0,idle[0],0);assertTrue(Double.isNaN(idle[1]));
        f.add(12000000,16000000,-1,2);double[] missing=f.consume(1000);
        assertTrue(Double.isNaN(missing[0]));assertTrue(Double.isNaN(missing[1]));
        assertEquals(12,missing[2],0);
    }
}
