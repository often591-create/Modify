package com.often591.modify.wifi.core;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.often591.modify.wifi.core.Downloader.Strategy.*;

public class DownloadStrategyTest {
    private final Downloader.Info info=new Downloader.Info();

    @Test public void fullySavedTransferDoesNotFetchAgainAndTruncationDropsProgress()throws Exception{
        info.url="https://example.invalid/test";
        info.ranges=true;info.size=Downloader.BLOCK+3;info.tag="\"v1\"";
        long[] saved=DownloadCheckpoint.decode("8388608,3",info.size);
        java.io.File file=java.io.File.createTempFile("transfer-restore",".bin");
        java.util.concurrent.atomic.AtomicInteger opens=new java.util.concurrent.atomic.AtomicInteger();
        Downloader.Opener opener=url->{opens.incrementAndGet();throw new Downloader.Fatal(Downloader.CHANGED);};
        try(java.io.RandomAccessFile out=new java.io.RandomAccessFile(file,"rw")){
            out.setLength(info.size);
            Downloader restored=new Downloader(opener,info,out.getChannel(),saved);
            assertNull(restored.run(16));
            assertTrue(restored.complete());
            assertEquals(0,opens.get());
            out.setLength(info.size-1);
            Downloader truncated=new Downloader(opener,info,out.getChannel(),saved);
            assertEquals(0,truncated.received.get());
            assertFalse(truncated.complete());
            assertEquals(Downloader.CHANGED,truncated.run(0));
            assertEquals(1,opens.get());
        }finally{java.nio.file.Files.deleteIfExists(file.toPath());}
    }

    @Test public void weakTagCannotRestoreBytesWithoutFinalHash()throws Exception{
        info.url="https://example.invalid/test";
        info.ranges=true;info.size=4;info.tag="W/\"v1\"";
        long[] saved=DownloadCheckpoint.decode("4",info.size);
        java.io.File file=java.io.File.createTempFile("transfer-weak",".bin");
        try(java.io.RandomAccessFile out=new java.io.RandomAccessFile(file,"rw")){
            out.setLength(4);
            Downloader.Opener opener=url->{throw new AssertionError("unexpected request");};
            assertEquals(0,new Downloader(opener,info,out.getChannel(),saved).received.get());
            Downloader withHash=new Downloader(opener,info,out.getChannel(),saved,new Downloader.Cancellation(),true);
            assertEquals(4,withHash.received.get());
            assertNull(withHash.run(4));
            assertTrue(withHash.complete());
        }finally{java.nio.file.Files.deleteIfExists(file.toPath());}
    }

    @Test public void capabilityRequiresKnownBoundedRangesEvenWithHash(){
        assertEquals(NO_RANGES,Downloader.strategy(info,true));
        info.ranges=true;
        assertEquals(UNKNOWN_SIZE,Downloader.strategy(info,true));
        info.size=0;
        assertEquals(UNKNOWN_SIZE,Downloader.strategy(info,true));
        info.size=Downloader.BLOCK*Downloader.MAX_BLOCKS;
        assertEquals(FINAL_HASH,Downloader.strategy(info,true));
        assertEquals(Downloader.MAX_BLOCKS,Downloader.blocks(info));
        info.size++;
        assertEquals(TOO_LARGE,Downloader.strategy(info,true));
        assertEquals(1,Downloader.blocks(info));
    }
    @Test public void distinguishesWeakAndStrongIdentity(){
        info.size=100;info.ranges=true;
        for(String value:new String[]{null,"","W/\"v1\"","Wed, 21 Oct 2015 07:28:00 GMT"}){
            info.tag=value;
            assertEquals(UNVERIFIED,Downloader.strategy(info,false));
            assertEquals(FINAL_HASH,Downloader.strategy(info,true));
        }
        info.tag="\"v1\"";
        assertEquals(STRONG_TAG,Downloader.strategy(info,false));
        assertEquals(FINAL_HASH,Downloader.strategy(info,true));
    }
    @Test public void neverSchedulesMoreWorkersThanUnfinishedBlocks(){
        assertEquals(0,Downloader.workers(8,0));
        assertEquals(1,Downloader.workers(16,1));
        assertEquals(3,Downloader.workers(8,3));
        assertEquals(4,Downloader.workers(4,12));
        assertEquals(16,Downloader.workers(Integer.MAX_VALUE,32));
        assertEquals(1,Downloader.workers(0,32));
    }
}
