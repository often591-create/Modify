package com.often591.modify.wifi.service;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.system.Os;
import android.system.StructStatVfs;
import com.often591.modify.R;
import com.often591.modify.wifi.core.Downloader;
import com.often591.modify.wifi.core.DownloadCheckpoint;
import com.often591.modify.wifi.core.Fmt;
import com.often591.modify.wifi.net.NetInfo;
import com.often591.modify.wifi.ui.DownloadActivity;
import com.often591.modify.wifi.ui.Texts;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.channels.FileChannel;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Keeps a download running in the foreground, with the screen off too. When the network drops for
 * longer than the downloader's own retries, it waits (up to 30 minutes) and resumes by itself.
 */
public class DownloadService extends Service {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.often591.modify.wifi.data.Lang.wrap(base));
    }

    public static final String PAUSE = "com.often591.modify.wifi.download.PAUSE", CANCEL = "com.often591.modify.wifi.download.CANCEL";
    public static final long WAIT_LIMIT = 30 * 60_000L;
    public static volatile boolean running, waiting;
    public static volatile String status = "";

    // Observers are only registered by resumed screens. Active transfers still use bounded UI ticks.
    private static final java.util.Set<Runnable> observers =
            new java.util.concurrent.CopyOnWriteArraySet<>();
    public static void observe(Runnable listener) { observers.add(listener); }
    public static void unobserve(Runnable listener) { observers.remove(listener); }
    private static void stateChanged() {
        for (Runnable listener : observers) listener.run();
    }
    public static volatile int percent = -1;

    private final Handler ui = new Handler(Looper.getMainLooper());
    /** This hand-off exists in memory only. No URL history or automatic installation. */
    public static final class Completed {
        public final Uri uri;
        public final String name, expected;
        Completed(SharedPreferences s) {
            uri = Uri.parse(s.getString("uri", ""));
            name = s.getString("name", "");
            expected = s.getString("sha256", "");
        }
    }
    public static volatile Completed completed;
    public static volatile boolean removing;
    private volatile Downloader job;
    private volatile Downloader.Cancellation cancellation = new Downloader.Cancellation();
    private volatile FileChannel channel;
    private volatile boolean pauseWanted, cancelWanted;
    private final Object networkLock = new Object();
    private long lastBytes, lastTime, total;
    private long attemptReceived, serverDelay;
    private double speed;
    public static final int[] LIMITS={0,256*1024,512*1024,1<<20,2<<20,5<<20,10<<20,20<<20};
    private static final TransferTrace trace=new TransferTrace();
    public static TransferTrace.Window transferWindow(int size){return trace.window(size);}
    public static int limitIndex(Context context){
        int i=context.getSharedPreferences("transfer-options",MODE_PRIVATE).getInt("limit",0);
        return i>=0&&i<LIMITS.length?i:0;
    }
    private final SharedPreferences.OnSharedPreferenceChangeListener rateChanged=(prefs,key)->{
        Downloader current=job;
        if(current!=null)current.limitBytesPerSecond(LIMITS[limitIndex(this)]);
    };

    public static SharedPreferences state(Context c) { return c.getSharedPreferences("download", MODE_PRIVATE); }

    /** Uses the normal route (VPN included) but refuses metered networks unless allowed. */
    public static Downloader.Opener opener(Context c, final boolean metered) {
        final Context app = c.getApplicationContext();
        return (URL url) -> {
            if (!metered && (NetInfo.cm(app).getActiveNetwork() == null || NetInfo.metered(app)))
                throw new IOException("no unmetered network");
            return (HttpURLConnection) url.openConnection();
        };
    }

    /** Deletion is provider I/O. Keep the task available if the provider rejects it. */
    public static synchronized void discard(Context context, String requested) {
        Context app = context.getApplicationContext();
        if (running || removing || requested == null || requested.isEmpty()
                || !requested.equals(state(app).getString("uri", ""))) return;
        removing = true;
        status = app.getString(R.string.desk_wait);
        stateChanged();
        new Thread(() -> {
            boolean deleted = false;
            try {
                Uri uri = Uri.parse(requested);
                if ("content".equals(uri.getScheme()))
                    deleted = DocumentsContract.deleteDocument(app.getContentResolver(), uri);
            } catch (Exception ignored) { }
            final boolean ok = deleted;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (requested.equals(state(app).getString("uri", ""))) {
                    if (ok) {
                        state(app).edit().clear().apply();
                        percent = -1;
                    }
                    status = app.getString(ok ? R.string.wd_dl_cancelled : R.string.desk_dl_kept);
                }
                removing = false;
                stateChanged();
            });
        }, "modify-remove-download").start();
    }

    private void notifyProgress(String text, int value) {
        try { Notify.manager(this).notify(Notify.ID_DOWNLOAD, progress(text, value)); }
        catch (RuntimeException ignored) { /* the foreground job still reports in-app */ }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String action = i == null ? null : i.getAction();
        if (PAUSE.equals(action) || CANCEL.equals(action)) {
            if (!running) { stopSelf(); return START_NOT_STICKY; }
            if (CANCEL.equals(action)) {
                if (!state(this).getString("uri", "").equals(i.getStringExtra("destination"))) return START_NOT_STICKY;
                cancelWanted = true;
            } else pauseWanted = true;
            status = getString(R.string.wd_dl_stopping);
            cancellation.stop();
            synchronized (networkLock) { networkLock.notifyAll(); }
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        if (removing || state(this).getString("uri", "").isEmpty()) { stopSelf(); return START_NOT_STICKY; }
        completed = null;
        try {
            Notify.foreground(this, Notify.ID_DOWNLOAD, progress(getString(R.string.wd_dl_connecting), -1), Notify.TYPE_DATA_SYNC);
        } catch (RuntimeException e) {
            status = getString(R.string.wd_dl_refused);
            stateChanged();
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        trace.reset();speed=0;
        getSharedPreferences("transfer-options",MODE_PRIVATE).registerOnSharedPreferenceChangeListener(rateChanged);
        waiting = false;
        pauseWanted = cancelWanted = false;
        cancellation = new Downloader.Cancellation();
        status = getString(R.string.wd_dl_connecting);
        stateChanged();
        percent = -1;
        new Thread(() -> {
            try { loop(); }
            catch (RuntimeException error) {
                ui.post(() -> {
                    status = getString(R.string.wd_dl_failed, error.getClass().getSimpleName());
                    running = waiting = false;
                    stateChanged();
                    try { Notify.background(this); } finally { stopSelf(); }
                });
            }
        }, "download").start();
        return START_NOT_STICKY;
    }

    /** Android 15+: data-sync services may run 6 hours a day; pause cleanly when the system says time is up. */
    @Override public void onTimeout(int startId, int type) {
        pauseWanted = true;
        status = getString(R.string.wd_dl_timeout);
        cancellation.stop();
        synchronized (networkLock) { networkLock.notifyAll(); }
        // Do not depend on a slow provider or hash read finishing before Android's grace period.
        Notify.background(this);
        stopSelf();
    }

    private void loop() {
        String message;
        boolean ok;
        Downloader.Recovery recovery = new Downloader.Recovery(WAIT_LIMIT);
        int consecutive = 0;
        boolean refreshed = false;
        while (true) {
            serverDelay = 0;
            String[] r = download();
            message = r[0];
            ok = "ok".equals(r[1]);
            if ("expired".equals(r[1]) && !refreshed) {
                // Re-probe the original URL once. The usual resume checks still apply.
                refreshed = true;
                if (!pauseWanted && !cancelWanted) continue;
            }
            if (!"network".equals(r[1]) || pauseWanted || cancelWanted) break;
            // One recovery budget covers every failed attempt, including failures while a network
            // is already available. Wall-clock changes must not extend the recovery window.
            long retryUntil = recovery.afterFailure(SystemClock.elapsedRealtime(), attemptReceived);
            if (serverDelay > 0) {
                long delay = Math.max(serverDelay, 2000L << Math.min(5, consecutive++));
                if (delay >= retryUntil - SystemClock.elapsedRealtime()) break;
                waiting = true;
                status = message;
                notifyProgress(status, percent);
                long resumeAt = SystemClock.elapsedRealtime() + delay;
                try {
                    synchronized (networkLock) {
                        while (!pauseWanted && !cancelWanted && SystemClock.elapsedRealtime() < resumeAt)
                            networkLock.wait(Math.max(1, resumeAt - SystemClock.elapsedRealtime()));
                    }
                } catch (InterruptedException stop) {
                    Thread.currentThread().interrupt();
                    break;
                } finally { waiting = false; }
            } else consecutive = 0;
            if (!waitForNetwork(retryUntil)) {
                message = getString(pauseWanted || cancelWanted ? R.string.wd_dl_paused : R.string.wd_dl_gave_up);
                break;
            }
        }
        final String text = message;
        final boolean done = ok;
        ui.post(() -> {
            SharedPreferences prefs = state(DownloadService.this);
            String destination = prefs.getString("uri", "");
            // A late Cancel must never delete a completed, verified file.
            if (done) {
                completed = new Completed(prefs);
                prefs.edit().clear().apply();
                percent = 100;
            }
            status = text;
            running = false;
            stateChanged();
            waiting = false;
            if (cancelWanted && !done) discard(DownloadService.this, destination);
            try {
                Notify.background(DownloadService.this);
                if (!cancelWanted && !pauseWanted && Notify.allowed(DownloadService.this))
                    Notify.manager(DownloadService.this).notify(Notify.ID_DOWNLOAD_DONE,
                            Notify.builder(DownloadService.this, Notify.DONE).setContentTitle(getString(R.string.wd_dl_title))
                                    .setContentText(text).setAutoCancel(true)
                                    .setContentIntent(Notify.activity(DownloadService.this, 2, DownloadActivity.class)).build());
            } catch (RuntimeException unavailable) { /* notification permission may change */ }
            stopSelf();
        });
    }

    /** Waits for a usable network; false after the limit or when the user pauses/cancels. */
    private boolean waitForNetwork(long until) {
        if (SystemClock.elapsedRealtime() >= until || pauseWanted || cancelWanted) return false;
        waiting = true;
        status = getString(R.string.wd_dl_waiting);
        notifyProgress(status, percent);
        boolean metered = state(this).getBoolean("metered", false);
        ConnectivityManager cm = NetInfo.cm(this);
        NetworkRequest.Builder b = new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        if (!metered) b.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) {
                synchronized (networkLock) { networkLock.notifyAll(); }
            }
        };
        try {
            cm.registerNetworkCallback(b.build(), cb);
            synchronized (networkLock) {
                while (!pauseWanted && !cancelWanted && SystemClock.elapsedRealtime() < until && !usable(metered))
                    networkLock.wait(Math.min(5000, Math.max(1, until - SystemClock.elapsedRealtime())));
            }
        } catch (InterruptedException | RuntimeException ignored) {
        } finally {
            try { cm.unregisterNetworkCallback(cb); } catch (RuntimeException ignored) { }
            waiting = false;
        }
        // Give the new network a moment to settle before reconnecting.
        for (int i = 0; i < 10 && !pauseWanted && !cancelWanted && SystemClock.elapsedRealtime() < until; i++)
            try { Thread.sleep(200); } catch (InterruptedException ignored) { break; }
        return !pauseWanted && !cancelWanted && SystemClock.elapsedRealtime() < until && usable(metered);
    }

    private boolean usable(boolean metered) {
        ConnectivityManager cm = NetInfo.cm(this);
        Network n = cm.getActiveNetwork();
        if (n == null) return false;
        NetworkCapabilities k = cm.getNetworkCapabilities(n);
        return k != null && k.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && (metered || k.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
    }

    /** One attempt. Returns {message, outcome} with outcome ok, paused, network or failed. */
    private String[] download() {
        SharedPreferences s = state(this);
        PowerManager.WakeLock wake = null;
        WifiManager.WifiLock wifi = null;
        ParcelFileDescriptor file = null;
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wifianalyzer:download");
                wake.acquire(12 * 3_600_000L);
            }
            // A Wi-Fi radio is optional (e.g. Ethernet devices). Its performance lock is best effort.
            try {
                WifiManager manager = NetInfo.wifi(this);
                if (manager != null) {
                    wifi = manager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "wifianalyzer:download");
                    wifi.acquire();
                }
            } catch (RuntimeException unavailable) { /* keep the normal network route */ }
            Downloader.Opener opener = opener(this, s.getBoolean("metered", false));
            Downloader.Info info;
            try {
                info = Downloader.probe(opener, s.getString("url", ""), cancellation);
            } catch (Downloader.TemporaryStatus e) {
                serverDelay = Math.max(1, e.waitMs);
                return new String[]{Texts.download(this, e.getMessage()), "network"};
            } catch (Downloader.Fatal e) {
                throw e;
            } catch (IOException e) {
                if (pauseWanted || cancelWanted || cancellation.isStopped())
                    return new String[]{getString(R.string.wd_dl_paused), "paused"};
                String text = String.valueOf(e.getMessage()).contains("unmetered") ? getString(R.string.wd_dl_no_wifi)
                        : getString(R.string.wd_dl_failed, e.getClass().getSimpleName());
                return new String[]{text, "network"};
            }
            boolean hasHash = !s.getString("sha256", "").trim().isEmpty();
            Downloader.Strategy strategy=Downloader.strategy(info,hasHash);
            long[] progress = s.getBoolean("restart", false) ? null :
                    DownloadCheckpoint.decode(s.getString("progress", ""),s.getLong("size",-1));
            String oldTag = s.getString("tag", "");
            if (progress != null) {
                Downloader.Resume r = Downloader.resume(s.getLong("size", -1), info.size, oldTag, info.tag,
                        s.getString("resource", ""), info.resource, hasHash);
                if (r == Downloader.Resume.CHANGED) throw new Downloader.Fatal(Downloader.CHANGED);
                // Nothing proves the saved bytes belong to the file offered now: start over rather than risk a mixed file.
                if (r == Downloader.Resume.RESTART) progress = null;
            }
            file = getContentResolver().openFileDescriptor(Uri.parse(s.getString("uri", "")), "rw");
            if (file == null) throw new SecurityException();
            FileChannel out = new FileOutputStream(file.getFileDescriptor()).getChannel();
            channel = out;
            final Downloader d = new Downloader(opener, info, out, progress, cancellation,hasHash);
            long have = d.received.get();
            attemptReceived = have;
            total = info.size;
            StructStatVfs fs = Os.fstatvfs(file.getFileDescriptor());
            long free = Math.max(0, fs.f_bavail * fs.f_frsize - (100L << 20));
            if (total > have && total - have > free)
                return new String[]{getString(R.string.wd_dl_need_space, Fmt.size(total - have)), "failed"};
            if (pauseWanted || cancelWanted || cancellation.isStopped())
                return new String[]{getString(R.string.wd_dl_paused), "paused"};
            if (have == 0) out.truncate(0);
            // Keep the accepted progress and its identity in one checkpoint. In particular, never
            // pair a new validator/resource with stale progress after a restart or an app upgrade.
            SharedPreferences.Editor accepted=s.edit().putLong("size", info.size).putString("tag", info.tag)
                    .putString("resource", info.resource).putBoolean("ranges",info.ranges)
                    .putBoolean("restart",false);
            checkpoint(accepted,strategy.resumable()?DownloadCheckpoint.capture(d.done,info.size):null).apply();
            job = d;
            d.limitBytesPerSecond(LIMITS[limitIndex(this)]);
            speed=0;
            if (pauseWanted || cancelWanted) d.stop();
            lastBytes = have;
            lastTime = System.nanoTime();
            trace.start(lastTime,have);
            // SAF force() can be slow. Keep checkpoints off the main looper so Pause and onTimeout
            // can always stop the network and stopSelf immediately.
            ScheduledExecutorService reports = Executors.newSingleThreadScheduledExecutor();
            reports.scheduleWithFixedDelay(() -> { if (job == d) report(d,strategy.resumable()); }, 0, 1000, TimeUnit.MILLISECONDS);
            String error;
            try { error = d.run(s.getInt("threads", 8)); }
            finally {
                attemptReceived = d.received.get();
                trace.record(System.nanoTime(),attemptReceived,true);
                job = null;
                reports.shutdown();
                // Finish any older checkpoint before the final force/save or closing its file.
                boolean interrupted = Thread.interrupted();
                while (!reports.isTerminated()) try { reports.awaitTermination(1, TimeUnit.SECONDS); }
                catch (InterruptedException e) { interrupted = true; }
                if (interrupted) Thread.currentThread().interrupt();
            }
            boolean complete = d.complete();
            if (complete) {
                if (info.size >= 0) out.truncate(info.size);
                out.force(true);
                if (out.size() != d.received.get()) {
                    invalidateProgress(s);
                    throw new Downloader.Fatal(Downloader.CANNOT_WRITE);
                }
                if(strategy.resumable()&&hasHash)
                    checkpoint(s.edit(),DownloadCheckpoint.capture(d.done,info.size)).apply();
            } else if (strategy.resumable()) {
                out.force(false);
                checkpoint(s.edit(),DownloadCheckpoint.capture(d.done,info.size)).apply();
            }
            if (complete) {
                long size = d.received.get();
                String expected = s.getString("sha256", "").trim().toLowerCase(Locale.US);
                String check = "";
                if (!expected.isEmpty()) {
                    ParcelFileDescriptor rd = getContentResolver().openFileDescriptor(Uri.parse(s.getString("uri", "")), "r");
                    if (rd == null) throw new SecurityException();
                    try (FileChannel in = new ParcelFileDescriptor.AutoCloseInputStream(rd).getChannel()) {
                        String actual = Downloader.sha256(in, size, cancellation);
                        if (!actual.equals(expected)) {
                            invalidateProgress(s);
                            return new String[]{getString(R.string.wd_dl_hash_bad, actual), "failed"};
                        }
                        check = getString(R.string.wd_dl_hash_ok);
                    }
                }
                return new String[]{getString(R.string.wd_dl_done, s.getString("name", ""), Fmt.size(size)) + check, "ok"};
            }
            if (error == null) return new String[]{getString(R.string.wd_dl_paused), "paused"};
            if (d.expiredRedirect(error))
                return new String[]{Texts.download(this, error), "expired"};
            if (d.networkLost) return new String[]{Texts.download(this, error), "network"};
            return new String[]{Texts.download(this, error) + (strategy.resumable()&&d.received.get()>0
                    ?getString(R.string.wd_dl_can_resume):"\n"+getString(R.string.dl_restart_note)), "failed"};
        } catch (Downloader.Fatal e) {
            return new String[]{Texts.download(this, e.getMessage()), "failed"};
        } catch (SecurityException e) {
            return new String[]{getString(R.string.wd_dl_no_permission), "failed"};
        } catch (Exception e) {
            if (pauseWanted || cancelWanted || cancellation.isStopped())
                return new String[]{getString(R.string.wd_dl_paused), "paused"};
            // Only the probe and Downloader's exhausted network retries enter automatic recovery.
            // A deleted/unwritable SAF document or a failed force/read cannot be fixed by waiting
            // for connectivity, and must not repeatedly probe the server and reopen the same URI.
            return new String[]{Texts.download(this, Downloader.CANNOT_WRITE), "failed"};
        } finally {
            job = null;
            channel = null;
            try { if (file != null) file.close(); } catch (IOException ignored) { }
            try { if (wifi != null && wifi.isHeld()) wifi.release(); } catch (RuntimeException ignored) { }
            try { if (wake != null && wake.isHeld()) wake.release(); } catch (RuntimeException ignored) { }
        }
    }

    private void report(Downloader d, boolean resumable) {
        long bytes = d.received.get(), now = System.nanoTime();
        double current = (bytes - lastBytes) / Math.max(1e-3, (now - lastTime) / 1e9);
        if(job==d)trace.record(now,bytes,false);
        speed = speed == 0 ? current : speed * 0.6 + current * 0.4;
        lastBytes = bytes;
        lastTime = now;
        // Snapshot first: workers may write more while force() runs. Never persist newer, unflushed progress.
        DownloadCheckpoint saved = resumable?DownloadCheckpoint.capture(d.done,total):null;
        try {
            FileChannel c = channel;
            if (c != null && saved != null) {
                c.force(false);
                checkpoint(state(this).edit(),saved).apply();
            }
        } catch (IOException ignored) {
        }
        percent = total > 0 ? (int) Math.min(99, bytes * 100d / total) : -1;
        String left = "";
        if (total > 0 && speed > 1000) left = com.often591.modify.wifi.data.Lang.fw(this, "　") + getString(R.string.wd_dl_left, Fmt.clock((long) ((total - bytes) / speed)));
        String text = Fmt.size(bytes) + (total > 0 ? " / " + Fmt.size(total) : "") + "\n"
                + Fmt.rate(speed) + com.often591.modify.wifi.data.Lang.fw(this, "（") + Fmt.mbps(speed * 8) + com.often591.modify.wifi.data.Lang.fw(this, "）") + left;
        if (job == d && !pauseWanted && !cancelWanted) {
            status = text;
            notifyProgress(text.replace('\n', ' '), percent);
        }
    }

    static SharedPreferences.Editor checkpoint(SharedPreferences.Editor edit,DownloadCheckpoint saved) {
        if(saved==null)return edit.remove("progress").remove("savedBytes").remove("fullBlocks").remove("blockCount");
        return edit.putString("progress",saved.encoded).putLong("savedBytes",saved.bytes)
                .putInt("fullBlocks",saved.complete).putInt("blockCount",saved.blocks);
    }

    static void invalidateProgress(SharedPreferences s) {
        checkpoint(s.edit(),null).putBoolean("restart", true).apply();
        percent = -1;
    }

    @Override public void onDestroy() {
        getSharedPreferences("transfer-options",MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(rateChanged);
        if (running) {
            pauseWanted = true;
            cancellation.stop();
            synchronized (networkLock) { networkLock.notifyAll(); }
        }
        super.onDestroy();
    }

    private Notification progress(String text, int pct) {
        Notification.Builder b = Notify.builder(this, Notify.DOWNLOAD)
                .setContentTitle(getString(R.string.wd_dl_title) + (pct >= 0 ? " " + pct + "%" : ""))
                .setContentText(text).setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(Notify.activity(this, 2, DownloadActivity.class))
                .addAction(Notify.action(this, R.string.wd_dl_pause, Notify.service(this, 3, DownloadService.class, PAUSE)));
        if (pct >= 0) b.setProgress(100, pct, false);
        return b.build();
    }
}
