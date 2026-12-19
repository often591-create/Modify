package com.often591.modify;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class UsageQualityTest {
    @Test public void phrasesCoverEachToolWithoutGuessingUnknownInputs(){
        String[] phrases={"找出重複","轉成 PDF","下载中断","打開壓縮檔","移除應用","内置软件","手機發燙",
            "浏览目录","誤刪","誰能定位","照片太暗","耳機音質","連接另一台","網路很慢","一直閃退","比對檔案","控制電視","倒數計時","復原變更"};
        assertEquals(Module.ALL.length,phrases.length);
        for(int i=0;i<phrases.length;i++)
            assertEquals(phrases[i],Collections.singletonList(Module.values()[i]),TaskPhrases.find(ToolSearch.key("我想"+phrases[i])));
        assertTrue(TaskPhrases.find(ToolSearch.key("unknown entry")).isEmpty());
        assertTrue(TaskPhrases.find("").isEmpty());
        assertEquals(2,TaskPhrases.find(ToolSearch.key("網速慢而且手機發燙")).size());
    }

    @Test public void reportShowsReferenceAndDoesNotFillGaps(){
        String[] words={"Local <report>","Scope","Min","Avg","Max","Before","Now","Change"};
        String html=MetricReport.html(Arrays.asList(1L,2L),
            Arrays.asList(new double[]{10,55},new double[]{15,Double.NaN}),3,new double[]{10,55},1L,words);
        assertTrue(html.contains("+5.0 pp"));
        assertTrue(html.contains("Local &lt;report&gt;"));
        assertTrue(html.contains("Change —"));
        assertFalse(html.contains("NaN"));
        assertFalse(html.contains("Infinity"));
    }
}
