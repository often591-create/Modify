# Modify v0.93.1 — 用真实网络文件验证转换

基于 v0.93；versionCode 13、versionName 0.93.1、Android 8+（API 26）、固定签名、不联网、不新增权限。App 功能与 v0.93 相同，只增加验证：

- CI 现在会下载真实公开文件（图片、PDF、CSV、JSON、TXT、ZIP、DOCX/XLSX/PPTX，以及 MP3、OGG、MP4(H.264+AAC)、WebM(VP8+Vorbis)；音视频由 SHA-256 固定，上游改动会让 CI 明确失败）。
- 新测试 everyOfferedConversionWorksOnRealFiles：对每个真实文件检查识别结果，并把“界面会显示的每一种转换”真的执行一遍（Android 8 与 15 模拟器）。显示出来却转不动，就算测试失败。WebM 不得出现 MP4/M4A 选项。
- 内部整理：音轨判断抽成 MediaProbe，界面和测试共用同一份逻辑。

限制：模拟器通过不等于真机通过；不同手机的音视频解码器可能不同。
