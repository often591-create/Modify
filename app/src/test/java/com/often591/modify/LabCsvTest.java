package com.often591.modify;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;
public class LabCsvTest {
    private String input(){
        LabRun data=new LabRun(1234,2000);
        data.append(new LabRun.Row(1,0,0,Double.NaN,55.5,32,4100,-456,-1869.6,Double.NaN,Double.NaN,2));
        data.phase=1;data.append(new LabRun.Row(2100,1,2,12,40,30,4030,0,0,1e-5,5,1));
        return data.csv();
    }
    private LabRun parse(String text)throws IOException{return LabCsv.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));}
    @Test public void replay()throws Exception{assertEquals(input(),parse(input()).csv());}
    @Test public void rejectTruncationAndInvalidNumbers(){
        String csv=input();
        for(String invalid:new String[]{csv.substring(0,csv.lastIndexOf("\r\n",csv.length()-3)+2),
                csv.replace("12.0","NaN"),csv.replace("cpuinfo",""),csv.replace("55.5","101.0"),
                csv.replace("2100","1"),csv.replace(",A,",",B,"),csv.replace("55.5","=3+2")})
            assertThrows(IOException.class,()->parse(invalid));
    }
}
