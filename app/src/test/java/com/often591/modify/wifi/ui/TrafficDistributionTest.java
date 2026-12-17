package com.often591.modify.wifi.ui;
import org.junit.Test;
import static org.junit.Assert.*;
public class TrafficDistributionTest {
    @Test public void separatesTimeAndSampleStatistics(){
        TrafficDistribution d=new TrafficDistribution();
        d.add(new TrafficDistribution.Sample(1000,1000,1000,10));
        d.add(new TrafficDistribution.Sample(4000,3000,0,30));
        TrafficDistribution.Stats down=new TrafficDistribution.Stats(d.recent(5),true,1000);
        assertEquals(250,down.mean,0);assertEquals(500,down.median,0);
        assertEquals(1000,down.p95,0);assertEquals(3000,down.idle);assertEquals(1000,down.over);
        assertEquals(10,new TrafficDistribution.Stats(d.recent(1),false,2).mean,0);
    }
    @Test public void recentBounded(){
        TrafficDistribution d=new TrafficDistribution();
        for(int i=0;i<130;i++)d.add(new TrafficDistribution.Sample(i,1000,0,0));
        assertEquals(120,d.recent(1000).size());assertEquals(115,d.recent(15).get(0).at);
    }
}
