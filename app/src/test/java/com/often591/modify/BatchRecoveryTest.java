package com.often591.modify;

import java.io.*;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.often591.modify.BatchRecovery.Issue.*;

public class BatchRecoveryTest {
    @Test public void onlyUnfinishedSelectionsKeepOriginalOrder(){
        BatchRecovery<String> plan=new BatchRecovery<>();
        plan.add("file1",NONE,true,500,1);
        plan.add("file2",READ,false,-1,1);
        plan.add("file3",PENDING,true,321,1);
        plan.add("file4",NONE,true,0,1);
        assertEquals(Arrays.asList("file2","file3"),plan.retry);
        assertEquals(2,plan.retained);assertEquals(1,plan.unknown);
        assertEquals(321,plan.knownBytes);assertTrue(plan.hash);assertFalse(plan.mixed);
    }
    @Test public void metadataRetryDoesNotHashAndCannotOverflow(){
        BatchRecovery<String> p=new BatchRecovery<>();
        p.add("a",DENIED,false,Long.MAX_VALUE,1);p.add("b",MISSING,false,1,2);
        p.add("c",PENDING,false,10,3);
        assertFalse(p.hash);assertFalse(p.mixed);assertEquals(-1,p.knownBytes);
    }
    @Test public void identifiesDifferentHashBatchesWithoutCountingMetadata(){
        BatchRecovery<String> p=new BatchRecovery<>();
        p.add("a",NONE,true,12,1);p.add("b",NONE,false,12,2);
        assertFalse(p.mixed);
        p.add("c",NONE,true,12,3);assertTrue(p.mixed);
        assertTrue(p.retry.isEmpty());
    }
    @Test public void readFailuresNeverSupplyPartialResults()throws Exception{
        assertEquals(DENIED,BatchRecovery.failure(new SecurityException()));
        assertEquals(MISSING,BatchRecovery.failure(new FileNotFoundException()));
        assertEquals(READ,BatchRecovery.failure(new IOException()));
        BatchRecovery.verifyLength(-1,64);BatchRecovery.verifyLength(0,0);
        assertEquals(SIZE,BatchRecovery.failure(assertThrows(BatchRecovery.SizeChange.class,
                ()->BatchRecovery.verifyLength(100,99))));
        assertThrows(BatchRecovery.SizeChange.class,()->BatchRecovery.verifyLength(100,101));
        BenchManifest manifest=BenchManifest.parse(String.join("",java.util.Collections.nCopies(64,"a"))+"  data");
        assertFalse(manifest.review(Arrays.asList("data"),Arrays.asList((FileIntegrity.Result)null)).exact());
    }
}
