package com.often591.modify;

import java.util.Locale;

/** Interprets package manager output without assuming exit code alone is success. */
final class InstallResult {
    static boolean confirmed(String output) {
        if (output == null) return false;
        boolean success = false;
        for (String line : output.split("\\r?\\n")) {
            String normalized = line.trim().toLowerCase(Locale.ROOT);
            if (normalized.startsWith("failure") || normalized.startsWith("error:") ||
                    normalized.startsWith("exception") || normalized.contains("install_failed_") ||
                    normalized.contains("securityexception")) return false;
            if (normalized.equals("success")) success = true;
        }
        return success;
    }

    static String hint(String output) {
        String text = output == null ? "" : output.toUpperCase(Locale.ROOT);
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
