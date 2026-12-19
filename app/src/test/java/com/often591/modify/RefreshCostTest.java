package com.often591.modify;

import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

public class RefreshCostTest {
    @Test public void metricDisplayKeepsRoundingAndSignedZero(){
        double[] values={0,-0.0,12.25,-7.65,0.04,0.05,99.95,100,1e11,Double.MIN_VALUE};
        for(double v:values)assertEquals(String.format(Locale.ROOT,"%.1f",v),PulseBoard.number(v));
        for(int i=-800;i<=1400;i++){
            double v=i/10d;
            assertEquals(String.format(Locale.ROOT,"%.1f",v),PulseBoard.number(v));
        }
        assertEquals("—",PulseBoard.number(Double.NaN));
        assertEquals("—",PulseBoard.number(Double.POSITIVE_INFINITY));
    }

    @Test public void permissionIdsStillMatchSavedBaselines(){
        for(int i=0;i<AccessPolicy.NAMES.length;i++)
            assertEquals(i,AccessPolicy.index(AccessPolicy.permission(i)));
        assertEquals(-1,AccessPolicy.index(null));
        assertEquals(-1,AccessPolicy.index("CAMERA"));
        assertEquals(-1,AccessPolicy.index("android.permission.camera"));
        assertEquals(-1,AccessPolicy.index("android.permission.CAMERA.extra"));
    }
}
