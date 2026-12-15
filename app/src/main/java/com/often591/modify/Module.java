package com.often591.modify;

enum Module {
    CONVERT(R.string.mod_convert_t, R.string.mod_convert_d),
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
    NETWORK(R.string.net_title, R.string.net_description),
    BUG_REPORT(R.string.bug_title, R.string.bug_description),
    EXTRA_DIM(R.string.dim_title, R.string.dim_desc),
    BRIGHTNESS(R.string.bri_title, R.string.bri_desc),
    INTEGRITY(R.string.integrity_title, R.string.integrity_desc),
    HISTORY(R.string.mod_history_t, R.string.mod_history_d);

    final int titleRes, descRes;
    Module(int titleRes, int descRes) { this.titleRes = titleRes; this.descRes = descRes; }
    String title(android.content.Context context) { return context.getString(titleRes); }
    String description(android.content.Context context) { return context.getString(descRes); }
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
            case EXTRA_DIM: return ExtraDimActivity.class;
            case BRIGHTNESS: return BrightnessActivity.class;
            case INTEGRITY: return IntegrityActivity.class;
            case CAPABILITIES: return CapabilityActivity.class;
            default: return ModuleActivity.class;
        }
    }
}
