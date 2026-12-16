package com.often591.modify;
import com.often591.modify.wifi.core.Downloader;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
public final class DownloaderCancellationRaceTest{
    static int checks;
    static void check(boolean value){if(!value)throw new AssertionError("Download cancellation case "+checks);checks++;}
    public static void main(String[] args)throws Exception{
        for(int i=0;i<100;i++){
            Downloader.Cancellation cancel=new Downloader.Cancellation();
            CountDownLatch entered=new CountDownLatch(1), disconnected=new CountDownLatch(1);
            AtomicReference<Throwable> result=new AtomicReference<>();
            Thread worker=new Thread(()->{
                try{Downloader.probe(url->new HttpURLConnection(url){
                    public void connect(){}
                    public boolean usingProxy(){return false;}
                    public void disconnect(){disconnected.countDown();throw new IllegalStateException("simulated concurrent close");}
                    public int getResponseCode(){
                        entered.countDown();
                        try{if(!disconnected.await(2,TimeUnit.SECONDS))throw new AssertionError("disconnect missing");}
                        catch(InterruptedException e){throw new IllegalStateException(e);}
                        throw new NullPointerException("simulated platform race");
                    }
                },"http://controlled.test/file",cancel);}catch(Throwable error){result.set(error);}
            });
            worker.start();check(entered.await(2,TimeUnit.SECONDS));cancel.stop();worker.join(2000);
            check(!worker.isAlive());check(result.get() instanceof InterruptedIOException);check(result.get().getCause() instanceof NullPointerException);
        }
        // Runtime errors unrelated to cancellation remain visible.
        try{Downloader.probe(url->{throw new IllegalStateException("uncancelled failure");},"http://controlled.test/file");throw new AssertionError("masked");}
        catch(IllegalStateException expected){check(expected.getMessage().equals("uncancelled failure"));}
        System.out.println("DownloaderCancellationRace: "+checks+" deterministic concurrent close and classification checks passed");
    }
}
