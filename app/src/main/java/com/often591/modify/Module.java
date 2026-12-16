package com.often591.modify;

enum Module {
    WORKBENCH(R.string.bench_title, R.string.bench_help),
    CONVERT(R.string.mod_convert_t, R.string.mod_convert_d),
    DOWNLOAD(R.string.desk_download, R.string.desk_download_desc),
    INSTALL(R.string.mod_install_t, R.string.mod_install_d),
    APPS(R.string.mod_apps_t, R.string.mod_apps_d),
    PRELOADED(R.string.mod_preloaded_t, R.string.mod_preloaded_d),
    MONITOR(R.string.mod_monitor_t, R.string.mod_monitor_d),
    FILES(R.string.mod_files_t, R.string.mod_files_d),
    RECYCLE(R.string.mod_recycle_t, R.string.mod_recycle_d),
    CAPABILITIES(R.string.mod_capabilities_t, R.string.mod_capabilities_d),
    PHOTO_GRADE(R.string.photo_title, R.string.photo_description),
    BLUETOOTH(R.string.bt_title, R.string.bt_desc),
    ADB_HOST(R.string.ad_title, R.string.ad_desc),
    NETWORK(R.string.mod_wifi_t, R.string.mod_wifi_d),
    BUG_REPORT(R.string.bug_title, R.string.bug_description),
    INTEGRITY(R.string.integrity_title, R.string.integrity_desc),
    TV_REMOTE(R.string.mod_tv_t, R.string.mod_tv_d),
    CLOCK(R.string.mod_clock_t, R.string.mod_clock_d),
    HISTORY(R.string.mod_history_t, R.string.mod_history_d);

    final int titleRes, descRes;
    Module(int titleRes, int descRes) { this.titleRes = titleRes; this.descRes = descRes; }
    String title(android.content.Context context) { return context.getString(titleRes); }
    String description(android.content.Context context) { return context.getString(descRes); }
    Class<?> screen() {
        switch (this) {
            case WORKBENCH: return WorkbenchActivity.class;
            case CONVERT: return ConvertActivity.class;
            case DOWNLOAD: return com.often591.modify.wifi.ui.DownloadActivity.class;
            case INSTALL: return InstallActivity.class;
            case APPS: return AppsActivity.class;
            case PRELOADED: return PreinstalledActivity.class;
            case PHOTO_GRADE: return PhotoGradeActivity.class;
            case BLUETOOTH: return BluetoothAudioActivity.class;
            case ADB_HOST: return AdbHostActivity.class;
            case NETWORK: return com.often591.modify.wifi.ui.MainActivity.class;
            case BUG_REPORT: return BugReportActivity.class;
            case MONITOR: return MonitorActivity.class;
            case FILES: return FilesActivity.class;
            case RECYCLE: return RecycleActivity.class;
            case INTEGRITY: return IntegrityActivity.class;
            case TV_REMOTE: return com.often591.modify.tv.MainActivity.class;
            case CLOCK: return ClockActivity.class;
            case CAPABILITIES: return CapabilityActivity.class;
            default: return ModuleActivity.class;
        }
    }
}
