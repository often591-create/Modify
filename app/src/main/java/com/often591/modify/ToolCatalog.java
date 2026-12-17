package com.often591.modify;

import android.content.Context;

final class ToolCatalog {
    static final class Tool {
        final Module module;
        final int icon, title, note, light, color, deep;
        final boolean advanced;
        final String aliases;
        Tool(Module m,int icon,int title,int note,int light,int color,int deep,boolean pro,String aliases) {
            module=m;this.icon=icon;this.title=title;this.note=note;this.light=light;this.color=color;this.deep=deep;advanced=pro;this.aliases=aliases;
        }
        String index(Context c) {
            return ToolSearch.key(module.name()+" "+c.getString(title)+" "+c.getString(note)+" "+
                    module.title(c)+" "+module.description(c)+" "+aliases);
        }
    }
    static java.util.List<Tool> ranked(Context c,java.util.Map<Module,String> indexes,String query){
        java.util.List<Tool> result=new java.util.ArrayList<>();
        String[] terms=ToolSearch.terms(query);
        String normalized=ToolSearch.key(query);
        java.util.Map<Module,Integer> scores=new java.util.EnumMap<>(Module.class);
        android.content.SharedPreferences prefs=c.getSharedPreferences("home",0);
        for(Tool tool:ALL){
            if(!ToolSearch.matches(indexes.get(tool.module),terms))continue;
            result.add(tool);
            String alias=ToolSearch.key(prefs.getString("alias."+tool.module.name(),""));
            scores.put(tool.module,ToolSearch.priority(normalized,ToolSearch.key(c.getString(tool.title)),
                alias,ToolSearch.key(tool.module.name()),terms));
        }
        result.sort((a,b)->Integer.compare(scores.get(b.module),scores.get(a.module)));
        return result;
    }
    static final Tool[] ALL={
        new Tool(Module.WORKBENCH, R.drawable.desk_workbench, R.string.bench_title, R.string.bench_sub, 0xff708dff,0xff563be3,0xff3921a9, false, "duplicates deduplicate duplicates batch workbench zip pdf sha256 sha512 檔案 文件 查重 重複 重复 去重 工作台 批次 批量"),
        new Tool(Module.INSTALL, R.drawable.desk_install, R.string.desk_install, R.string.desk_install_d, 0xff419eff,0xff2366f5,0xff2237c6, false, "apk xapk apks apkm zip rar 解压 解壓 安装 安裝 installer package android"),
        new Tool(Module.CONVERT, R.drawable.desk_convert, R.string.desk_convert, R.string.desk_convert_d, 0xff21ccc2,0xff00a28f,0xff00675f, false, "converter pdf word excel ppt docx xlsx pptx json csv mp3 mp4 wav m4a jpg png 轉檔 转档 文件转换 格式 压缩包 壓縮檔"),
        new Tool(Module.DOWNLOAD, R.drawable.desk_download, R.string.desk_download, R.string.desk_download_d, 0xff41c1fa,0xff097de1,0xff144abe, false, "http https download link sha256 下載 下载 直链 续传 續傳"),
        new Tool(Module.INTEGRITY, R.drawable.desk_integrity, R.string.desk_integrity, R.string.desk_integrity_d, 0xffb583ff,0xff8352e0,0xff5223b0, false, "sha256 sha512 hash 校验 校驗 验证 驗證 比对 比對 摘要 雜湊 哈希"),
        new Tool(Module.PHOTO_GRADE, R.drawable.desk_photo_grade, R.string.desk_photo_grade, R.string.desk_photo_grade_d, 0xffffad65,0xfff35c78,0xffa52ba2, false, "photo filter 色彩 滤镜 濾鏡 調色 调色"),
        new Tool(Module.NETWORK, R.drawable.desk_network, R.string.desk_network, R.string.desk_network_d, 0xff35dae1,0xff008fb1,0xff105396, false, "wifi speed ping 网络 網路 测速 測速 网速 網速 信号 訊號"),
        new Tool(Module.BLUETOOTH, R.drawable.desk_bluetooth, R.string.desk_bluetooth, R.string.desk_bluetooth_d, 0xff56aeff,0xff2869f2,0xff183fbd, false, "蓝牙 藍牙 ldac aac 音频 音訊 codec"),
        new Tool(Module.BUG_REPORT, R.drawable.desk_bug_report, R.string.desk_bug_report, R.string.desk_bug_report_d, 0xffffb047,0xffe66836,0xffb73329, false, "logcat zip txt log dumpstate bugreport anr crash tombstone 日志 日誌 報告 記錄 故障 解壓 解压 資料夾 文件夹"),
        new Tool(Module.TV_REMOTE, R.drawable.desk_tv_remote, R.string.desk_tv_remote, R.string.desk_tv_remote_d, 0xffa477ff,0xff7551db,0xff3823a2, false, "apple google tv 红外 紅外 遥控 遙控 空调 冷氣"),
        new Tool(Module.CLOCK, R.drawable.desk_clock, R.string.desk_clock, R.string.desk_clock_d, 0xff57d5a1,0xff0a9d79,0xff00625f, false, "时钟 時鐘 横屏 橫屏 time"),
        new Tool(Module.CAPABILITIES, R.drawable.desk_capabilities, R.string.desk_capabilities, R.string.desk_capabilities_d, 0xff3dbeee,0xff167acc,0xff193f9e, true, "权限 權限 adb shizuku permission 相机 相機 定位 通知 麦克风 麥克風 访问 存取 收回 appops privacy audit camera microphone overlay 悬浮窗 懸浮窗 使用情况 使用情形 特殊权限 特殊權限"),
        new Tool(Module.APPS, R.drawable.desk_apps, R.string.desk_apps, R.string.desk_apps_d, 0xff5fb7ff,0xff366ffe,0xff3034bd, true, "app 包名 管理 卸载 解除安裝 停用 权限 權限 冻结 凍結 shizuku"),
        new Tool(Module.MONITOR, R.drawable.desk_monitor, R.string.desk_monitor, R.string.desk_monitor_d, 0xff4ce4ac,0xff069f8f,0xff00617a, true, "监测 監測 监控 cpu 温度 溫度 内存 記憶體 battery 电池 電池 ram"),
        new Tool(Module.FILES, R.drawable.desk_files, R.string.desk_files, R.string.desk_files_d, 0xffffc646,0xfff39722,0xffb95c09, true, "文件 檔案 obb data 目录 目錄"),
        new Tool(Module.HISTORY, R.drawable.desk_history, R.string.desk_history, R.string.desk_history_d, 0xffbe78ff,0xff8850e7,0xff4c23bb, true, "历史 歷史 变更 變更 恢复 還原 还原 undo"),
        new Tool(Module.RECYCLE, R.drawable.desk_recycle, R.string.desk_recycle, R.string.desk_recycle_d, 0xff69d293,0xff16a56e,0xff006258, true, "trash 回收站 回收筒 恢复 還原"),
        new Tool(Module.PRELOADED, R.drawable.desk_preloaded, R.string.desk_preloaded, R.string.desk_preloaded_d, 0xffffa85d,0xffe67532,0xffb5431f, true, "预装 預載 vivo oppo miui redmi xiaomi"),
        new Tool(Module.ADB_HOST, R.drawable.desk_adb_host, R.string.desk_adb_host, R.string.desk_adb_host_d, 0xff909bff,0xff504cbf,0xff282a78, true, "无线 無線 usb adb 调试 偵錯")
    };
    static Tool byName(String name) {
        for(Tool t:ALL)if(t.module.name().equals(name))return t;
        return null;
    }
}
