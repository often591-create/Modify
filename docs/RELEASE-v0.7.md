# Modify v0.7

包名 com.often591.modify，versionCode 7，Android 8.0 及以上。继续使用仓库固定证书。

## Android 通用安装器

- 下载文件后直接分享／打开给 Modify，或在安装页多选；自动识别内容、解压、核对一次后进入现有安装流程。
- 保留原有 APK、XAPK、APKS、APKM、ZIP 与 OBB 处理；新增 RAR（含 RAR5）、7Z、TAR、GZ、BZ2、XZ、ZST、LZ4 的本地解码。依赖 libarchive-android 1.1.7。普通权限仍可准备完整单 APK，分包和批次需要 Shizuku。
- 支持最多 4 层嵌套；限制条目数量、元数据、解压数据量、压缩比、剩余空间，拒绝越界、重复路径、链接与特殊文件。只写生成的私有暂存文件，不执行压缩包内容。
- 不重新签名第三方 APK；Android 继续验证签名、版本、ABI、SDK 和系统安装策略。AAB 需开发者转换签名，源码需要完整构建环境；加密、分卷或不支持的压缩算法明确拒绝，不伪装成功。
- 保留系统监测及其他模块，不恢复已移除的优化功能；无联网权限。

## 验证

发布仍必须通过原有编译、lint、主机回归、固定签名与 Android 26/35 设备检查；新增格式测试纳入同一验收流程。各品牌真机、加密或多卷档案、所有第三方变体尚不能宣称全面验证。

构建工具升级为 Android Gradle Plugin 9.4 / Gradle 9.6，compileSdk 37；minSdk 26 和 targetSdk 35 不变。扩展解压包含设备端真实 7Z → Shizuku 安装回归。
