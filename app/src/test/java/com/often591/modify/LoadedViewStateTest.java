package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;

public class LoadedViewStateTest {
    private LoadedViewState state(){
        return new LoadedViewState("demo",2,3,"Large",true,1,"row-b",-20);
    }
    @Test public void reorderedOrRemovedItemsNeverSelectByStaleIndex(){
        LoadedViewState s=state();
        assertEquals(1,s.locate(Arrays.asList("a","b","c"),v->"row-"+v));
        assertEquals(0,s.locate(Arrays.asList("b","c"),v->"row-"+v));
        assertEquals(-1,s.locate(Arrays.asList("a","c"),v->"row-"+v));
    }
    @Test public void localizedSizeGroupsKeepTheirMeaning(){
        assertEquals("大型",state().groupFor(new String[]{"小型","大型"},"目錄","其他"));
        assertEquals("Large",state().groupFor(new String[]{"小型"},"目錄","其他"));
        LoadedViewState pkg=new LoadedViewState("",0,0,"app.demo",false,1,null,0);
        assertEquals("app.demo",pkg.groupFor(new String[]{"小型","大型"},"目錄","其他"));
        LoadedViewState folder=new LoadedViewState("",0,0,"Directory",false,-2,null,0);
        assertEquals("目錄",folder.groupFor(new String[0],"目錄","其他"));
    }
    @Test public void onlyRecentDirectoryViewsRemainInMemory(){
        LoadedViewState.Folders folders=new LoadedViewState.Folders();
        for(int i=0;i<12;i++)folders.put("dir"+i,state());
        assertNotNull(folders.get("dir0"));
        folders.put("dir12",state());
        assertEquals(12,folders.size());assertFalse(folders.containsKey("dir1"));
        assertTrue(folders.containsKey("dir0"));
    }
}
