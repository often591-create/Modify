package com.often591.modify;

import java.util.Locale;

/** Interprets package manager output without assuming exit code alone is success. */
final class InstallResult {
    static boolean confirmed(String output) {
        if (!BoundedCommandOutput.isComplete(output)) return false;
        boolean success = false;
        for (String line : output.split("\\r\\n|\\r|\\n")) {
            String normalized = line.trim().toLowerCase(Locale.ROOT);
            if (normalized.startsWith("failure") || normalized.startsWith("error:") ||
                    normalized.startsWith("exception") || normalized.startsWith("failed") ||
                    normalized.startsWith("permission denial") || normalized.contains("install_failed_") ||
                    normalized.contains("securityexception")) return false;
            if (normalized.equals("success")) success = true;
        }
        return success;
    }

    /** Readable cause first, then Android's own words; never hides the raw output. */
    static String reason(String output) {
        String raw = output == null || output.trim().isEmpty() ? "系统没有返回输出" : output.trim();
        if (raw.length() > 1500) raw = raw.substring(0, 1500) + "…";
        if (output != null && !BoundedCommandOutput.isComplete(output))
            return "安装输出不完整，结果待核对（系统输出：" + raw + "）";
        String text = raw.toUpperCase(Locale.ROOT), cause = null;
        if (text.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || text.contains("SIGNATURES DO NOT MATCH")) cause = "签名与已安装版本不一致";
        else if (text.contains("INSTALL_FAILED_VERSION_DOWNGRADE")) cause = "版本低于已安装版本";
        else if (text.contains("INSTALL_FAILED_DEPRECATED_SDK_VERSION")) cause = "应用的目标 Android 版本过旧，被系统拒绝";
        else if (text.contains("INSTALL_FAILED_OLDER_SDK")) cause = "本机 Android 版本低于应用要求";
        else if (text.contains("INSTALL_FAILED_NO_MATCHING_ABIS") || text.contains("INSTALL_FAILED_CPU_ABI_INCOMPATIBLE")) cause = "CPU 架构不兼容";
        else if (text.contains("INSTALL_FAILED_MISSING_SPLIT")) cause = "缺少必要的分包";
        else if (text.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE")) cause = "存储空间不足";
        else if (text.contains("INSTALL_FAILED_DUPLICATE_PERMISSION") || text.contains("INSTALL_FAILED_CONFLICTING_PROVIDER"))
            cause = "与已安装的其他应用声明了相同的权限或数据提供者";
        else if (text.contains("INSTALL_FAILED_SHARED_USER_INCOMPATIBLE")) cause = "共享用户 ID 与已安装应用冲突";
        else if (text.contains("INSTALL_FAILED_TEST_ONLY")) cause = "这是仅供测试的 APK";
        else if (text.contains("INSTALL_FAILED_MISSING_SHARED_LIBRARY")) cause = "本机缺少应用需要的系统共享库";
        else if (text.contains("INSTALL_FAILED_ABORTED") || text.contains("INSTALL_FAILED_USER_RESTRICTED")
                || text.contains("INSTALL_FAILED_VERIFICATION_FAILURE") || text.contains("SECURITYEXCEPTION")
                || text.contains("PERMISSION DENIAL")) cause = "系统、厂商安装策略或用户拒绝了安装";
        else if (text.contains("INSTALL_PARSE_FAILED_NO_CERTIFICATES") || text.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES"))
            cause = "APK 签名无效或分包签名不一致";
        else if (text.contains("INSTALL_PARSE_FAILED") || text.contains("INSTALL_FAILED_INVALID_APK")) cause = "APK 损坏或格式不正确";
        else if (text.contains("已取消") || text.contains("取消")) cause = "安装已取消";
        else if (text.contains("SHIZUKU") || text.contains("不确定") || text.contains("超时")) cause = "与 Shizuku 的连接中断或结果不确定";
        return cause == null ? raw : cause + "（系统输出：" + raw + "）";
    }

    /** Next step for a failure while reading, extracting or checking the selected files. */
    static String prepareHint(String message) {
        String text = message == null ? "" : message;
        if (text.contains("空间不足")) return "清理手机存储空间后重新选择文件。";
        if (text.contains("加密")) return "这是加密压缩包。请先用解压软件输入密码解出 APK，再交给 Modify。";
        if (text.contains("分卷") || text.contains("其他卷")) return "请把所有分卷合并或先用解压软件解出 APK。";
        if (text.contains("AAB")) return "AAB 不能直接安装，请向开发者索取 APK、APKS 或 XAPK。";
        if (text.contains("缺少基础 APK") || text.contains("缺少依赖分包") || text.contains("缺少必要分包") || text.contains("要求分包")
                || text.contains("所属模块") || text.contains("APK 文件缺失"))
            return "安装包不完整。请重新下载完整的 APKS、XAPK、APKM 或包含全部分包的压缩包，不要只选择其中一个 APK。";
        if (text.contains("不同版本") || text.contains("重复的基础包")) return "同一应用混入了不同版本或重复分包，请只保留同一版本的一套安装包。";
        if (text.contains("CRC") || text.contains("损坏") || text.contains("不完整") || text.contains("截断") || text.contains("提前结束"))
            return "文件可能下载不完整或已损坏，请重新下载后再试。";
        if (text.contains("APEX") || text.contains("源码") || text.contains("不是支持的") || text.contains("不是有效"))
            return "这个文件不是 Android 安装包。请确认下载的是 APK 或含 APK 的压缩包。";
        if (text.contains("上限") || text.contains("过大") || text.contains("过多") || text.contains("压缩比"))
            return "文件超出 Modify 的安全处理上限。请先在电脑上解出需要的 APK，再单独选择。";
        if (text.contains("没有返回") || text.contains("提供者")) return "来源 App 没有正常提供文件。请先把文件保存到本机，再从文件管理器打开。";
        return "复制下方结果信息用于排查；不要反复重试同一文件。";
    }

    static String hint(String output) {
        if (output != null && !BoundedCommandOutput.isComplete(output))
            return "安装结果未确认；请先检查目标应用是否已安装，不要自动重试。";
        String text = output == null ? "" : output.toUpperCase(Locale.ROOT);
        if (text.contains("INSTALL_FAILED_DEPRECATED_SDK_VERSION"))
            return "此应用版本过旧，当前 Android 不允许安装。请向开发者获取较新版本的安装包。";
        if (text.contains("INSTALL_FAILED_DUPLICATE_PERMISSION") || text.contains("INSTALL_FAILED_CONFLICTING_PROVIDER"))
            return "先确认是否装有同一应用的其他版本（例如不同包名的旧版），再决定是否卸载冲突的应用。";
        if (text.contains("INSTALL_FAILED_TEST_ONLY"))
            return "测试版 APK 需要开发者提供正式版本；Modify 不会使用测试安装参数绕过限制。";
        if (text.contains("INSTALL_FAILED_MISSING_SHARED_LIBRARY"))
            return "此应用依赖本机没有的系统组件，通常只能在特定机型上安装。";
        if (text.contains("INSTALL_PARSE_FAILED_NO_CERTIFICATES") || text.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES"))
            return "APK 签名无效或分包来自不同签名。请重新下载同一来源、同一版本的完整安装包。";
        if (text.contains("INSTALL_FAILED_ABORTED"))
            return "安装被中止。部分 vivo、OPPO、红米机型需要在开发者选项中开启“USB 安装”或在系统弹窗中允许后再试。";
        if (text.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || text.contains("SIGNATURES DO NOT MATCH"))
            return "签名不一致：请使用与已安装应用相同签名的 APK。不要直接卸载，以免数据丢失。";
        if (text.contains("INSTALL_FAILED_VERSION_DOWNGRADE"))
            return "版本低于已安装版本，请选择同签名的较新 APK。";
        if (text.contains("INSTALL_FAILED_USER_RESTRICTED") || text.contains("INSTALL_FAILED_VERIFICATION_FAILURE")
                || text.contains("SECURITYEXCEPTION") || text.contains("PERMISSION DENIAL"))
            return "系统或厂商拒绝安装，请检查手机的安装权限、USB 安装选项及设备管理限制。";
        if (text.contains("INSTALL_FAILED_MISSING_SPLIT"))
            return "缺少必要的拆分 APK。请重新选择含基础包与完整分包的 ZIP、APKS、XAPK 或 APKM。";
        if (text.contains("INSTALL_FAILED_NO_MATCHING_ABIS"))
            return "APK 的 CPU 架构与当前设备不兼容。";
        if (text.contains("INSTALL_FAILED_OLDER_SDK") || text.contains("INSTALL_FAILED_DEPRECATED_SDK_VERSION"))
            return "APK 与当前 Android 版本不兼容。";
        if (text.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE"))
            return "存储空间不足。";
        if (text.contains("INSTALL_PARSE_FAILED") || text.contains("INSTALL_FAILED_INVALID_APK"))
            return "APK 损坏、格式不正确或签名无效。";
        if (text.contains("超时") || text.contains("不确定") || text.contains("SHIZUKU"))
            return "请先检查目标应用是否已安装以及 Shizuku 状态，再决定是否手动重试。";
        return "请复制上方完整错误信息用于排查；不要反复自动重试。";
    }
}
