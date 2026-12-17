package com.often591.modify.wifi.core;

import java.util.concurrent.atomic.AtomicLongArray;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.often591.modify.wifi.core.Downloader.BLOCK;

public class DownloadCheckpointTest {
    @Test public void partialBlocksAndShortTailUseOneImmutableSnapshot(){
        AtomicLongArray data=new AtomicLongArray(new long[]{3,BLOCK,5});
        DownloadCheckpoint saved=DownloadCheckpoint.capture(data,BLOCK*2+5);
        data.set(0,8);
        assertEquals(3,saved.blocks);
        assertEquals(2,saved.complete);
        assertEquals(BLOCK+8,saved.bytes);
        assertArrayEquals(new long[]{3,BLOCK,5},DownloadCheckpoint.decode(saved.encoded,BLOCK*2+5));
    }
    @Test public void malformedCheckpointNeverRestoresPartialState(){
        for(String text:new String[]{null,"","0","1,","1,,1",",2","-1,0","+1,0","1,0,","8388609,0",
                "1,4","1,0,1","1,三","00000000,0","1, 1","1,1\n"})
            assertNull(text,DownloadCheckpoint.decode(text,BLOCK+3));
        assertNull(DownloadCheckpoint.decode("0",Long.MAX_VALUE));
        assertNull(DownloadCheckpoint.decode("0",-1));
        assertArrayEquals(new long[]{0},DownloadCheckpoint.decode("0",1));
    }
    @Test public void lastSupportedSizeRoundTrips(){
        int count=Downloader.MAX_BLOCKS;
        AtomicLongArray data=new AtomicLongArray(count);
        for(int i=0;i<count;i++)data.set(i,BLOCK);
        long size=BLOCK*count;
        DownloadCheckpoint saved=DownloadCheckpoint.capture(data,size);
        assertEquals(size,saved.bytes);
        assertEquals(count,saved.complete);
        assertEquals(BLOCK,DownloadCheckpoint.decode(saved.encoded,size)[count-1]);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsOverlongTail(){
        DownloadCheckpoint.capture(new AtomicLongArray(new long[]{0,7}),BLOCK+6);
    }
}
