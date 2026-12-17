package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;

public class ToolSearchTest {
    private static boolean find(String label, String query) {
        return ToolSearch.matches(ToolSearch.key(label), ToolSearch.terms(query));
    }
    @Test public void normalizesNumbersAndPunctuation() {
        assertTrue(find("SHA-256 / SHA-512", "ＳＨＡ－５１２"));
        assertTrue(find("Wi-Fi 診斷", "wifi"));
        assertTrue(find("Android/data", "ANDROID / DATA"));
    }
    @Test public void requiresEveryWordInAnyOrder() {
        assertTrue(find("檔案校驗 SHA512", "512　檔案"));
        assertFalse(find("檔案校驗 SHA512", "SHA MP4"));
    }
    @Test public void ignoresPunctuationOnlyInput() {
        assertFalse(find("選擇工具", "???"));
        assertFalse(find("Wi-Fi", "   "));
        assertFalse(find("Wi-Fi", null));
    }
    @Test public void handlesSupplementaryCharacters() {
        assertTrue(find("工具𠮷", "𠮷"));
        assertFalse(find("工具", "𠮷"));
    }
    @Test public void aliasesBeatDescriptionsAndPreferExactToolNames(){
        String[] terms=ToolSearch.terms("log");
        int exact=ToolSearch.priority("log","reports","log","bugreport",terms);
        int prefix=ToolSearch.priority("log","logviewer","","files",terms);
        int description=ToolSearch.priority("log","files","","files",terms);
        assertTrue(exact>prefix);assertTrue(prefix>description);
        assertEquals(0,ToolSearch.priority("","files","","files",new String[0]));
    }
    @Test public void historyDeduplicatesExactIds() {
        assertEquals("APP,APPS,FILES", ToolSearch.promote("APPS,,APP,FILES,FILES", "APP", 8));
        assertEquals("CLOCK", ToolSearch.promote("FILES", "CLOCK", 1));
        assertEquals("", ToolSearch.promote("FILES", "CLOCK", 0));
    }
    @Test public void boundsRecentHistory() {
        String ids = "";
        for (int i=0; i<1000; i++) ids = ToolSearch.promote(ids,"id"+i,8);
        assertEquals("id999,id998,id997,id996,id995,id994,id993,id992", ids);
    }
}
