package com.often591.modify;

import android.app.UiAutomation;
import android.os.ParcelFileDescriptor;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

/** Opt-in cross-app test on a disposable emulator. Only the test APK can use UiAutomation. */
public class MeterDeviceTest {
    private static String shell(String command){
        UiAutomation automation=InstrumentationRegistry.getInstrumentation().getUiAutomation();
        return read(automation.executeShellCommand(command));
    }
    private static String read(ParcelFileDescriptor fd){
        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd);
                ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] chunk=new byte[4096];
            for(int n;(n=in.read(chunk))>=0&&out.size()<200000;)out.write(chunk,0,n);
            return out.toString("UTF-8");
        }catch(IOException bad){throw new AssertionError(bad);}
    }
    @Test public void settingsPresentation(){check(false);}
    @Test public void gameSurface(){check(true);}
    private void check(boolean game){
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=31&&"true".equals(InstrumentationRegistry.getArguments().getString("measure")));
        String pkg=game?"com.often591.modify.test":"com.android.settings";
        shell(game?"am start -W -n "+pkg+"/com.often591.modify.FrameSourceActivity":"am start -W -a android.settings.SETTINGS");
        try{
            GameFrames reader=new GameFrames(args->{
                if(args.length==3)return shell("dumpsys SurfaceFlinger --list");
                assertEquals(4,args.length);
                // UiAutomation splits whitespace literally. Preserve the exact layer as one argument.
                ParcelFileDescriptor[] pipes=InstrumentationRegistry.getInstrumentation().getUiAutomation()
                    .executeShellCommandRw("xargs -0 dumpsys SurfaceFlinger --latency");
                try(OutputStream input=new ParcelFileDescriptor.AutoCloseOutputStream(pipes[1])){
                    input.write(args[3].getBytes(StandardCharsets.UTF_8));input.write(0);
                }catch(IOException failure){throw new AssertionError(failure);}
                return read(pipes[0]);
            });
            GameFrames.Sample s=null;
            for(int i=0;i<4&&s==null;i++){
                if(game)android.os.SystemClock.sleep(750);
                else shell(i%2==0?"input swipe 500 1800 500 400 450":"input swipe 500 400 500 1800 450");
                s=game?reader.readGame(pkg):reader.read(pkg);
            }
            assertNotNull("Missing presentation timestamps for "+pkg,s);
            assertTrue(s.intervals>1&&s.fps>0&&s.p95>0);
            if(game)assertTrue("30 fps source measured "+s.fps,s.fps<=32);
            android.os.Bundle metrics=new android.os.Bundle();
            metrics.putString("meter",s.fps+","+s.p95+","+s.intervals+","+s.slow);
            InstrumentationRegistry.getInstrumentation().sendStatus(2,metrics);
        }finally{shell(game?"input keyevent KEYCODE_BACK":"input keyevent KEYCODE_HOME");}
    }
}
