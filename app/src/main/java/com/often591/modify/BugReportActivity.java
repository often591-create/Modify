package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Picks a bug report (ZIP or TXT, hundreds of MB are fine), unpacks only what the analysis needs into
 * the app's private cache and opens the result screen. Nothing leaves the phone.
 */
public final class BugReportActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final int PICK_REPORT = 73;
    /** Upper bound for everything unpacked from one report. */
    private static final long MAX_UNPACKED = 3L << 30;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Button pick, cancel;
    private TextView status;
    private ProgressBar bar;
    private Thread worker;
    private volatile boolean cancelled;
    private volatile long counted, total;
    private FeedbackPolicy.Category feedbackCategory = FeedbackPolicy.Category.GENERAL;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (worker == null) return;
            double mb = 1024d * 1024d;
            bar.setProgress(total > 0 ? (int) Math.min(1000, counted * 1000 / total) : 0);
            status.setText(total > 0
                    ? getString(R.string.bug_progress, counted / mb, total / mb)
                    : getString(R.string.bug_progress_unknown, counted / mb));
            handler.postDelayed(this, 200);
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle(R.string.bug_title);
        LinearLayout box = Ui.page(this);
        Ui.text(box, getString(R.string.bug_title), 24);
        Ui.text(box, getString(R.string.bug_privacy), 14);
        Ui.text(box, getString(R.string.bug_limit), 14);
        pick = Ui.button(box, getString(R.string.bug_pick), v -> {
            if (worker != null) return;
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain", "application/zip", "application/x-zip-compressed", "application/octet-stream"}), PICK_REPORT);
            } catch (RuntimeException unavailable) {
                feedbackCategory = FeedbackPolicy.Category.LOG_OPEN_FAILED;
                status.setText(R.string.bug_failed);
            }
        });
        cancel = Ui.button(box, getString(R.string.bug_cancel), v -> {
            if (worker == null) return;
            cancelled = true;
            worker.interrupt();
            cancel.setEnabled(false);
            status.setText(R.string.bug_cancelling);
        });
        cancel.setEnabled(false);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setVisibility(android.view.View.GONE);
        box.addView(bar);
        Ui.section(box, getString(R.string.bug_summary));
        status = Ui.text(box, getString(R.string.bug_empty), 15);
        Ui.button(box, getString(R.string.bug_last), v -> startActivity(new Intent(this, LogReportActivity.class).putExtra("reopen", true)));
        Ui.text(box, getString(R.string.bug_explanation), 14);
        Ui.section(box, getString(R.string.bug_howto_title));
        Ui.text(box, getString(R.string.bug_howto), 14);
        Ui.button(box, getString(R.string.feedback_title), v -> FeedbackDialog.show(this, feedbackCategory));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_REPORT || result != RESULT_OK || data == null || worker != null) return;
        final Uri uri = data.getData();
        if (uri == null || !"content".equals(uri.getScheme())) {
            feedbackCategory = FeedbackPolicy.Category.LOG_OPEN_FAILED;
            status.setText(R.string.bug_failed);
            return;
        }
        feedbackCategory = FeedbackPolicy.Category.GENERAL;
        cancelled = false;
        counted = 0;
        total = size(uri);
        pick.setEnabled(false);
        cancel.setEnabled(true);
        bar.setProgress(0);
        bar.setVisibility(android.view.View.VISIBLE);
        status.setText(R.string.bug_working);
        handler.post(ticker);
        worker = new Thread(() -> {
            String path = null;
            try {
                path = unpack(uri);
            } catch (Exception unavailable) {
                failReason = unavailable.getClass().getSimpleName();
                // Provider errors may contain file paths or report contents: do not display or log them.
            }
            final String done = path;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                worker = null;
                handler.removeCallbacks(ticker);
                bar.setVisibility(android.view.View.GONE);
                pick.setEnabled(true);
                cancel.setEnabled(false);
                if (cancelled) {
                    feedbackCategory = FeedbackPolicy.Category.LOG_CANCELLED;
                    status.setText(R.string.bug_cancelled);
                } else if (done == null) {
                    feedbackCategory = FeedbackPolicy.Category.LOG_READ_FAILED;
                    status.setText(getString(R.string.bug_failed) + "\n(" + (failReason == null ? "?" : failReason) + ")");
                } else {
                    feedbackCategory = FeedbackPolicy.Category.LOG_SUMMARY_READY;
                    status.setText(R.string.bug_opening);
                    startActivity(new Intent(this, LogReportActivity.class).putExtra("path", done));
                }
            });
        }, "modify-report-reader");
        worker.start();
    }

    private long size(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) return c.getLong(i);
            }
        } catch (RuntimeException ignored) { }
        return 0;
    }

    /** A counting wrapper so the progress bar knows how much of the picked file was read. */
    /** Short non-sensitive code (exception class or stage), shown so a failure can be told apart without leaking file contents. */
    private volatile String failReason;

    private final class Counting extends FilterInputStream {
        Counting(InputStream in) { super(in); }
        @Override public int read() throws IOException { int r = super.read(); if (r >= 0) counted++; return r; }
        @Override public int read(byte[] b, int off, int len) throws IOException { int r = super.read(b, off, len); if (r > 0) counted += r; return r; }
        @Override public long skip(long n) throws IOException { long r = super.skip(n); counted += r; return r; }
    }

    private boolean looksLikeZip(Uri uri) {
        try (InputStream s = getContentResolver().openInputStream(uri)) {
            byte[] b = new byte[4];
            return s != null && s.read(b) == 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4;
        } catch (IOException e) { return false; }
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    /** Returns the path the analysis engine expects, or null when the file could not be read. */
    private String unpack(Uri uri) throws IOException {
        failReason = null;
        File work = new File(getCacheDir(), "work");
        deleteTree(work);
        if (!work.mkdirs()) { failReason = "workdir"; return null; }
        if (looksLikeZip(uri)) {
            File dir = new File(work, "report");
            String root = dir.getCanonicalPath() + File.separator;
            long written = 0;
            try (InputStream raw = getContentResolver().openInputStream(uri)) {
                if (raw == null) { failReason = "noStream"; return null; }
                try (ZipInputStream zip = new ZipInputStream(new Counting(new java.io.BufferedInputStream(raw, 1 << 16)))) {
                    ZipEntry e;
                    byte[] buf = new byte[1 << 16];
                    while ((e = zip.getNextEntry()) != null) {
                        if (Thread.currentThread().isInterrupted()) return null;
                        String n = e.getName();
                        boolean want = (!n.contains("/") && n.endsWith(".txt"))
                                || ((n.startsWith("FS/mnt/rescue/") || n.startsWith("FS/cache/recovery/")
                                || n.startsWith("FS/data/anr/") || n.startsWith("FS/data/tombstones/")) && !n.endsWith(".pb"));
                        // Some phones put the report in a sub-folder (bugreports/bugreport-….txt): flatten it so the engine finds it.
                        boolean nested = !want && n.contains("/") && n.endsWith(".txt") && !n.startsWith("FS/");
                        File f = nested ? new File(dir, n.substring(n.lastIndexOf('/') + 1)) : new File(dir, n);
                        if (!(want || nested) || e.isDirectory() || !f.getCanonicalPath().startsWith(root)) continue;
                        File parent = f.getParentFile();
                        if (parent != null) parent.mkdirs();
                        try (OutputStream out = new java.io.FileOutputStream(f)) {
                            int r;
                            while ((r = zip.read(buf)) > 0) {
                                written += r;
                                if (written > MAX_UNPACKED || Thread.currentThread().isInterrupted()) { failReason = "tooLarge"; deleteTree(work); return null; }
                                out.write(buf, 0, r);
                            }
                        }
                    }
                }
            }
            if (written == 0) failReason = "zipNoTxt";
            return written == 0 ? null : new File(work, "report.zip").getPath();
        }
        File f = new File(work, "report.txt");
        try (InputStream raw = getContentResolver().openInputStream(uri)) {
            if (raw == null) { failReason = "noStream"; return null; }
            try (InputStream in = new Counting(raw); OutputStream out = new java.io.FileOutputStream(f)) {
                byte[] buf = new byte[1 << 16];
                int r;
                long written = 0;
                while ((r = in.read(buf)) > 0) {
                    written += r;
                    if (written > MAX_UNPACKED || Thread.currentThread().isInterrupted()) { failReason = "tooLarge"; deleteTree(work); return null; }
                    out.write(buf, 0, r);
                }
            }
        }
        if (f.length() == 0) failReason = "empty";
        return f.length() == 0 ? null : f.getPath();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(ticker);
        if (worker != null) worker.interrupt();
        super.onDestroy();
    }

    static String sizeText(long b) {
        if (b >= 1L << 20) return String.format(Locale.ROOT, "%.1f MB", b / 1048576d);
        if (b >= 1024) return String.format(Locale.ROOT, "%.0f KB", b / 1024d);
        return b + " B";
    }
}
