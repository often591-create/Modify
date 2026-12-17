package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.*;

public final class DiagnosticHistoryActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final int PAGE = 20;
    private static final String[] PREFIX = {"", DiagnosticRecord.PERM, DiagnosticRecord.OP,
            DiagnosticRecord.COMPONENT, DiagnosticRecord.META};
    private String pkg;
    private TextView header, body, count;
    private Button save, clear, reload, previous, next, copy, scope;
    private CheckBox changes;
    private EditText search;
    private int token, page, category;
    private int desiredPage;
    private static final class ViewState {
        String pkg,query;
        int category,page;
        boolean changes;
    }
    @Override public Object onRetainNonConfigurationInstance(){
        if(search==null)return null;
        ViewState state=new ViewState();
        state.pkg=pkg;state.category=category;state.page=desiredPage;
        state.query=search.getText().toString();state.changes=changes.isChecked();
        return state;
    }
    private DiagnosticRecord current, baseline;
    private boolean broken;
    private List<DiagnosticRecord.Line> lines = Collections.emptyList();
    private final List<DiagnosticRecord.Line> visible = new ArrayList<>();

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Appearance.wrap(base)); }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        pkg = getIntent().getStringExtra("package");
        if (!Guard.validPackage(pkg)) { finish(); return; }
        LinearLayout box = Ui.page(this);
        Desk.top(this, box, getString(R.string.audit_title), null);
        header = Ui.text(box, pkg, 14);
        header.setTextIsSelectable(true);
        reload = Ui.button(box, getString(R.string.appdiag_refresh), v -> read());
        save = Ui.button(box, getString(R.string.audit_save), v -> confirm(false));
        clear = Ui.button(box, getString(R.string.audit_clear), v -> confirm(true));
        Ui.text(box, getString(R.string.audit_note), 13);
        String[] labels = getResources().getStringArray(R.array.audit_groups);
        scope = Ui.button(box, labels[0], v -> new AlertDialog.Builder(this)
                .setItems(labels, (dialog, which) -> {
                    category = which;
                    scope.setText(labels[which]);
                    filter();
                }).show());
        changes = new CheckBox(this);
        changes.setText(R.string.audit_changes);
        changes.setTextColor(Desk.ink(this));
        box.addView(changes);
        search = new EditText(this);
        search.setTag("diagnostic.search");
        search.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(256)});
        search.setHint(R.string.audit_search);
        search.setSingleLine(true);
        search.setTextColor(Desk.ink(this));
        search.setHintTextColor(Ui.muted(this));
        box.addView(search);
        count = Ui.text(box, "", 14);
        LinearLayout nav = Desk.line(this, true);
        box.addView(nav);
        previous = Ui.button(nav, getString(R.string.appdiag_previous), v -> { page--; render(); });
        next = Ui.button(nav, getString(R.string.appdiag_next), v -> { page++; render(); });
        previous.setLayoutParams(Desk.flex());
        next.setLayoutParams(Desk.flex());
        copy = Ui.button(box, getString(R.string.audit_copy), v -> copyReport());
        body = Ui.text(box, "", 14);
        body.setTextIsSelectable(true);
        Object retained=getLastNonConfigurationInstance();
        if(retained instanceof ViewState){
            ViewState prior=(ViewState)retained;
            if(pkg.equals(prior.pkg)){
                category=prior.category;scope.setText(labels[category]);
                search.setText(prior.query);search.setSelection(search.length());
                changes.setChecked(prior.changes);desiredPage=prior.page;
            }
        }
        changes.setOnCheckedChangeListener((v, checked) -> filter());
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { filter(); }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (header != null) { Shell.connect(); read(); }
    }
    @Override protected void onPause() { token++; super.onPause(); }
    @Override protected void onDestroy() { worker.shutdownNow(); super.onDestroy(); }

    private void confirm(boolean remove) {
        final int generation = token;
        final DiagnosticRecord captured = current;
        new AlertDialog.Builder(this).setTitle(remove ? R.string.audit_clear : R.string.audit_save)
                .setMessage(pkg+"\n"+getString(remove ? R.string.audit_remove_note : R.string.audit_replace)
                        + (!remove && captured != null && !captured.opsComplete ? "\n"+getString(R.string.audit_ops) : ""))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    if (generation != token) return;
                    int id = ++token;
                    loading();
                    Context app = getApplicationContext();
                    worker.execute(() -> {
                        try {
                            if (remove) DiagnosticArchive.delete(app, pkg);
                            else {
                                AccessPolicy.Row owner = AccessStore.read(app, pkg);
                                if (captured == null || owner.first != captured.installed || owner.uid != captured.uid
                                        || !Long.toString(owner.updated).equals(captured.values.get("Build/lastUpdateTime")))
                                    throw new IllegalStateException();
                                DiagnosticArchive.save(app, captured);
                            }
                            runOnUiThread(() -> { if (id == token) read(); });
                        } catch (Exception error) {
                            runOnUiThread(() -> { if (id == token) failed(); });
                        }
                    });
                }).show();
    }

    private void loading() {
        current = baseline = null;
        lines = Collections.emptyList();
        header.setText(R.string.perm_6);
        reload.setEnabled(false);
        clear.setEnabled(false);
        save.setEnabled(false);
        changes.setEnabled(false);
        visible.clear();page=0;render();
    }
    private void failed() {
        header.setText(R.string.audit_failed);
        reload.setEnabled(true);
    }
    private void read() {
        int id = ++token;
        loading();
        Context app = getApplicationContext();
        Object session = ChangeLog.primaryUser() ? Shell.connectionIdentity() : null;
        worker.execute(() -> {
            try {
                AppDiagnostics.Snapshot snapshot = AppDiagnostics.read(app, pkg);
                DiagnosticRecord now = DiagnosticArchive.capture(app, session, snapshot);
                DiagnosticRecord saved = null;
                boolean damaged = false;
                try { saved = DiagnosticArchive.read(app, pkg); }
                catch (Exception invalid) { damaged = true; }
                final DiagnosticRecord old = saved;
                final boolean invalid = damaged;
                runOnUiThread(() -> {
                    if (id != token) return;
                    if (session != Shell.connectionIdentity()) now.opsComplete = false;
                    current = now;
                    baseline = old;
                    broken = invalid;
                    showRecord();
                });
            } catch (Exception unavailable) {
                runOnUiThread(() -> { if (id == token) failed(); });
            }
        });
    }

    private void showRecord() {
        boolean matched = current.matches(baseline);
        lines = current.compare(matched ? baseline : null);
        int changed = 0, uncertain = 0;
        for (DiagnosticRecord.Line line : lines) {
            if (line.changed()) changed++;
            if (line.uncertain) uncertain++;
        }
        DateFormat date = DateFormat.getDateTimeInstance();
        StringBuilder summary = new StringBuilder(pkg).append(" · UID ").append(current.uid)
                .append("\n").append(date.format(new Date(current.sampled)))
                .append("\nSHA-256 · ").append(current.signers.isEmpty() ? "?" : current.signers);
        if (broken) summary.append("\n").append(getString(R.string.audit_corrupt));
        else if (baseline == null) summary.append("\n").append(getString(R.string.audit_none));
        else {
            summary.append("\n").append(getString(R.string.audit_baseline)).append(" · ")
                    .append(date.format(new Date(baseline.sampled)));
            if (!matched) summary.append("\n").append(getString(R.string.audit_mismatch));
            else summary.append("\n").append(getString(R.string.audit_result, changed, uncertain));
        }
        if (!current.opsComplete || matched && !baseline.opsComplete)
            summary.append("\n").append(getString(R.string.audit_ops));
        if (!current.componentsComplete || matched && !baseline.componentsComplete)
            summary.append("\n").append(getString(R.string.audit_partial));
        header.setText(summary);
        reload.setEnabled(true);
        save.setEnabled(!current.signers.isEmpty());
        clear.setEnabled(baseline != null || broken);
        changes.setEnabled(matched);
        if (!matched) changes.setChecked(false);
        filter(desiredPage);
    }

    private void filter() {filter(0);}
    private void filter(int requestedPage) {
        desiredPage=requestedPage;
        visible.clear();
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        for (DiagnosticRecord.Line line : lines) {
            if (!line.key.startsWith(PREFIX[category]) || changes.isChecked() && !line.changed()) continue;
            if (query.isEmpty() || format(line).toLowerCase(Locale.ROOT).contains(query)) visible.add(line);
        }
        page = Math.min(requestedPage,Math.max(0,(visible.size()-1)/PAGE));
        render();
    }

    private String format(DiagnosticRecord.Line line) {
        String prefix = line.uncertain ? "? " : !line.changed() ? "" : line.before == null ? "+ " : line.after == null ? "− " : "Δ ";
        String now = line.after == null ? (line.uncertain ? "?" : "—") : line.after;
        String value = line.changed() ? (line.before == null ? "—" : line.before)+" → "+now : now;
        return prefix+line.key+"\n"+value+"\n\n";
    }

    private void render() {
        if(current!=null)desiredPage=page;
        int start = page*PAGE, end = Math.min(visible.size(), start+PAGE);
        previous.setEnabled(page > 0);
        next.setEnabled(end < visible.size());
        copy.setEnabled(!visible.isEmpty());
        count.setText(getString(R.string.appdiag_page, start == end ? 0 : start+1, end, visible.size()));
        StringBuilder out = new StringBuilder();
        for (int i = start; i < end; i++) out.append(format(visible.get(i)));
        body.setText(out.length() == 0 && current != null ? getString(R.string.audit_empty) : out.toString());
    }

    private void copyReport() {
        StringBuilder out = new StringBuilder(header.getText()).append("\n").append(scope.getText())
                .append(" · ").append(visible.size()).append("\n\n");
        for (DiagnosticRecord.Line line : visible) {
            String item = format(line);
            if (out.length()+item.length() > 90000) { out.append(getString(R.string.appdiag_clipped)); break; }
            out.append(item);
        }
        Desk.copyReport(this, getString(R.string.audit_title), out.toString());
    }
}
