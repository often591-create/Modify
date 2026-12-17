package com.often591.modify;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class MemoryReviewTest {
    private AppMemoryPolicy.Sample sample(int pid,long amount){
        if(pid==0)return new AppMemoryPolicy.Sample(Collections.emptyList(),0,true);
        return new AppMemoryPolicy.Sample(Collections.singletonList(
            new AppMemoryPolicy.Process(pid,"org.private.app",amount)),amount,false);
    }
    @Test public void missingRestartAndLongGapsDoNotCountAsGrowth(){
        MemoryReview review=new MemoryReview();
        review.add(0,sample(1,10));review.add(5000,sample(1,13));
        review.add(10000,sample(2,200));review.add(15000,sample(0,0));
        review.add(20000,sample(2,300));review.add(40000,sample(2,400));
        MemoryReview.Series s=new MemoryReview.Series(review.snapshot(),null);
        assertEquals(5,s.count);assertEquals(4,s.segments);
        assertEquals(3,s.gain);assertEquals(1,s.rise);assertEquals(400,s.p95);
        assertFalse(s.csv().contains("org.private"));assertTrue(s.csv().contains("15000,,,\r\n"));
        assertTrue(s.csv().contains("10000,200,,2\r\n"));
        MemoryReview.Series child=new MemoryReview.Series(review.snapshot(),"org.private.app · PID 2");
        assertEquals(3,child.count);assertEquals(-1,child.rise);
    }
    @Test public void snapshotsSurviveWindowEvictionAndClear(){
        MemoryReview r=new MemoryReview();
        for(int i=0;i<70;i++)r.add(i*5000L,sample(1,i));
        List<MemoryReview.Sample> saved=r.snapshot();r.clear();
        assertTrue(r.empty());assertEquals(60,saved.size());
        MemoryReview.Series s=new MemoryReview.Series(saved,null);
        assertEquals(0,s.time[0]);assertEquals(10,s.value[0]);assertEquals(66,s.p95);
    }
}
