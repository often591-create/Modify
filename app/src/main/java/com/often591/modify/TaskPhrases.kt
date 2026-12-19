package com.often591.modify

/** Offline fallback for everyday requests. Literal names and personal aliases win. */
internal object TaskPhrases {
    private val phrases = mapOf(
        Module.WORKBENCH to "重複檔案|重复文件|找出重複|找出重复|清理重複|清理重复|duplicate files",
        Module.CONVERT to "轉成pdf|转成pdf|轉成jpg|转成jpg|改格式|格式轉換|格式转换|convert to pdf",
        Module.DOWNLOAD to "下載中斷|下载中断|接續下載|继续下载|下載檔案|下载文件|resume download",
        Module.INSTALL to "打開壓縮檔|打开压缩包|解開壓縮檔|解开压缩包|安裝apk|安装apk|open zip",
        Module.APPS to "停用程式|停用应用|移除應用|卸载软件|disable an app",
        Module.PRELOADED to "內建軟體|内置软件|預裝程式|预装软件|factory apps",
        Module.MONITOR to "手機發燙|手机发烫|手機很熱|手机很热|手機好卡|手机很卡|phone is hot",
        Module.FILES to "瀏覽目錄|浏览目录|管理檔案|管理文件|browse folders",
        Module.RECYCLE to "找回刪除|找回删除|救回檔案|恢復檔案|恢复文件|誤刪|误删|restore deleted",
        Module.CAPABILITIES to "誰能用相機|谁能用相机|誰能定位|谁能定位|麥克風權限|麦克风权限|camera access",
        Module.PHOTO_GRADE to "照片太暗|照片太亮|調亮照片|调亮照片|brighten photo",
        Module.BLUETOOTH to "耳機音質|耳机音质|藍牙音質|蓝牙音质|headphone quality",
        Module.ADB_HOST to "連接另一台|连接另一台|連接手機|连接手机|connect another phone",
        Module.NETWORK to "網路很慢|网络很慢|網速慢|网速慢|網路斷線|网络断开|連不上網|连不上网|wifi很慢|slow wifi",
        Module.BUG_REPORT to "一直閃退|一直闪退|程式閃退|应用崩溃|app keeps crashing",
        Module.INTEGRITY to "檔案有沒有壞|文件是否损坏|比對檔案|比对文件|檔案完整性|文件完整性|check file integrity",
        Module.TV_REMOTE to "控制電視|控制电视|找不到遙控器|找不到遥控器|電視遙控|电视遥控|control tv",
        Module.CLOCK to "倒數計時|倒计时|番茄鐘|番茄钟|碼錶|秒表|世界時間|世界时间|countdown timer",
        Module.HISTORY to "復原變更|撤销更改|還原設定|还原设置|改過什麼|改过什么|undo changes"
    ).mapValues { (_,text) -> text.split('|').map(ToolSearch::key) }

    @JvmStatic fun find(query: String): List<Module> =
        if (query.length < 2) emptyList() else phrases.filterValues { words ->
            words.any { query.contains(it) }
        }.keys.toList()
}
