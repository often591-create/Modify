package com.often591.modify

import android.content.Context

/** Enum positions are persisted by existing guide resources. Display order is independent. */
internal enum class Module(
    @JvmField val titleRes: Int, @JvmField val descRes: Int,
    private val target: Class<*>, @JvmField val icon: Int, @JvmField val title: Int,
    @JvmField val note: Int, @JvmField val light: Int, @JvmField val color: Int,
    @JvmField val deep: Int, @JvmField val advanced: Boolean, private val aliases: String
) {
    WORKBENCH(R.string.bench_title, R.string.bench_help, WorkbenchActivity::class.java,
        R.drawable.desk_workbench, R.string.bench_title, R.string.bench_sub, 0xff708dff.toInt(),0xff563be3.toInt(),0xff3921a9.toInt(), false, "duplicates deduplicate duplicates batch workbench zip pdf sha256 sha512 檔案 文件 查重 重複 重复 去重 工作台 批次 批量"),
    CONVERT(R.string.mod_convert_t, R.string.mod_convert_d, ConvertActivity::class.java,
        R.drawable.desk_convert, R.string.desk_convert, R.string.desk_convert_d, 0xff21ccc2.toInt(),0xff00a28f.toInt(),0xff00675f.toInt(), false, "converter pdf word excel ppt docx xlsx pptx json csv mp3 mp4 wav m4a jpg png 轉檔 转档 文件转换 格式 压缩包 壓縮檔"),
    DOWNLOAD(R.string.desk_download, R.string.desk_download_desc, com.often591.modify.wifi.ui.DownloadActivity::class.java,
        R.drawable.desk_download, R.string.desk_download, R.string.desk_download_d, 0xff41c1fa.toInt(),0xff097de1.toInt(),0xff144abe.toInt(), false, "http https download link sha256 下載 下载 直链 续传 續傳"),
    INSTALL(R.string.mod_install_t, R.string.mod_install_d, InstallActivity::class.java,
        R.drawable.desk_install, R.string.desk_install, R.string.desk_install_d, 0xff419eff.toInt(),0xff2366f5.toInt(),0xff2237c6.toInt(), false, "apk xapk apks apkm zip rar 解压 解壓 安装 安裝 installer package android"),
    APPS(R.string.mod_apps_t, R.string.mod_apps_d, AppsActivity::class.java,
        R.drawable.desk_apps, R.string.desk_apps, R.string.desk_apps_d, 0xff5fb7ff.toInt(),0xff366ffe.toInt(),0xff3034bd.toInt(), true, "app 包名 管理 卸载 解除安裝 停用 权限 權限 冻结 凍結 shizuku"),
    PRELOADED(R.string.mod_preloaded_t, R.string.mod_preloaded_d, PreinstalledActivity::class.java,
        R.drawable.desk_preloaded, R.string.desk_preloaded, R.string.desk_preloaded_d, 0xffffa85d.toInt(),0xffe67532.toInt(),0xffb5431f.toInt(), true, "预装 預載 vivo oppo miui redmi xiaomi"),
    MONITOR(R.string.mod_monitor_t, R.string.mod_monitor_d, MonitorActivity::class.java,
        R.drawable.desk_monitor, R.string.desk_monitor, R.string.desk_monitor_d, 0xff4ce4ac.toInt(),0xff069f8f.toInt(),0xff00617a.toInt(), true, "监测 監測 监控 cpu 温度 溫度 内存 記憶體 battery 电池 電池 ram"),
    FILES(R.string.mod_files_t, R.string.mod_files_d, FilesActivity::class.java,
        R.drawable.desk_files, R.string.desk_files, R.string.desk_files_d, 0xffffc646.toInt(),0xfff39722.toInt(),0xffb95c09.toInt(), true, "文件 檔案 obb data 目录 目錄"),
    RECYCLE(R.string.mod_recycle_t, R.string.mod_recycle_d, RecycleActivity::class.java,
        R.drawable.desk_recycle, R.string.desk_recycle, R.string.desk_recycle_d, 0xff69d293.toInt(),0xff16a56e.toInt(),0xff006258.toInt(), true, "trash 回收站 回收筒 恢复 還原"),
    CAPABILITIES(R.string.mod_capabilities_t, R.string.mod_capabilities_d, CapabilityActivity::class.java,
        R.drawable.desk_capabilities, R.string.desk_capabilities, R.string.desk_capabilities_d, 0xff3dbeee.toInt(),0xff167acc.toInt(),0xff193f9e.toInt(), true, "权限 權限 adb shizuku permission 相机 相機 定位 通知 麦克风 麥克風 访问 存取 收回 appops privacy audit camera microphone overlay 悬浮窗 懸浮窗 使用情况 使用情形 特殊权限 特殊權限"),
    PHOTO_GRADE(R.string.photo_title, R.string.photo_description, PhotoGradeActivity::class.java,
        R.drawable.desk_photo_grade, R.string.desk_photo_grade, R.string.desk_photo_grade_d, 0xffffad65.toInt(),0xfff35c78.toInt(),0xffa52ba2.toInt(), false, "photo filter 色彩 滤镜 濾鏡 調色 调色"),
    BLUETOOTH(R.string.bt_title, R.string.bt_desc, BluetoothAudioActivity::class.java,
        R.drawable.desk_bluetooth, R.string.desk_bluetooth, R.string.desk_bluetooth_d, 0xff56aeff.toInt(),0xff2869f2.toInt(),0xff183fbd.toInt(), false, "蓝牙 藍牙 ldac aac 音频 音訊 codec"),
    ADB_HOST(R.string.ad_title, R.string.ad_desc, AdbHostActivity::class.java,
        R.drawable.desk_adb_host, R.string.desk_adb_host, R.string.desk_adb_host_d, 0xff909bff.toInt(),0xff504cbf.toInt(),0xff282a78.toInt(), true, "无线 無線 usb adb 调试 偵錯"),
    NETWORK(R.string.mod_wifi_t, R.string.mod_wifi_d, com.often591.modify.wifi.ui.MainActivity::class.java,
        R.drawable.desk_network, R.string.desk_network, R.string.desk_network_d, 0xff35dae1.toInt(),0xff008fb1.toInt(),0xff105396.toInt(), false, "wifi speed ping 网络 網路 测速 測速 网速 網速 信号 訊號"),
    BUG_REPORT(R.string.bug_title, R.string.bug_description, BugReportActivity::class.java,
        R.drawable.desk_bug_report, R.string.desk_bug_report, R.string.desk_bug_report_d, 0xffffb047.toInt(),0xffe66836.toInt(),0xffb73329.toInt(), false, "logcat zip txt log dumpstate bugreport anr crash tombstone 日志 日誌 報告 記錄 故障 解壓 解压 資料夾 文件夹"),
    INTEGRITY(R.string.integrity_title, R.string.integrity_desc, IntegrityActivity::class.java,
        R.drawable.desk_integrity, R.string.desk_integrity, R.string.desk_integrity_d, 0xffb583ff.toInt(),0xff8352e0.toInt(),0xff5223b0.toInt(), false, "sha256 sha512 hash 校验 校驗 验证 驗證 比对 比對 摘要 雜湊 哈希"),
    TV_REMOTE(R.string.mod_tv_t, R.string.mod_tv_d, com.often591.modify.tv.MainActivity::class.java,
        R.drawable.desk_tv_remote, R.string.desk_tv_remote, R.string.desk_tv_remote_d, 0xffa477ff.toInt(),0xff7551db.toInt(),0xff3823a2.toInt(), false, "apple google tv 红外 紅外 遥控 遙控 空调 冷氣"),
    CLOCK(R.string.mod_clock_t, R.string.mod_clock_d, ClockActivity::class.java,
        R.drawable.desk_clock, R.string.desk_clock, R.string.desk_clock_d, 0xff57d5a1.toInt(),0xff0a9d79.toInt(),0xff00625f.toInt(), false, "时钟 時鐘 横屏 橫屏 time"),
    HISTORY(R.string.mod_history_t, R.string.mod_history_d, ModuleActivity::class.java,
        R.drawable.desk_history, R.string.desk_history, R.string.desk_history_d, 0xffbe78ff.toInt(),0xff8850e7.toInt(),0xff4c23bb.toInt(), true, "历史 歷史 变更 變更 恢复 還原 还原 undo");

    fun screen() = target
    fun title(context: Context): String = context.getString(titleRes)
    fun description(context: Context): String = context.getString(descRes)
    fun index(context: Context) = ToolSearch.key(
        listOf(name, context.getString(title), context.getString(note), title(context),
            description(context), aliases).joinToString(" ")
    )

    companion object {
        @JvmField val ALL = arrayOf(
            WORKBENCH, INSTALL, CONVERT, DOWNLOAD, INTEGRITY,
            PHOTO_GRADE, NETWORK, BLUETOOTH, BUG_REPORT, TV_REMOTE,
            CLOCK, CAPABILITIES, APPS, MONITOR, FILES,
            HISTORY, RECYCLE, PRELOADED, ADB_HOST
        )
        private val names = ALL.associateBy { it.name }
        @JvmStatic fun byName(key: String?) = names[key]

        @JvmStatic fun ranked(context: Context, indexes: Map<Module, String>, query: String): List<Module> {
            val terms = ToolSearch.terms(query)
            val normalized = ToolSearch.key(query)
            val prefs = context.getSharedPreferences("home", 0)
            val direct = ALL.filter { ToolSearch.matches(indexes.getValue(it), terms) }
            if (direct.isEmpty()) return TaskPhrases.find(normalized)
            return direct
                .map { tool ->
                    val alias = prefs.getString("alias." + tool.name, "")
                    tool to ToolSearch.priority(normalized, ToolSearch.key(context.getString(tool.title)),
                        ToolSearch.key(alias), ToolSearch.key(tool.name), terms)
                }.sortedByDescending { it.second }.map { it.first }
        }
    }
}
