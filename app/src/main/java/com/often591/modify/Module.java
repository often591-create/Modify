package com.often591.modify;

enum Module {
    CONVERT("文件转换", "影音、图片、PDF、表格数据、文本与压缩包"),
    INSTALL("安装与解压", "APK、ZIP、XAPK、APKS、APKM、批量与进度"),
    APPS("应用管理", "搜索、批次、权限、导出、缓存、后台限制"),
    PRELOADED("预装软件清单", "vivo、OPPO、小米常见预装：用途与停用风险"),
    MONITOR("系统监测", "实时更新耗电、CPU、内存、温度、进程与日志"),
    FILES("文件", "Android/data、obb、复制、重命名、删除"),
    RECYCLE("回收桶", "经 Modify 删除的文件：还原或永久删除"),
    CAPABILITIES("权限与能力", "普通应用权限与 Shizuku / ADB 权限"),
    TOOLS("屏幕与操作", "截图、录屏、点击与滑动"),
    PHOTO_GRADE("照片调色", "本地调色预设与 PNG 导出"),
    BLUETOOTH("蓝牙音频", "查看可用输出设备与音频能力"),
    ADB_HOST("ADB 主机", "用 USB 连接另一台手机并执行命令"),
    NETWORK("网络诊断", "查看连接与系统验证状态"),
    BUG_REPORT("错误报告", "离线汇总日志标记"),
    HISTORY("改动记录", "查看和一键还原");

    final String title, desc;
    Module(String title, String desc) { this.title = title; this.desc = desc; }
    String title(android.content.Context context) {
        if (this == PHOTO_GRADE) return context.getString(R.string.photo_title);
        if (this == NETWORK) return context.getString(R.string.net_title);
        if (this == BUG_REPORT) return context.getString(R.string.bug_title);
        if (this == BLUETOOTH) return context.getString(R.string.bt_title);
        if (this == ADB_HOST) return context.getString(R.string.ad_title);
        return title;
    }
    String description(android.content.Context context) {
        if (this == PHOTO_GRADE) return context.getString(R.string.photo_description);
        if (this == NETWORK) return context.getString(R.string.net_description);
        if (this == BUG_REPORT) return context.getString(R.string.bug_description);
        if (this == BLUETOOTH) return context.getString(R.string.bt_desc);
        if (this == ADB_HOST) return context.getString(R.string.ad_desc);
        return desc;
    }
    Class<?> screen() {
        switch (this) {
            case CONVERT: return ConvertActivity.class;
            case INSTALL: return InstallActivity.class;
            case APPS: return AppsActivity.class;
            case PRELOADED: return PreinstalledActivity.class;
            case PHOTO_GRADE: return PhotoGradeActivity.class;
            case BLUETOOTH: return BluetoothAudioActivity.class;
            case ADB_HOST: return AdbHostActivity.class;
            case NETWORK: return NetworkActivity.class;
            case BUG_REPORT: return BugReportActivity.class;
            case MONITOR: return MonitorActivity.class;
            case FILES: return FilesActivity.class;
            case RECYCLE: return RecycleActivity.class;
            case CAPABILITIES: return CapabilityActivity.class;
            case TOOLS: return ToolsActivity.class;
            default: return ModuleActivity.class;
        }
    }
}
