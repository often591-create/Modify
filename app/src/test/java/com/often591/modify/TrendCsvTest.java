package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;

public class TrendCsvTest {
    @Test public void independentSamplesPreserveMissingValuesAndZero(){
        assertEquals("unix_ms,metric,percent\r\n11,CPU,0.0\r\n12,CPU,\r\n13,RAM,64.5\r\n",
            ReadingWindow.csv(new float[][]{{0,Float.NaN},{81,64.5f}},new long[][]{{11,12},{0,13}}));
    }
    @Test public void noMeasurementsNoFile(){
        assertEquals("",ReadingWindow.csv(new float[2][60],new long[2][60]));
    }
}
