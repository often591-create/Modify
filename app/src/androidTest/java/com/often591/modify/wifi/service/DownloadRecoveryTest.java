package com.often591.modify.wifi.service;

import static org.junit.Assert.*;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.GrantPermissionRule;
import com.often591.modify.wifi.core.Downloader;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Actual ContentResolver, preferences and Service attempt; HTTP is a controlled loopback server. */
@RunWith(AndroidJUnit4.class)
public class DownloadRecoveryTest {
    @Rule public final GrantPermissionRule notifications = GrantPermissionRule.grant(Build.VERSION.SDK_INT >= 33
            ? new String[]{Manifest.permission.POST_NOTIFICATIONS} : new String[0]);
    private Context context;
    private SharedPreferences state;

    @Before public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        assertFalse(DownloadService.running);
        state = DownloadService.state(context);
        assertTrue(state.edit().clear().commit());
        Notify.channels(context);
    }

    @After public void clearState() {
        state.edit().clear().commit();
        Notify.manager(context).cancel(Notify.ID_DOWNLOAD);
    }

    private DownloadService service() {
        DownloadService service = new DownloadService();
        service.attachBaseContext(context);
        return service;
    }

    private static String[] attempt(DownloadService service) throws Exception {
        Method method = DownloadService.class.getDeclaredMethod("download");
        method.setAccessible(true);
        return (String[]) method.invoke(service);
    }

    @Test public void failedDeletionRetainsOriginalTaskAndIgnoresAStaleRequest() throws Exception {
        String uri="content://nonexistent.modify.test/document/partial";
        assertTrue(state.edit().putString("uri",uri).putString("progress","1234").commit());
        DownloadService.discard(context,uri+"-old");
        assertFalse(DownloadService.removing);
        DownloadService.discard(context,uri);
        long until=SystemClock.elapsedRealtime()+5000;
        while(DownloadService.removing&&SystemClock.elapsedRealtime()<until)Thread.sleep(20);
        assertFalse(DownloadService.removing);
        assertEquals(uri,state.getString("uri",null));
        assertEquals("1234",state.getString("progress",null));
    }

    @Test public void failedHashInvalidatesSavedBytesAndTheNextAttemptDownloadsAgain() throws Exception {
        File file = File.createTempFile("download-hash-recovery", ".bin", context.getCacheDir());
        try (FileServer server = new FileServer(true)) {
            Files.write(file.toPath(), FileServer.DATA);
            String expected;
            try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
                expected = Downloader.sha256(in.getChannel(), FileServer.DATA.length);
            }
            Files.write(file.toPath(), "BBAA".getBytes(StandardCharsets.US_ASCII));
            state.edit().putString("url", server.url()).putString("uri", Uri.fromFile(file).toString())
                    .putString("name", "file.bin").putLong("size", FileServer.DATA.length)
                    .putString("tag", "\"v1\"").putString("resource", server.url())
                    .putString("progress", "4").putString("sha256", expected)
                    .putBoolean("metered", true).putInt("threads", 4).commit();
            DownloadService service = service();
            assertEquals("failed", attempt(service)[1]);
            assertTrue(state.getBoolean("restart", false));
            assertFalse(state.contains("progress"));
            assertFalse(state.contains("savedBytes"));
            assertFalse(state.contains("fullBlocks"));
            assertFalse(state.contains("blockCount"));
            assertEquals("The failed hash must be tested against the saved complete file", 1, server.requests.get());

            assertEquals("ok", attempt(service)[1]);
            assertFalse(state.getBoolean("restart", true));
            assertEquals(FileServer.DATA.length,state.getLong("savedBytes",-1));
            assertEquals(1,state.getInt("fullBlocks",-1));
            assertEquals(1,state.getInt("blockCount",-1));
            assertTrue("Retry must transfer again, not just rehash the same saved bytes", server.requests.get() >= 3);
            assertTrue("Expected SHA-256 permits signed redirect URLs whose token changes each time", server.redirects.get() >= 3);
            assertArrayEquals(FileServer.DATA, Files.readAllBytes(file.toPath()));
        } finally { assertTrue(file.delete()); }
    }

    @Test public void aMissingDestinationIsAFailureNotANetworkRecoveryRequest() throws Exception {
        try (FileServer server = new FileServer()) {
            File missing = new File(context.getCacheDir(), "missing-" + System.nanoTime() + "/file.bin");
            assertFalse(missing.getParentFile().exists());
            state.edit().putString("url", server.url()).putString("uri", Uri.fromFile(missing).toString())
                    .putBoolean("metered", true).commit();
            assertEquals("failed", attempt(service())[1]);
            assertEquals(1, server.requests.get());
            assertFalse(missing.exists());
        }
    }

    @Test public void expiredRecoveryWindowCannotRetryJustBecauseANetworkIsAvailable() throws Exception {
        Method method = DownloadService.class.getDeclaredMethod("waitForNetwork", long.class);
        method.setAccessible(true);
        long start = SystemClock.elapsedRealtime();
        assertEquals(Boolean.FALSE, method.invoke(service(), start - 1));
        assertTrue(SystemClock.elapsedRealtime() - start < 1000);
    }

    @Test public void transientProbeDoesNotOpenOrChangeTheDestination() throws Exception {
        File file = File.createTempFile("retry-probe", ".bin", context.getCacheDir());
        try (FileServer server = new FileServer()) {
            Files.write(file.toPath(), FileServer.DATA);
            state.edit().putString("url", server.url()).putString("uri", Uri.fromFile(file).toString())
                    .putBoolean("metered", true).commit();
            for (int code : new int[]{429,503,403}) {
                server.status = code;
                assertEquals(code == 403 ? "failed" : "network", attempt(service())[1]);
                assertArrayEquals(FileServer.DATA, Files.readAllBytes(file.toPath()));
            }
        } finally { assertTrue(file.delete()); }
    }

    @Test public void expiredPinnedLinkCanBeReprobedWithoutMixingBytes() throws Exception {
        File file = File.createTempFile("expired-download", ".bin", context.getCacheDir());
        try (FileServer server = new FileServer(true)) {
            state.edit().putString("url", server.url()).putString("uri", Uri.fromFile(file).toString())
                    .putString("name","test.bin").putBoolean("metered", true).putInt("threads",1).commit();
            server.expireFirst = true;
            DownloadService task = service();
            assertEquals("expired", attempt(task)[1]);
            assertEquals("ok", attempt(task)[1]);
            assertEquals(2, server.redirects.get());
            assertArrayEquals(FileServer.DATA, Files.readAllBytes(file.toPath()));
        } finally { assertTrue(file.delete()); }
    }

    private static final class FileServer implements AutoCloseable {
        volatile int status;
        volatile boolean expireFirst;
        static final byte[] DATA = "AAAA".getBytes(StandardCharsets.US_ASCII);
        final ServerSocket listener = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final AtomicInteger requests = new AtomicInteger();
        final AtomicInteger redirects = new AtomicInteger();
        final boolean rotateTokens;

        FileServer() throws IOException { this(false); }

        FileServer(boolean rotateTokens) throws IOException {
            this.rotateTokens = rotateTokens;
            Thread accept = new Thread(() -> {
                while (!listener.isClosed()) try {
                    Socket client = listener.accept();
                    serve(client);
                } catch (IOException e) { return; }
            });
            accept.setDaemon(true);
            accept.start();
        }

        String url() { return "http://127.0.0.1:" + listener.getLocalPort() + "/file.bin"; }

        private void serve(Socket socket) {
            try (Socket client = socket) {
                client.setSoTimeout(5000);
                BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
                String request = in.readLine();
                if (request == null) return;
                String range = null;
                for (String line; (line = in.readLine()) != null && !line.isEmpty(); )
                    if (line.regionMatches(true, 0, "Range:", 0, 6)) range = line.substring(6).trim();
                OutputStream out = client.getOutputStream();
                int failure = expireFirst && request.startsWith("GET /data?token=1 ") &&
                        !"bytes=0-0".equals(range) ? 403 : status;
                if (failure != 0) {
                    out.write(("HTTP/1.1 "+failure+" Error\r\nRetry-After: 3\r\nContent-Length: 0\r\n"
                            +"Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    return;
                }
                if (rotateTokens && request.startsWith("GET /file.bin ")) {
                    out.write(("HTTP/1.1 302 Found\r\nLocation: /data?token=" + redirects.incrementAndGet()
                            + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    return;
                }
                requests.incrementAndGet();
                int first = 0, last = DATA.length - 1;
                if (range != null) {
                    String[] ends = range.substring(6).split("-");
                    first = Integer.parseInt(ends[0]);
                    last = Math.min(last, Integer.parseInt(ends[1]));
                }
                out.write(("HTTP/1.1 " + (range == null ? "200 OK" : "206 Partial Content")
                        + "\r\nETag: \"v1\"\r\nContent-Type: application/octet-stream\r\nContent-Length: "
                        + (last - first + 1) + "\r\n" + (range == null ? "" : "Content-Range: bytes "
                        + first + "-" + last + "/" + DATA.length + "\r\n") + "Connection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                out.write(DATA, first, last - first + 1);
            } catch (IOException ignored) { }
        }

        @Override public void close() throws IOException { listener.close(); }
    }
}
