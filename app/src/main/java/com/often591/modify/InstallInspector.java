package com.often591.modify;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Collects device and installed-package facts for the pure {@link InstallCheck}. Never on the UI thread. */
final class InstallInspector {
    private InstallInspector() {}

    static InstallCheck.Candidate candidate(ArchiveReader.InstallSet set, int sdk) throws IOException {
        InstallCheck.Candidate out = new InstallCheck.Candidate();
        out.pkg = set.pkg; out.label = set.label; out.version = set.version;
        for (ArchiveReader.Part part : set.parts) {
            if (part.manifest.split.isEmpty()) { out.minSdk = part.manifest.minSdk; out.targetSdk = part.manifest.targetSdk; }
            out.parts.add(new InstallCheck.Part(part.manifest.split, part.file.length(), ApkFacts.read(part.file, sdk)));
        }
        for (ArchiveReader.Obb obb : set.obbs) { out.obbBytes += obb.file.length(); out.obbCount++; }
        return out;
    }

    @SuppressWarnings("deprecation")
    static InstallCheck.Installed installed(Context context, String pkg) {
        InstallCheck.Installed out = new InstallCheck.Installed();
        PackageManager pm = context.getPackageManager();
        int flags = PackageManager.MATCH_UNINSTALLED_PACKAGES
                | (Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
        PackageInfo info;
        try { info = pm.getPackageInfo(pkg, flags); }
        catch (PackageManager.NameNotFoundException absent) { return InstallCheck.Installed.absent(); }
        catch (RuntimeException failure) {
            out.present = true; out.queryFailure = "系统查询失败：" + failure.getClass().getSimpleName();
            out.signersUnknown = out.queryFailure; return out;
        }
        out.present = true;
        ApplicationInfo app = info.applicationInfo;
        out.installedForUser = app != null && (app.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
        out.versionName = info.versionName == null ? "" : info.versionName;
        try {
            if (Build.VERSION.SDK_INT >= 28) modern(info, out);
            else {
                out.version = info.versionCode & 0xffffffffL;
                out.current = hashes(info.signatures, true);
                out.multipleSigners = out.current.size() > 1;
            }
            out.signersKnown = !out.current.isEmpty();
            if (!out.signersKnown && out.signersUnknown.isEmpty()) out.signersUnknown = "系统返回的签名为空";
        } catch (RuntimeException failure) {
            out.signersKnown = false; out.signersUnknown = "读取失败：" + failure.getClass().getSimpleName();
        }
        return out;
    }

    @android.annotation.TargetApi(28)
    private static void modern(PackageInfo info, InstallCheck.Installed out) {
        out.version = info.getLongVersionCode();
        SigningInfo signing = info.signingInfo;
        if (signing == null) { out.signersUnknown = "系统没有返回签名信息"; return; }
        if (signing.hasMultipleSigners()) {
            out.multipleSigners = true; out.current = hashes(signing.getApkContentsSigners(), true);
        } else {
            List<String> history = hashes(signing.getSigningCertificateHistory(), false);
            if (history.isEmpty()) return;
            out.history = history;
            out.current = Collections.singletonList(history.get(history.size() - 1));
        }
    }

    /** History keeps Android's rotation order (oldest first); signer sets are sorted. */
    private static List<String> hashes(Signature[] signatures, boolean sort) {
        if (signatures == null) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        for (Signature signature : signatures) if (signature != null) out.add(ApkFacts.sha256(signature.toByteArray()));
        if (sort) Collections.sort(out);
        return out;
    }

    /** Bytes available to installs on /data; -1 when the system does not answer. */
    static long dataAvailable() {
        try { return new StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes(); }
        catch (RuntimeException unavailable) { return -1; }
    }

    static InstallCheck.Device device() { return new InstallCheck.Device(Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS); }
}

