package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;

public final class ConvertReportTest {
    @Test public void reportTracksExactBytesAndPercentageDelta() {
        ConvertPolicy.Report shrunk = new ConvertPolicy.Report(3_200_000L, 480_000L, 1);
        assertEquals(3_200_000L, shrunk.inputBytes);
        assertEquals(480_000L, shrunk.outputBytes);
        assertEquals(1, shrunk.items);
        int delta = ConvertPolicy.sizeDeltaPercent(shrunk.inputBytes, shrunk.outputBytes);
        assertEquals(-85, delta);
        assertEquals("-85%", ConvertPolicy.signedPercent(delta));
        assertEquals("480,000 B", ConvertPolicy.exactBytes(shrunk.outputBytes));

        ConvertPolicy.Report expanded = new ConvertPolicy.Report(1_000L, 2_500L, 4);
        int plus = ConvertPolicy.sizeDeltaPercent(expanded.inputBytes, expanded.outputBytes);
        assertEquals(150, plus);
        assertEquals("+150%", ConvertPolicy.signedPercent(plus));
        assertEquals(4, expanded.items);

        assertEquals(0, ConvertPolicy.sizeDeltaPercent(512L, 512L));
        assertEquals("0%", ConvertPolicy.signedPercent(0));
        assertEquals(Integer.MIN_VALUE, ConvertPolicy.sizeDeltaPercent(0L, 512L));
        assertEquals("", ConvertPolicy.signedPercent(Integer.MIN_VALUE));
    }

    @Test public void emptyFilesAreNotOfferedDoomedArchiveModes() {
        FileDetector.Result empty = FileDetector.detect(new byte[0], 0, null, "empty.bin");
        assertTrue(FileDetector.options(new FileDetector.Result[]{empty}, null).isEmpty());
        FileDetector.Result png = FileDetector.detect(new byte[]{(byte) 0x89, 'P', 'N', 'G'}, 4, "image/png", "a.png");
        assertTrue(FileDetector.options(new FileDetector.Result[]{png, empty}, null).isEmpty());
    }
}
