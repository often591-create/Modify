package com.often591.modify;

enum Module {
    INSTALL("安装与解压", "APK、ZIP、XAPK、APKS、APKM、批量与进度"),
    APPS("应用管理", "搜索、批次、权限、导出、缓存、后台限制"),
    TUNE("优化", "动画、分辨率、DPI、刷新率与自动还原"),
    MONITOR("监测", "耗电、CPU、内存、日志"),
    FILES("文件", "Android/data、obb、复制、重命名、删除"),
    CAPABILITIES("权限与能力", "普通应用权限与 Shizuku / ADB 权限"),
    TOOLS("屏幕与操作", "截图、录屏、点击与滑动"),
    HISTORY("改动记录", "查看和一键还原");

    final String title, desc;
    Module(String title, String desc) { this.title = title; this.desc = desc; }
    Class<?> screen() {
        switch (this) {
            case INSTALL: return InstallActivity.class;
            case APPS: return AppsActivity.class;
            case TUNE: return TuningActivity.class;
            case MONITOR: return MonitorActivity.class;
            case FILES: return FilesActivity.class;
            case CAPABILITIES: return CapabilityActivity.class;
            case TOOLS: return ToolsActivity.class;
            default: return ModuleActivity.class;
        }
    }
}
