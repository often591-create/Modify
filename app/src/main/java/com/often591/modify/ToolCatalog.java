package com.often591.modify;

import android.content.Context;

final class ToolCatalog {
    static final class Tool {
        final Module module;
        final int icon, title, note, color;
        final boolean advanced;
        final String aliases;
        Tool(Module m,int icon,int title,int note,int color,boolean pro,String aliases) {
            module=m;this.icon=icon;this.title=title;this.note=note;this.color=color;advanced=pro;this.aliases=aliases;
        }
        String index(Context c) {
            return ToolSearch.key(module.name()+" "+c.getString(title)+" "+c.getString(note)+" "+
                    module.title(c)+" "+module.description(c)+" "+aliases);
        }
    }
    static final Tool[] ALL={
        new Tool(Module.WORKBENCH, R.drawable.desk_workbench, R.string.bench_title, R.string.bench_sub, 0xff4a45bc, false, "duplicates deduplicate duplicates batch workbench zip pdf sha256 sha512 檔案 文件 查重 重複 重复 去重 工作台 批次 批量"),
        new Tool(Module.INSTALL, R.drawable.desk_install, R.string.desk_install, R.string.desk_install_d, 0xff2157d4, false, "apk xapk apks apkm zip rar 解压 解壓 安装 安裝 installer package android"),
        new Tool(Module.CONVERT, R.drawable.desk_convert, R.string.desk_convert, R.string.desk_convert_d, 0xff006e68, false, "converter pdf word excel ppt docx xlsx pptx json csv mp3 mp4 wav m4a jpg png 轉檔 转档 文件转换 格式 压缩包 壓縮檔"),
        new Tool(Module.DOWNLOAD, R.drawable.desk_download, R.string.desk_download, R.string.desk_download_d, 0xff155dba, false, "http https download link sha256 下載 下载 直链 续传 續傳"),
        new Tool(Module.INTEGRITY, R.drawable.desk_integrity, R.string.desk_integrity, R.string.desk_integrity_d, 0xff7942bd, false, "sha256 sha512 hash 校验 校驗 验证 驗證 比对 比對 摘要 雜湊 哈希"),
        new Tool(Module.PHOTO_GRADE, R.drawable.desk_photo_grade, R.string.desk_photo_grade, R.string.desk_photo_grade_d, 0xffc04660, false, "photo filter 色彩 滤镜 濾鏡 調色 调色"),
        new Tool(Module.NETWORK, R.drawable.desk_network, R.string.desk_network, R.string.desk_network_d, 0xff126b88, false, "wifi speed ping 网络 網路 测速 測速 网速 網速 信号 訊號"),
        new Tool(Module.BLUETOOTH, R.drawable.desk_bluetooth, R.string.desk_bluetooth, R.string.desk_bluetooth_d, 0xff2157d4, false, "蓝牙 藍牙 ldac aac 音频 音訊 codec"),
        new Tool(Module.BUG_REPORT, R.drawable.desk_bug_report, R.string.desk_bug_report, R.string.desk_bug_report_d, 0xffc25829, false, "logcat zip bugreport anr crash 日志 報告 記錄 故障"),
        new Tool(Module.TV_REMOTE, R.drawable.desk_tv_remote, R.string.desk_tv_remote, R.string.desk_tv_remote_d, 0xff6d4bbc, false, "apple google tv 红外 紅外 遥控 遙控 空调 冷氣"),
        new Tool(Module.CLOCK, R.drawable.desk_clock, R.string.desk_clock, R.string.desk_clock_d, 0xff127557, false, "时钟 時鐘 横屏 橫屏 time"),
        new Tool(Module.APPS, R.drawable.desk_apps, R.string.desk_apps, R.string.desk_apps_d, 0xff225ad7, true, "app 包名 管理 卸载 解除安裝 停用 权限 權限 冻结 凍結 shizuku"),
        new Tool(Module.MONITOR, R.drawable.desk_monitor, R.string.desk_monitor, R.string.desk_monitor_d, 0xff00786b, true, "监测 監測 监控 cpu 温度 溫度 内存 記憶體 battery 电池 電池 ram"),
        new Tool(Module.FILES, R.drawable.desk_files, R.string.desk_files, R.string.desk_files_d, 0xff9a570c, true, "文件 檔案 obb data 目录 目錄"),
        new Tool(Module.HISTORY, R.drawable.desk_history, R.string.desk_history, R.string.desk_history_d, 0xff7942bd, true, "历史 歷史 变更 變更 恢复 還原 还原 undo"),
        new Tool(Module.RECYCLE, R.drawable.desk_recycle, R.string.desk_recycle, R.string.desk_recycle_d, 0xff00786b, true, "trash 回收站 回收筒 恢复 還原"),
        new Tool(Module.PRELOADED, R.drawable.desk_preloaded, R.string.desk_preloaded, R.string.desk_preloaded_d, 0xffaa4e27, true, "预装 預載 vivo oppo miui redmi xiaomi"),
        new Tool(Module.CAPABILITIES, R.drawable.desk_capabilities, R.string.desk_capabilities, R.string.desk_capabilities_d, 0xff145aa8, true, "权限 權限 adb shizuku permission"),
        new Tool(Module.ADB_HOST, R.drawable.desk_adb_host, R.string.desk_adb_host, R.string.desk_adb_host_d, 0xff5248b4, true, "无线 無線 usb adb 调试 偵錯")
    };
    static Tool byName(String name) {
        for(Tool t:ALL)if(t.module.name().equals(name))return t;
        return null;
    }
}
