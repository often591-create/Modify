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

    @Test public void labKeepsTwoDecimalPlaces(){
        for(double v:new double[]{0,-0.0,12.25,-7.65,0.005,100,-31,1e11,Double.MIN_VALUE})
            assertEquals(String.format(Locale.ROOT,"%.2f",v),LabRun.fmt(v));
        assertEquals("—",LabRun.fmt(Double.NaN));
    }

    @Test public void integrityHandlesShortBlocksAndBufferGrowth() throws Exception {
        for(int length:new int[]{0,1,4095,4096,4097,8191,8192,8193,16384,150000}){
            byte[] data=new byte[length];
            new java.util.Random(length).nextBytes(data);
            FileIntegrity.Result got=FileIntegrity.read(new java.io.ByteArrayInputStream(data),()->false,n->{});
            assertEquals(length,got.bytes);
            assertEquals(FileIntegrity.hex(java.security.MessageDigest.getInstance("SHA-256").digest(data)),got.sha256);
            assertEquals(FileIntegrity.hex(java.security.MessageDigest.getInstance("SHA-512").digest(data)),got.sha512);
        }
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
