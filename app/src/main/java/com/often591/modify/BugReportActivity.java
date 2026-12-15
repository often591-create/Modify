package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.InputStream;

/** User-selected TXT or ZIP; no shell access, storage permission, raw output or saved results. */
public final class BugReportActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final int PICK_REPORT = 73;
    private Button pick, cancel;
    private TextView status;
    private Thread worker;
    private boolean cancelled;
    private FeedbackPolicy.Category feedbackCategory = FeedbackPolicy.Category.GENERAL;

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
        Ui.section(box, getString(R.string.bug_summary));
        status = Ui.text(box, getString(R.string.bug_empty), 15);
        Ui.text(box, getString(R.string.bug_explanation), 14);
        Ui.button(box, getString(R.string.feedback_title), v -> FeedbackDialog.show(this, feedbackCategory));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_REPORT || result != RESULT_OK || data == null || worker != null) return;
        Uri uri = data.getData();
        if (uri == null || !"content".equals(uri.getScheme())) {
            feedbackCategory = FeedbackPolicy.Category.LOG_OPEN_FAILED;
            status.setText(R.string.bug_failed); return;
        }
        feedbackCategory = FeedbackPolicy.Category.GENERAL;
        cancelled = false;
        pick.setEnabled(false);
        cancel.setEnabled(true);
        status.setText(R.string.bug_working);
        worker = new Thread(() -> {
            BugReportPolicy.Summary summary = null;
            try (InputStream source = getContentResolver().openInputStream(uri)) {
                if (source != null) {
                    try (InputStream input = BugReportZipInput.open(source)) {
                        summary = BugReportPolicy.analyze(input);
                    }
                }
            } catch (Exception unavailable) {
                // Provider errors may contain file paths or report contents: do not display or log them.
            }
            BugReportPolicy.Summary done = summary;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                worker = null;
                pick.setEnabled(true);
                cancel.setEnabled(false);
                if (cancelled) {
                    feedbackCategory = FeedbackPolicy.Category.LOG_CANCELLED;
                    status.setText(R.string.bug_cancelled);
                } else if (done == null) {
                    feedbackCategory = FeedbackPolicy.Category.LOG_READ_FAILED;
                    status.setText(R.string.bug_failed);
                } else {
                    feedbackCategory = FeedbackPolicy.Category.LOG_SUMMARY_READY;
                    render(done);
                }
            });
        }, "modify-report-reader");
        worker.start();
    }

    private void render(BugReportPolicy.Summary s) {
        status.setText(getString(R.string.bug_counts, s.anr, s.crash, s.fatal, s.lowMemory, s.kill)
                + "\n\n" + getString(R.string.bug_read, s.bytes, s.lines, s.skipped)
                + (s.truncated ? "\n" + getString(R.string.bug_truncated) : "")
                + (s.lines == 0 ? "\n" + getString(R.string.bug_empty) : ""));
    }

    @Override protected void onDestroy() {
        if (worker != null) worker.interrupt();
        super.onDestroy();
    }
}
