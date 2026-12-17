package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReportShortcutTest {
    @Test public void respectsOtherCommandsAndPreservesLiteralPunctuation(){
        assertNull(ReportShortcut.parse("logcat"));
        assertNull(ReportShortcut.parse("case:demo.app"));
        assertNull(ReportShortcut.parse("pkg:demo.app"));
        ReportShortcut r=ReportShortcut.parse(" LOG：  FATAL： foo:bar  ");
        assertTrue(r.valid());
        assertEquals(ReportShortcut.Kind.TEXT,r.kind);
        assertEquals("FATAL： foo:bar",r.value);
        assertFalse(ReportShortcut.parse("log:x").valid());
        assertFalse(ReportShortcut.parse("log:ab\ncd").valid());
        assertFalse(ReportShortcut.parse("log:"+String.join("",java.util.Collections.nCopies(129,"a"))).valid());
    }
    @Test public void oneBasedLinesAllowFullWidthDigitsWithoutOverflow(){
        assertEquals(123,ReportShortcut.parse("LINE：００１２３").line);
        assertEquals(1,ReportShortcut.parse("line:1").line);
        for(String bad:new String[]{"","-1","+1","0","123a","1.0","99 1","999999999999999999999"})
            assertFalse(ReportShortcut.parse("line:"+bad).valid());
    }
}
