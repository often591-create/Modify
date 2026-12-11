package com.often591.modify;

enum Module {
    INSTALL("安装 APK", "静默安装"),
    APPS("应用管理", "停用、启用、卸载、权限、后台限制"),
    TUNE("优化", "动画速度、分辨率、DPI"),
    MONITOR("监测", "耗电、CPU、内存、日志"),
    FILES("文件", "浏览 Android/data"),
    HISTORY("改动记录", "查看和一键还原");

    final String title, desc;
    Module(String title, String desc) { this.title = title; this.desc = desc; }
}
