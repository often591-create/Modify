package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Local draft, exact preview, then an explicit user-selected external action. */
final class FeedbackDialog {
    static void show(Activity host, FeedbackPolicy.Category category) {
        if (host.isFinishing() || host.isDestroyed()) return;
        EditText input = new EditText(host);
        input.setHint(R.string.feedback_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(3);
        input.setMaxLines(7);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(FeedbackPolicy.MAX_DESCRIPTION)});
        ScrollView scroll=new ScrollView(host);
        LinearLayout form=Desk.line(host,false);Desk.pad(form,16,6);scroll.addView(form);
        Ui.text(form,host.getString(R.string.feedback_privacy),14);
        form.addView(input);
        android.widget.CheckBox mask=new android.widget.CheckBox(host);
        mask.setText(R.string.feedback_mask);mask.setChecked(true);form.addView(mask);
        android.widget.CheckBox device=new android.widget.CheckBox(host);
        device.setText(R.string.feedback_include_device);device.setChecked(false);form.addView(device);
        Ui.text(form,host.getString(R.string.feedback_review_mask),13);
        AlertDialog dialog = new AlertDialog.Builder(host).setTitle(R.string.feedback_title)
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.feedback_preview, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String body = FeedbackPolicy.cleanDescription(input.getText().toString());
            if (body.isEmpty()) { input.setError(host.getString(R.string.feedback_required)); return; }
            String report = FeedbackPolicy.report(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
                    Build.VERSION.RELEASE, Build.VERSION.SDK_INT, device.isChecked()?Build.MANUFACTURER:null,
                    device.isChecked()?Build.MODEL:null, category, mask.isChecked()?FeedbackPolicy.masked(body):body);
            preview(host, report);
        }));
        // Keep the editable draft under the preview; cancel/back does not send anything.
        dialog.show();
    }

    private static void preview(Activity host, String report) {
        if (host.isFinishing() || host.isDestroyed()) return;
        ScrollView scroll = new ScrollView(host);
        LinearLayout content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(host, 16);
        content.setPadding(pad, pad, pad, pad);
        scroll.addView(content);
        Ui.text(content, host.getString(R.string.feedback_confirm), 14);
        TextView exact = Ui.text(content, report, 14);
        exact.setTextIsSelectable(true);
        Ui.button(content, host.getString(R.string.feedback_copy), v -> copy(host, report));
        Ui.button(content, host.getString(R.string.feedback_browser), v -> browser(host));
        Ui.button(content, host.getString(R.string.feedback_share), v -> share(host, report));
        new AlertDialog.Builder(host).setTitle(R.string.feedback_preview).setView(scroll)
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private static void copy(Activity host, String report) {
        try {
            ClipboardManager clipboard = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) throw new IllegalStateException();
            ClipData clip = ClipData.newPlainText("Modify feedback", report);
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
            clipboard.setPrimaryClip(clip);
            toast(host, R.string.feedback_copied);
        } catch (RuntimeException unavailable) { toast(host, R.string.feedback_unavailable); }
    }

    private static void browser(Activity host) {
        // Never include the draft in a URL (history, server logs, GET request).
        try {
            host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(FeedbackPolicy.ISSUE_URL))
                    .addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (RuntimeException unavailable) { toast(host, R.string.feedback_unavailable); }
    }

    private static void share(Activity host, String report) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, report);
            host.startActivity(Intent.createChooser(send, host.getString(R.string.feedback_share)));
        } catch (RuntimeException unavailable) { toast(host, R.string.feedback_unavailable); }
    }

    private static void toast(Activity host, int text) { Toast.makeText(host, text, Toast.LENGTH_LONG).show(); }
    private FeedbackDialog() {}
}
