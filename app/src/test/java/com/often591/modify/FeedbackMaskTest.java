package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class FeedbackMaskTest {
    @Test public void masksCommonIdentifiersWithoutChangingDraft(){
        String input="a.b+01@example.org 192.168.0.1 AB:01:23:45:67:89 0912345678\ncontent://files/a/b\nAuthorization: Bearer example";
        assertEquals("*** *** *** ***\n***\n***",FeedbackPolicy.masked(input));
        assertTrue(input.contains("example.org"));
    }
    @Test public void keepsUsefulVersionNumbersAndMultilingualNotes(){
        assertEquals("Modify 1.9.0\n錯誤 502",FeedbackPolicy.masked("Modify 1.9.0\r\n錯誤 502"));
        assertEquals("***\nAPI 36",FeedbackPolicy.masked("token=test\nAPI 36"));
    }
}
