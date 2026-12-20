package com.often591.modify;

import com.often591.modify.wifi.core.Fmt;
import org.junit.Test;
import static org.junit.Assert.*;

public class NetworkUnitsTest {
    @Test public void bytesAndBitsHaveDifferentInputs(){
        assertEquals("8.0 Mbit/s", Fmt.networkRate(1_000_000));
        assertEquals("8.0 Mbit/s", Fmt.mbps(8_000_000));
        assertEquals("1.0 MB/s", Fmt.rate(1_000_000));
        assertEquals("0.008 Mbit/s", Fmt.networkRate(1000));
        assertEquals("<0.001 Mbit/s", Fmt.networkRate(1));
        assertEquals("—", Fmt.networkRate(Double.NaN));
        assertEquals("—", Fmt.mbps(-1));
    }
}
