package com.often591.modify;

import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import java.io.File;
import java.io.IOException;
import java.util.List;

/** Constructs a user-visible system install request; never launches or silently grants anything. */
final class SystemInstallBridge {
    private SystemInstallBridge() {}
    static boolean canRequestInstalls(Context context) {
        try { return context != null && context.getPackageManager().canRequestPackageInstalls(); }
        catch (RuntimeException e) { return false; }
    }
    static Intent settingsIntent(Context context) {
        return new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:"+context.getPackageName()));
    }

    /** Invoke off the main thread, then journal the request before startActivityForResult. */
    static Intent create(Context context,File apk) throws IOException {
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IOException("请在后台校验 APK 后再打开系统安装器");
        if (context == null) throw new IOException("安装上下文已失效");
        if (android.os.Process.myUid()/100000 != 0) throw new IOException("当前版本仅支持主用户安装");
        if (!canRequestInstalls(context)) throw new IOException("请先允许 Modify 安装未知应用，然后回到安装页再次点击系统安装");
        Uri uri = ApkShareProvider.uri(context,apk);
        ApkManifest manifest = ApkManifest.read(apk);
        if (!manifest.split.isEmpty() || !manifest.configFor.isEmpty() || manifest.feature || !manifest.dependencies.isEmpty()
                || manifest.splitRequired || !manifest.requiredSplitTypes.isEmpty())
            throw new IOException("此 APK 需要其他分包，请使用 Shizuku 完整安装包方式");
        if (manifest.minSdk > Build.VERSION.SDK_INT) throw new IOException("此 APK 要求 Android API "+manifest.minSdk+"，当前系统不支持");
        PackageManager manager = context.getPackageManager();
        PackageInfo parsed;
        try { parsed=manager.getPackageArchiveInfo(apk.getAbsolutePath(),PackageManager.GET_META_DATA); }
        catch (RuntimeException e) { throw new IOException("系统无法解析 APK",e); }
        if (parsed == null || parsed.applicationInfo == null || !manifest.packageName.equals(parsed.packageName))
            throw new IOException("APK 包名校验失败，已阻止安装");
        if (parsed.applicationInfo.metaData != null && parsed.applicationInfo.metaData.getBoolean("com.android.vending.splits.required",false))
            throw new IOException("此 APK 声明需要分包，请选择完整安装包并使用 Shizuku");
        Intent intent = new Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri,ApkShareProvider.MIME)
                .putExtra(Intent.EXTRA_RETURN_RESULT,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .setClipData(ClipData.newRawUri("Modify APK",uri));
        // Pin a concrete system handler so Modify's own exported installer cannot recurse,
        // and an unrelated third-party installer never receives the private APK grant.
        List<ResolveInfo> candidates;
        ResolveInfo preferred;
        try {
            candidates=manager.queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY | PackageManager.MATCH_SYSTEM_ONLY);
            preferred=manager.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY | PackageManager.MATCH_SYSTEM_ONLY);
        }
        catch (RuntimeException e) { throw new IOException("无法查询系统安装器",e); }
        ComponentName chosen=null;
        if (candidates != null) for (ResolveInfo candidate : candidates) {
            if (candidate == null || candidate.activityInfo == null || candidate.activityInfo.applicationInfo == null
                    || !candidate.activityInfo.exported || !candidate.activityInfo.enabled || !candidate.activityInfo.applicationInfo.enabled
                    || candidate.activityInfo.packageName == null || candidate.activityInfo.name == null
                    || context.getPackageName().equals(candidate.activityInfo.packageName)) continue;
            if (candidate.activityInfo.permission != null && !candidate.activityInfo.permission.isEmpty()
                    && context.checkSelfPermission(candidate.activityInfo.permission) != PackageManager.PERMISSION_GRANTED) continue;
            ApplicationInfo application=candidate.activityInfo.applicationInfo;
            if ((application.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0) continue;
            ComponentName component=new ComponentName(candidate.activityInfo.packageName,candidate.activityInfo.name);
            if (chosen == null) chosen=component;
            if (preferred != null && preferred.activityInfo != null
                    && component.getPackageName().equals(preferred.activityInfo.packageName)
                    && component.getClassName().equals(preferred.activityInfo.name)) { chosen=component; break; }
        }
        if (chosen == null) throw new IOException("此系统没有可用的系统安装器，请使用 Shizuku 安装");
        return intent.setComponent(chosen);
    }
}
