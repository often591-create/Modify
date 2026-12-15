package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Declared permission inventory plus reversible primary-user runtime grants. */
public final class PermissionsActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final class Entry {
        final String name, label, detail, reason;
        final boolean granted;
        Entry(String name, String label, String detail, boolean granted, String reason) {
            this.name = name; this.label = label; this.detail = detail;
            this.granted = granted; this.reason = reason;
        }
    }
    private String pkg;
    private LinearLayout list;
    private TextView status;
    private boolean busy, previouslyReady;
    private int generation;
    private final Runnable shellChanged = () -> {
        Shell.connect();
        if (isDestroyed() || isFinishing()) return;
        boolean now = Shell.ready();
        if (now != previouslyReady) { previouslyReady = now; if (!busy) load(); }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        pkg = getIntent().getStringExtra("package");
        if (!Guard.validPackage(pkg)) { finish(); return; }
        setTitle(S.get(R.string.perm_0));
        LinearLayout box = Ui.page(this);
        Ui.text(box, S.get(R.string.perm_0), 22);
        Ui.text(box, S.get(R.string.perm_1, pkg), 14);
        status = Ui.text(box, S.get(R.string.perm_2), 14);
        Ui.button(box, S.get(R.string.perm_3), v -> openSettings());
        Ui.button(box, S.get(R.string.perm_4), v -> { if (!busy) load(); });
        list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); box.addView(list);
    }
    @Override protected void onResume() {
        super.onResume(); Shell.listen(shellChanged); Shell.connect();
        previouslyReady = Shell.ready(); if (!busy) load();
    }
    @Override protected void onPause() { Shell.unlisten(shellChanged); super.onPause(); }
    @Override protected void onDestroy() { generation++; super.onDestroy(); }

    private void openSettings() {
        try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))); }
        catch (RuntimeException e) { status.setText(S.get(R.string.perm_5, e.getMessage())); }
    }
    private void load() {
        final int token = ++generation;
        status.setText(S.get(R.string.perm_6));
        final android.content.Context app = getApplicationContext();
        Shell.background(() -> {
            List<Entry> entries = new ArrayList<>();
            String message;
            try {
                PackageManager pm = app.getPackageManager();
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
                String protection = Guard.protectionReason(app, pkg);
                boolean ready = Shell.ready();
                Shell.Result dump = ready ? Shell.runNow("dumpsys", "package", pkg)
                        : new Shell.Result(false, S.get(R.string.perm_7));
                if (info.requestedPermissions != null) for (int i = 0; i < info.requestedPermissions.length; i++) {
                    String name = info.requestedPermissions[i];
                    boolean granted = info.requestedPermissionsFlags != null && i < info.requestedPermissionsFlags.length
                            && (info.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
                    String label = name, detail = "", reason = null;
                    try {
                        PermissionInfo permission = pm.getPermissionInfo(name, 0);
                        CharSequence title = permission.loadLabel(pm), description = permission.loadDescription(pm);
                        if (title != null) label = title.toString();
                        if (description != null) detail = description.toString();
                        int type = permission.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE;
                        if (type != PermissionInfo.PROTECTION_DANGEROUS)
                            reason = type == PermissionInfo.PROTECTION_NORMAL ? S.get(R.string.perm_8)
                                    : S.get(R.string.perm_9);
                        else if (info.applicationInfo == null || info.applicationInfo.targetSdkVersion < 23)
                            reason = S.get(R.string.perm_10);
                        else if (protection != null) reason = protection;
                        else if (!ChangeLog.primaryUser()) reason = S.get(R.string.perm_11);
                        else if (!ready || !dump.ok) reason = S.get(R.string.perm_12);
                        else {
                            AppPermissionPolicy.State state = AppPermissionPolicy.parse(dump.output, pkg, name);
                            if (state.granted != granted) reason = S.get(R.string.perm_13);
                            else reason = state.blockedReason();
                        }
                    } catch (PackageManager.NameNotFoundException e) { reason = S.get(R.string.perm_14); }
                    catch (RuntimeException e) { reason = e.getMessage() == null ? S.get(R.string.perm_15) : e.getMessage(); }
                    entries.add(new Entry(name, label, detail, granted, reason));
                }
                entries.sort((a,b) -> {
                    int c = Boolean.compare(a.reason != null, b.reason != null);
                    return c != 0 ? c : a.name.compareTo(b.name);
                });
                message = entries.isEmpty() ? S.get(R.string.perm_16) : S.get(R.string.perm_17, entries.size());
                if (!ready) message += S.get(R.string.perm_18);
            } catch (Exception e) { message = S.get(R.string.perm_19, e.getMessage()); }
            final String done = message;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != generation) return;
                status.setText(done); list.removeAllViews();
                for (Entry entry : entries) {
                    Ui.text(list, entry.label + " · " + (entry.granted ? S.get(R.string.perm_20) : S.get(R.string.perm_21)) + "\n" + entry.name, 16);
                    if (!entry.detail.isEmpty()) Ui.text(list, entry.detail, 13);
                    if (entry.reason != null) Ui.text(list, entry.reason, 13);
                    else Ui.button(list, entry.granted ? S.get(R.string.perm_22) : S.get(R.string.perm_23), v -> confirm(entry));
                }
            });
        });
    }
    private void confirm(Entry entry) {
        if (busy) return;
        if (!Shell.ready()) { status.setText(S.get(R.string.perm_24)); return; }
        new AlertDialog.Builder(this).setTitle(entry.granted ? S.get(R.string.perm_25) : S.get(R.string.perm_26))
                .setMessage(entry.label + "\n" + entry.name + "\n" + (entry.granted
                        ? S.get(R.string.perm_27)
                        : S.get(R.string.perm_28)))
                .setNegativeButton(S.get(R.string.perm_29), null)
                .setPositiveButton(S.get(R.string.perm_30), (d,w) -> apply(entry)).show();
    }
    private void apply(Entry entry) {
        if (busy) return;
        busy = true; list.setEnabled(false);
        status.setText(S.get(R.string.perm_31, (entry.granted ? S.get(R.string.perm_32) : S.get(R.string.perm_33))));
        final android.content.Context app = getApplicationContext();
        final boolean desired = !entry.granted;
        ChangeLog.apply(app, (desired ? S.get(R.string.perm_34) : S.get(R.string.perm_35)) + entry.name, pkg, () -> {
            PackageManager pm = app.getPackageManager();
            PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
            PermissionInfo permission = pm.getPermissionInfo(entry.name, 0);
            if (!AppCommandPolicy.validPermission(entry.name)
                    || info.requestedPermissions == null || !Arrays.asList(info.requestedPermissions).contains(entry.name)
                    || (permission.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) != PermissionInfo.PROTECTION_DANGEROUS
                    || info.applicationInfo == null || info.applicationInfo.targetSdkVersion < 23)
                throw new IllegalStateException(S.get(R.string.perm_36));
            String[] peers = pm.getPackagesForUid(info.applicationInfo.uid);
            if (peers == null || peers.length == 0 || peers.length > 8 || !Arrays.asList(peers).contains(pkg))
                throw new IllegalStateException(S.get(R.string.perm_37));
            for (String peer : peers) if (!Guard.validPackage(peer))
                throw new IllegalStateException(S.get(R.string.perm_38));
            boolean current = pm.checkPermission(entry.name, pkg) == PackageManager.PERMISSION_GRANTED;
            if (current != entry.granted) throw new IllegalStateException(S.get(R.string.perm_39));
            Shell.Result dump = Shell.runNow("dumpsys", "package", pkg);
            if (!dump.ok) throw new IllegalStateException(S.get(R.string.perm_40, dump.output));
            AppPermissionPolicy.State state = AppPermissionPolicy.parse(dump.output, pkg, entry.name);
            if (state.granted != current) throw new IllegalStateException(S.get(R.string.perm_41));
            String blocked = state.blockedReason();
            if (blocked != null) throw new IllegalStateException(blocked);
            return new ChangeLog.Plan(() -> {
                Shell.Result result = Shell.runNow("pm", desired ? "grant" : "revoke", "--user", "0", pkg, entry.name);
                if (!result.ok) return new Shell.Result(false, AppCommandPolicy.permissionFailure(result.output));
                boolean actual = pm.checkPermission(entry.name, pkg) == PackageManager.PERMISSION_GRANTED;
                return actual == desired ? new Shell.Result(true, desired ? S.get(R.string.perm_42) : S.get(R.string.perm_43))
                        : new Shell.Result(false, S.get(R.string.perm_44, result.output));
            }, new String[]{"pm", current ? "grant" : "revoke", "--user", "0", pkg, entry.name}).withTargets(peers);
        }, result -> {
            busy = false;
            if (isDestroyed() || isFinishing()) return;
            list.setEnabled(true);
            new AlertDialog.Builder(this).setTitle(result.ok ? S.get(R.string.perm_45) : S.get(R.string.perm_46))
                    .setMessage(result.output).setPositiveButton(S.get(R.string.perm_47), null).show();
            load();
        });
    }
}
