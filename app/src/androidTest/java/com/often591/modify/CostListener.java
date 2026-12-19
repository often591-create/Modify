package com.often591.modify;

import android.os.Bundle;
import android.os.Debug;
import android.os.Process;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.runner.Description;
import org.junit.runner.notification.RunListener;

/** Test process totals, including instrumentation. CPU and ART counters do not measure energy. */
public final class CostListener extends RunListener {
    static final class Reading {
        private final long bytes = allocated();
        private final long cpu = Process.getElapsedCpuTime();
        private final long start = SystemClock.elapsedRealtimeNanos();

        private static long allocated() {
            try { return Long.parseLong(Debug.getRuntimeStat("art.gc.bytes-allocated")); }
            catch (NumberFormatException unavailable) { return -1; }
        }

        void finish(String label) {
            long micros = (SystemClock.elapsedRealtimeNanos() - start) / 1000;
            long cpuMs = Process.getElapsedCpuTime() - cpu;
            long end = allocated();
            Bundle data = new Bundle();
            data.putString("modifyCost", label + "," + micros + "," + cpuMs + ","
                    + (bytes < 0 || end < bytes ? -1 : end - bytes));
            InstrumentationRegistry.getInstrumentation().sendStatus(2, data);
        }
    }

    private Reading reading;
    @Override public void testStarted(Description d) { reading = new Reading(); }
    @Override public void testFinished(Description d) {
        if (reading != null) reading.finish(d.getClassName() + "#" + d.getMethodName());
        reading = null;
    }
}
