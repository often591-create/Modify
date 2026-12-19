package com.often591.modify.wifi.ui;

import static org.junit.Assert.*;

import android.Manifest;
import android.os.Build;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.GrantPermissionRule;
import com.often591.modify.wifi.core.Downloader;
import com.often591.modify.R;
import com.often591.modify.wifi.service.DownloadService;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The Activity's initial HTTP probe must be cancellable even before a server sends any headers. */
@RunWith(AndroidJUnit4.class)
public class DownloadActivityProbeTest {
    @Rule public final GrantPermissionRule notifications = GrantPermissionRule.grant(Build.VERSION.SDK_INT >= 33
            ? new String[]{Manifest.permission.POST_NOTIFICATIONS} : new String[0]);

    @Test public void idleDownloadShowsInvalidLinkImmediatelyWithoutTicks(){
        String previous=DownloadService.status;
        assertFalse(DownloadService.running);
        try(ActivityScenario<DownloadActivity> s=ActivityScenario.launch(DownloadActivity.class)){
            s.onActivity(a->{
                DownloadService.state(a).edit().clear().commit();
                ((EditText)field(a,"url")).setText("invalid");
                assertTrue(((Button)field(a,"start")).performClick());
                assertEquals(a.getString(R.string.wd_dl_need_link),
                        ((android.widget.TextView)field(a,"status")).getText().toString());
            });
        } finally { DownloadService.status=previous; }
    }

    private static Object field(DownloadActivity a, String name) {
        try {
            Field f = DownloadActivity.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(a);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static Downloader.Cancellation start(DownloadActivity a, HeaderServer server) {
        assertFalse(DownloadService.running);
        DownloadService.state(a).edit().clear().commit();
        ((EditText) field(a, "url")).setText(server.url());
        ((EditText) field(a, "hash")).setText("");
        ((CheckBox) field(a, "metered")).setChecked(true); // Loopback does not need any device network.
        ((Button) field(a, "start")).performClick();
        assertEquals(Boolean.TRUE, field(a, "probing"));
        assertEquals(View.VISIBLE, ((Button) field(a, "cancel")).getVisibility());
        return (Downloader.Cancellation) field(a, "probeCancellation");
    }

    @Test public void rebuildingRetainsMeteredOptOutAndUserThreadChoice() {
        android.content.Context context=ApplicationProvider.getApplicationContext();
        assertFalse(DownloadService.running);
        assertTrue(DownloadService.state(context).edit().clear().putString("uri","content://test/partial")
                .putString("url","https://example.test/file.bin")
                .putInt("threads",4).putBoolean("metered",true).commit());
        try(ActivityScenario<DownloadActivity> screen=ActivityScenario.launch(DownloadActivity.class)){
            screen.onActivity(a->{
                CheckBox consent=(CheckBox)field(a,"metered");
                assertTrue(consent.isChecked());
                consent.setChecked(false);
                android.widget.RadioGroup choices=(android.widget.RadioGroup)field(a,"threads");
                assertEquals(4,choices.findViewById(choices.getCheckedRadioButtonId()).getTag());
                choices.check(choices.findViewWithTag(16).getId());
            });
            screen.recreate();
            screen.onActivity(a->{
                assertFalse(((CheckBox)field(a,"metered")).isChecked());
                android.widget.RadioGroup choices=(android.widget.RadioGroup)field(a,"threads");
                assertEquals(16,choices.findViewById(choices.getCheckedRadioButtonId()).getTag());
            });
        } finally { DownloadService.state(context).edit().clear().commit(); }
    }

    @Test public void failedIntegrityCheckOffersAnEnabledDownloadAgainAction() throws Exception {
        android.content.Context context = ApplicationProvider.getApplicationContext();
        assertFalse(DownloadService.running);
        DownloadService.state(context).edit().clear().putString("uri", "content://test/destination")
                .putString("url", "https://example.test/file.bin").putBoolean("restart", true).commit();
        try (ActivityScenario<DownloadActivity> scenario = ActivityScenario.launch(DownloadActivity.class)) {
            scenario.onActivity(a -> {
                try {
                    java.lang.reflect.Method refresh = DownloadActivity.class.getDeclaredMethod("refresh");
                    refresh.setAccessible(true);
                    refresh.invoke(a);
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                Button action = (Button) field(a, "start");
                assertTrue(action.isEnabled());
                assertEquals(a.getString(R.string.wd_dl_restart), action.getText().toString());
            });
        } finally { DownloadService.state(context).edit().clear().commit(); }
    }

    @Test public void pausedUsesFlushedBytesAndNeverReportsVerificationAsFinished(){
        android.content.Context context=ApplicationProvider.getApplicationContext();
        assertFalse(DownloadService.running);
        android.content.SharedPreferences prefs=DownloadService.state(context);
        prefs.edit().clear().putString("uri","content://test/pending").putBoolean("ranges",true)
                .putString("sha256",new String(new char[64]).replace((char)0,'a')).putLong("size",10)
                .putString("progress","4").putLong("savedBytes",4).putInt("blockCount",1).putInt("fullBlocks",0).commit();
        int old=DownloadService.percent;
        DownloadService.percent=91;
        try(ActivityScenario<DownloadActivity> screen=ActivityScenario.launch(DownloadActivity.class)){
            screen.onActivity(a->{
                assertEquals(a.getString(R.string.wd_dl_resume),((Button)field(a,"start")).getText().toString());
                assertEquals(40,((android.widget.ProgressBar)field(a,"bar")).getProgress());
                prefs.edit().putString("progress","10").putLong("savedBytes",10).putInt("fullBlocks",1).apply();
            });
            screen.recreate();
            screen.onActivity(a->{
                assertEquals(99,((android.widget.ProgressBar)field(a,"bar")).getProgress());
                assertTrue(((android.widget.TextView)field(a,"checkpoint")).getText().toString()
                        .contains(a.getString(R.string.dl_pending_hash)));
                prefs.edit().putBoolean("ranges",false).apply();
            });
            screen.recreate();
            screen.onActivity(a->{
                assertEquals(0,((android.widget.ProgressBar)field(a,"bar")).getProgress());
                assertEquals(a.getString(R.string.wd_dl_restart),((Button)field(a,"start")).getText().toString());
            });
        }finally{DownloadService.percent=old;prefs.edit().clear().commit();}
    }

    @Test public void cancelButtonDisconnectsTheInitialProbe() throws Exception {
        try (HeaderServer server = new HeaderServer();
             ActivityScenario<DownloadActivity> scenario = ActivityScenario.launch(DownloadActivity.class)) {
            AtomicReference<Downloader.Cancellation> cancellation = new AtomicReference<>();
            scenario.onActivity(a -> cancellation.set(start(a, server)));
            assertTrue(server.waiting.await(5, TimeUnit.SECONDS));
            scenario.onActivity(a -> ((Button) field(a, "cancel")).performClick());
            assertTrue(cancellation.get().isStopped());
            assertTrue("Cancel did not disconnect the pending HTTP response", server.disconnected.await(3, TimeUnit.SECONDS));
            scenario.onActivity(a -> {
                assertEquals(Boolean.FALSE, field(a, "probing"));
                assertNull(field(a, "probeCancellation"));
                assertTrue(((Button) field(a, "start")).isEnabled());
            });
        }
    }

    @Test public void recreationDisconnectsTheOldProbeAndDoesNotResumeItsCallback() throws Exception {
        try (HeaderServer server = new HeaderServer();
             ActivityScenario<DownloadActivity> scenario = ActivityScenario.launch(DownloadActivity.class)) {
            AtomicReference<Downloader.Cancellation> cancellation = new AtomicReference<>();
            scenario.onActivity(a -> cancellation.set(start(a, server)));
            assertTrue(server.waiting.await(5, TimeUnit.SECONDS));
            scenario.recreate();
            assertTrue(cancellation.get().isStopped());
            assertTrue("Recreation left the old probe connected", server.disconnected.await(3, TimeUnit.SECONDS));
            scenario.onActivity(a -> {
                assertEquals(server.url(), ((EditText) field(a, "url")).getText().toString());
                assertEquals(Boolean.FALSE, field(a, "probing"));
                assertNull(field(a, "probeCancellation"));
            });
        }
    }

    private static final class HeaderServer implements AutoCloseable {
        final ServerSocket listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        final CountDownLatch waiting = new CountDownLatch(1), disconnected = new CountDownLatch(1);
        final Thread worker;
        volatile Socket client;

        HeaderServer() throws IOException {
            worker = new Thread(() -> {
                try (Socket accepted = listener.accept()) {
                    client = accepted;
                    accepted.setSoTimeout(10000);
                    BufferedReader reader = new BufferedReader(new InputStreamReader(accepted.getInputStream(),
                            java.nio.charset.StandardCharsets.US_ASCII));
                    for (String line; (line = reader.readLine()) != null && !line.isEmpty(); ) { }
                    waiting.countDown();
                    // Deliberately send no response. A cancelled client closes the socket before the read timeout.
                    if (reader.read() == -1) disconnected.countDown();
                } catch (java.net.SocketException e) {
                    if (!listener.isClosed() && waiting.getCount() == 0) disconnected.countDown();
                } catch (IOException ignored) { }
            }, "held-probe-response");
            worker.setDaemon(true);
            worker.start();
        }

        String url() { return "http://127.0.0.1:" + listener.getLocalPort() + "/file.bin"; }

        @Override public void close() throws Exception {
            listener.close();
            if (client != null) client.close();
            worker.join(1000);
        }
    }
}
