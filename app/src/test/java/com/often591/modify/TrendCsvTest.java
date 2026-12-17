package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;

public class TrendCsvTest {
    @Test public void sourceColumnIsOptionalAndRamStaysIndependent(){
        String csv=ReadingWindow.csv(new float[][]{{Float.NaN,82},{0,36}},
            new long[][]{{1,2},{0,3}},new int[]{1,2});
        assertEquals("unix_ms,metric,percent,cpu_source\r\n1,CPU,,proc\r\n2,CPU,82.0,cpuinfo\r\n3,RAM,36.0,\r\n",csv);
    }
    @Test public void independentSamplesPreserveMissingValuesAndZero(){
        assertEquals("unix_ms,metric,percent\r\n11,CPU,0.0\r\n12,CPU,\r\n13,RAM,64.5\r\n",
            ReadingWindow.csv(new float[][]{{0,Float.NaN},{81,64.5f}},new long[][]{{11,12},{0,13}}));
    }
    @Test public void noMeasurementsNoFile(){
        assertEquals("",ReadingWindow.csv(new float[2][60],new long[2][60]));
    }
}
