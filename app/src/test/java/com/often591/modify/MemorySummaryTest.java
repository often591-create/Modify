package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;

public final class MemorySummaryTest {
    private static final String PKG="com.often591.modify";
    private static final String H="** MEMINFO in pid 6541 ["+PKG+"] **\n";
    private static final String ROW="TOTAL 50551 36844 6260 0 189240 59308 29246 26388\n";
    private static final String SUMMARY="TOTAL PSS:    50551            TOTAL RSS:   189240      TOTAL SWAP (KB):        0\n";
    @Test public void android15KilobyteSwap(){
        AppMemoryPolicy.Sample sample=AppMemoryPolicy.parse(H+ROW+SUMMARY,PKG);
        assertEquals(50551L,sample.totalKib);
        assertEquals(6541,sample.processes.get(0).pid);
    }
    @Test public void swapIsNotPartOfPss(){
        assertEquals(27209L,AppMemoryPolicy.parse(H+"TOTAL PSS: 27209 TOTAL RSS: 159304 TOTAL SWAP (KB): 750",PKG).totalKib);
        assertEquals(27718L,AppMemoryPolicy.parse(H+"TOTAL PSS: 27718 TOTAL SWAP PSS: 53",PKG).totalKib);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectIncompleteSwap(){
        AppMemoryPolicy.parse(H+ROW+"TOTAL PSS: 50551 TOTAL SWAP (KB):",PKG);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectConflictingSummary(){
        AppMemoryPolicy.parse(H+ROW+SUMMARY.replace("50551","50550"),PKG);
    }
}
