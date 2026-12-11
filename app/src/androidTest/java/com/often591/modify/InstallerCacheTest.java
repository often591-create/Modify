package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.net.Uri;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Real private filesystem and preferences; no installer, Shizuku, or other app is modified. */
@RunWith(AndroidJUnit4.class)
public final class InstallerCacheTest {
    private interface Checked { void run() throws Exception; }
    private static void io(Checked action) throws Exception {
        CountDownLatch done = new CountDownLatch(1); AtomicReference<Throwable> error = new AtomicReference<>();
        Shell.background(() -> { try { action.run(); } catch (Throwable e) { error.set(e); } finally { done.countDown(); } });
        assertTrue("Installer IO queue timed out", done.await(15, TimeUnit.SECONDS));
        if (error.get() != null) throw new AssertionError("Installer IO failed", error.get());
    }
    private static final class Fixture extends ContextWrapper implements AutoCloseable {
        final File cache;
        final String preferences = "installer-lease-test-" + UUID.randomUUID();
        final List<Uri> revoked = new ArrayList<>();
        volatile boolean rejectCommits;
        Fixture() throws IOException {
            super(InstrumentationRegistry.getInstrumentation().getTargetContext());
            cache = new File(super.getCacheDir(), preferences);
            if (!new File(cache, "installer").mkdirs()) throw new IOException("Could not create test cache");
        }
        @Override public Context getApplicationContext() { return this; }
        @Override public File getCacheDir() { return cache; }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            SharedPreferences delegate = super.getSharedPreferences(preferences + "-" + name, mode);
            if (!rejectCommits) return delegate;
            return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),
                    new Class<?>[]{SharedPreferences.class}, (proxy, method, arguments) -> {
                        if (!"edit".equals(method.getName())) return method.invoke(delegate, arguments);
                        SharedPreferences.Editor editor = delegate.edit();
                        return Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),
                                new Class<?>[]{SharedPreferences.Editor.class}, (p, m, a) -> {
                                    if ("commit".equals(m.getName())) return false;
                                    Object result = m.invoke(editor, a); return result == editor ? p : result;
                                });
                    });
        }
        @Override public void revokeUriPermission(Uri uri, int flags) { revoked.add(uri); }
        File folder(char name) throws IOException {
            String directory = new String(new char[32]).replace('\0', name);
            File result = new File(new File(cache, "installer"), directory);
            if (!result.mkdir()) throw new IOException("Could not create test task");
            Files.write(new File(result, "source-0.apk").toPath(), new byte[]{1, 2, 3}); return result;
        }
        JSONObject lease(File directory, boolean open, int boot) throws Exception {
            return new JSONObject().put("id", UUID.randomUUID().toString()).put("external", true)
                    .put("package", "com.often591.modify.test.missing" + UUID.randomUUID().toString().replace("-", ""))
                    .put("state", "pending").put("expectedVersion", 1)
                    .put("sourcePath", "/" + directory.getName() + "/source-0.apk")
                    .put("externalOpen", open).put("bootCount", boot);
        }
        void write(JSONArray array) { assertTrue(getSharedPreferences("changes", MODE_PRIVATE).edit().putString("list", array.toString()).commit()); }
        @Override public void close() throws Exception {
            rejectCommits = false; getSharedPreferences("changes", MODE_PRIVATE).edit().clear().commit();
            Files.walkFileTree(cache.toPath(), new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file); return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
                    if (error != null) throw error; Files.deleteIfExists(directory); return FileVisitResult.CONTINUE;
                }
            });
        }
    }

    @Test public void freshOrphansAreRemovedButCurrentReadersAndOpenLeasesSurvive() throws Exception {
        try (Fixture f = new Fixture()) {
            File current = f.folder('a'), reader = f.folder('b'), external = f.folder('c');
            File orphan = f.folder('d'), closed = f.folder('e');
            f.write(new JSONArray().put(f.lease(external, true, InstallerCache.bootCount(f)))
                    .put(f.lease(closed, false, InstallerCache.bootCount(f))));
            io(() -> InstallerCache.cleanupOrphans(f, current, Collections.singletonList(reader)));
            assertTrue(current.exists()); assertTrue(reader.exists()); assertTrue(external.exists());
            assertFalse(orphan.exists()); assertFalse(closed.exists());
            io(() -> InstallerCache.cleanupOrphans(f, null, Collections.emptyList()));
            assertFalse(current.exists()); assertFalse(reader.exists()); assertTrue(external.exists());
        }
    }
    @Test public void confirmedRebootEndsKnownLeaseBeforeReclaimingItsSource() throws Exception {
        try (Fixture f = new Fixture()) {
            int boot = InstallerCache.bootCount(f); Assume.assumeTrue("Device does not expose a boot count", boot >= 0);
            File expired = f.folder('a'), sameBoot = f.folder('b'), unknownBoot = f.folder('c');
            f.write(new JSONArray().put(f.lease(expired, true, boot == 0 ? 1 : boot - 1))
                    .put(f.lease(sameBoot, true, boot)).put(f.lease(unknownBoot, true, -1)));
            io(() -> InstallerCache.cleanupOrphans(f, null, Collections.emptyList()));
            assertFalse(expired.exists()); assertTrue(sameBoot.exists()); assertTrue(unknownBoot.exists());
            JSONObject ended = ChangeLog.all(f).getJSONObject(0);
            assertFalse(ended.getBoolean("externalOpen")); assertEquals("uncertain", ended.getString("state"));
        }
    }
    @Test public void corruptUnsafeAndLegacyUnknownRecordsFailClosed() throws Exception {
        try (Fixture f = new Fixture()) {
            File orphan = f.folder('a');
            assertTrue(f.getSharedPreferences("changes", Context.MODE_PRIVATE).edit().putString("list", "broken").commit());
            io(() -> { try { InstallerCache.cleanupOrphans(f, null, Collections.emptyList()); fail("Corrupt journal accepted"); } catch (IOException expected) {} });
            assertTrue(orphan.exists());
            f.write(new JSONArray().put(new JSONObject().put("id", UUID.randomUUID().toString()).put("external", true).put("state", "pending")));
            io(() -> InstallerCache.cleanupOrphans(f, null, Collections.emptyList())); assertTrue(orphan.exists());
            JSONObject unsafe = f.lease(orphan, true, -1).put("sourcePath", "/../outside/source-0.apk");
            f.write(new JSONArray().put(unsafe));
            io(() -> { try { InstallerCache.cleanupOrphans(f, null, Collections.emptyList()); fail("Unsafe source accepted"); } catch (IOException expected) {} });
            assertTrue(orphan.exists());
        }
    }
    @Test public void cleanupUnlinksSymlinksWithoutVisitingTargetsAndRejectsLinkedRoot() throws Exception {
        try (Fixture f = new Fixture()) {
            File outside = new File(f.cache, "outside"); assertTrue(outside.mkdir());
            File sentinel = new File(outside, "keep"); Files.write(sentinel.toPath(), "keep".getBytes(StandardCharsets.UTF_8));
            File orphan = f.folder('a'); Files.createSymbolicLink(new File(orphan, "link").toPath(), outside.toPath());
            f.write(new JSONArray()); io(() -> InstallerCache.cleanupOrphans(f, null, Collections.emptyList()));
            assertFalse(orphan.exists()); assertEquals("keep", new String(Files.readAllBytes(sentinel.toPath()), StandardCharsets.UTF_8));
            File root = new File(f.cache, "installer"); assertTrue(root.delete()); Files.createSymbolicLink(root.toPath(), outside.toPath());
            io(() -> { try { InstallerCache.cleanupOrphans(f, null, Collections.emptyList()); fail("Linked root accepted"); } catch (IOException expected) {} });
            assertTrue(sentinel.exists());
        }
    }
    @Test public void failedVersionVerificationStillClosesOnlyTheReturnedLease() throws Exception {
        try (Fixture f = new Fixture()) {
            File old = f.folder('a'), otherWork = f.folder('b'); JSONObject lease = f.lease(old, true, -1);
            f.write(new JSONArray().put(lease));
            CountDownLatch done = new CountDownLatch(1); AtomicReference<Shell.Result> result = new AtomicReference<>();
            ChangeLog.externalResult(f, lease.getString("id"), Activity.RESULT_OK, value -> { result.set(value); done.countDown(); });
            assertTrue(done.await(15, TimeUnit.SECONDS)); assertNotNull(result.get()); assertFalse(result.get().ok);
            JSONObject ended = ChangeLog.all(f).getJSONObject(0);
            assertFalse(ended.getBoolean("externalOpen")); assertEquals("uncertain", ended.getString("state"));
            assertFalse(old.exists()); assertTrue(otherWork.exists()); assertEquals(1, f.revoked.size());
            assertEquals(lease.getString("sourcePath"), f.revoked.get(0).getEncodedPath());
            assertEquals(ApkShareProvider.authority(f), f.revoked.get(0).getAuthority());
        }
    }
    @Test public void failedLeaseCommitNeverRevokesOrDeletesSource() throws Exception {
        try (Fixture f = new Fixture()) {
            File old = f.folder('a'); JSONObject lease = f.lease(old, true, -1); f.write(new JSONArray().put(lease));
            f.rejectCommits = true;
            CountDownLatch done = new CountDownLatch(1); AtomicReference<Shell.Result> result = new AtomicReference<>();
            ChangeLog.externalResult(f, lease.getString("id"), Activity.RESULT_CANCELED, value -> { result.set(value); done.countDown(); });
            assertTrue(done.await(15, TimeUnit.SECONDS)); assertNotNull(result.get()); assertFalse(result.get().ok);
            assertTrue(ChangeLog.all(f).getJSONObject(0).getBoolean("externalOpen"));
            assertTrue(old.exists()); assertTrue(f.revoked.isEmpty());
        }
    }
    @Test public void canonicalPrivateCacheSourceCreatesARealProviderUri() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root = new File(context.getCacheDir().getCanonicalFile(), "installer");
        assertTrue(root.isDirectory() || root.mkdirs());
        File directory = new File(root, UUID.randomUUID().toString().replace("-", ""));
        assertTrue(directory.mkdir()); File source = new File(directory, "source-0.apk");
        try {
            Files.write(source.toPath(), new byte[]{1, 2, 3});
            Uri uri = ApkShareProvider.uri(context, source);
            assertEquals("content", uri.getScheme()); assertEquals(ApkShareProvider.authority(context), uri.getAuthority());
            assertEquals("/" + directory.getName() + "/source-0.apk", uri.getEncodedPath());
            assertEquals(source, ApkSharePath.resolve(context.getCacheDir(), uri.getEncodedPath()));
        } finally { Files.deleteIfExists(source.toPath()); Files.deleteIfExists(directory.toPath()); }
    }
}
