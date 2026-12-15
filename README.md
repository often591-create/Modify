# Modify

基于 Shizuku 的离线 Android 系统工具箱。主要代码为 Java；需要 ADB／Shell 权限的操作通过 Shizuku UserService 执行，无需 Root。普通权限下也可读取设备信息、准备安装包、导出可访问的 APK 和使用系统单 APK 安装器。

## 下载

[最新 APK 发布页](https://github.com/often591-create/Modify/releases/latest) · [GitHub Actions](https://github.com/often591-create/Modify/actions)

正式版本发布后，直接下载 release 下的 `.apk`，无需解压 Actions 压缩包。包名固定为 `com.often591.modify`，Android 8（API 26）起可用。APK 签名固定在仓库 `SIGNING_KEY`，缺失或指纹不符时禁止发布。

## 功能

以下是当前源码的功能范围。发布包以 Releases 中通过完整关卡的版本为准，测试结果须对应同一发布提交。

- 本地 APK／ZIP／XAPK／APKS／APKM，以及 RAR／RAR5／7Z／TAR／GZ／BZ2／XZ／ZST／LZ4 压缩包；按内容识别、多层自动解压、分包与批次安装、实际传输进度、OBB 导入。加密、分卷与 AAB／源码工程不直接安装。
- 应用分类／搜索、启用／停用、卸载／装回、权限、后台限制、批次、APK 导出和按机型检测的仅缓存清理。
- 系统监测页面自动更新电池、电流、电荷、内存、CPU 占用／频率、温度、进程、耗电统计与最近日志；不可读项目显示原因，退出页面后停止新采样。
- 安装前检查：新安装／更新／相同版本／降级、签名一致或合法轮替（无法预先确认时明确写出）、Android 版本、CPU 架构、分包、所需与可用空间；失败时说明文件、阶段、原因和下一步。
- `Android/data`／`Android/obb` 文件管理，复制不覆盖、原子安全改名；删除默认移入同一应用目录内的回收桶（可还原、默认 2 GiB 上限、不自动永久删除），永久删除二次确认。
- vivo、OPPO、小米常见预装应用参考清单：用途与“可安全停用／小心”标记，停用仍以关键组件保护为准并可从改动记录还原。
- 截图、最长 180 秒无音频录屏、单次点击／滑动。
- 持久改动记录、原值还原、单项／全部还原和记录导出。

界面使用简体中文。没有广告、遥测或自动下载；`INTERNET` 权限只用于“ADB 主机”页向你手动输入的局域网 IP 建立连接，其他功能不联网；从浏览器／聊天 App 下载的文件可通过“打开／分享”交给 Modify。

## 权限与限制

Shizuku 的 ADB／Shell 能力仍受 Android、设备管理和厂商策略限制，不等于 Root 或系统签名。关键系统组件在操作和还原时均受保护。系统修改仅支持主使用者。涉及厂商差异、不可逆操作或尚不能可靠恢复的能力会给出说明。

v0.6 已移除“优化”功能，不再提供动画、分辨率、DPI 或刷新率修改。旧版改动记录及其必要的还原处理保留，避免升级后无法恢复已有变更。

详见 [v0.8 变更与已知边界](docs/RELEASE-v0.8.md)、[v0.7 变更](docs/RELEASE-v0.7.md)、[v0.6 监测与优化移除说明](docs/RELEASE-v0.6.md) 和 [质量检查与真机验收](docs/QUALITY.md)。

Modify 本身的容量预算为 1–2 GB 以内，实际发行包以必要功能为准。安装来源、解压暂存和运行内存使用各自的安全限制；应用容量预算不会改成每个安装包的 1–2 GB 限制。

## 开发与发布

JDK 17、Android Gradle Plugin 9.4.0、Gradle 9.6.0、Android compile SDK 37.2（minSdk 26、targetSdk 35）、NDK 27.0.12077973、CMake 3.22.1。小型 JNI 模块负责 `renameat2(RENAME_NOREPLACE)`、固定用途的安全开档及描述符检查，用于避免改名覆盖竞争与描述符继承；不提供任意命令执行。

GitHub Actions 恢复既有签名、构建 release APK／测试 APK、运行 Android lint、主机回归，以及 Android API 26／35 的离线与真实 Shizuku 安装、取消、断线重连检查；全部通过后仅在 main 发布不可覆盖的版本。发版必须同时增加 `versionCode`／版本名称并提供对应的 release notes。私钥不写入源码、日志或缓存。

扩展解压通过 libarchive-android 1.1.7 提供。随 APK 分发的 [第三方组件说明与许可证](app/src/main/assets/licenses/README.txt) 记录了固定来源及原始版权声明。

### 文件转换（v0.9）

新增本地图片格式转换、图片合并 PDF、PDF 转 PNG/JPEG 页图 ZIP。文件读取和保存使用 Android 系统文件选择器，不需要 Shizuku，不上传文件。图片解码能力依手机版本而不同。视频、音频与 Office 等复杂格式尚未加入。

### 通用转换候选（v0.92）

新增音轨 WAV、兼容轨 MP4/M4A 重封装、CSV/JSON 二维字符串数组、UTF 文本与 HTML、ZIP/GZIP 打包和普通档案重压缩。实际发布须通过完整 CI；完整影音转码与 Office 等尚未实现。
