# Modify v0.9

Base: v0.8 commit 54ec7162def293c0605ca0c0e89c1608c597a9eb. Android 8.0+; package com.often591.modify; versionCode 9. Fixed signing certificate unchanged.

## New: offline file converter

- New home entry **文件转换**. Ordinary SAF permissions only; no Shizuku, internet, root, or system modifications.
- Single image -> JPEG / PNG / WebP. Formats accepted for decoding depend on the Android device; EXIF orientation is applied when present; JPEG composites transparency on white.
- One or up to 32 images -> A4 PDF; fit within margins without cropping, preserve aspect ratio.
- PDF (up to 100 pages) -> ZIP of sequentially named PNG or JPEG images. Uses the platform PdfRenderer; encrypted, restricted or unsupported PDFs may be rejected.
- Max 1 GiB source file, 16 MP decode/render cap, source files copied only to app-private cache and deleted on normal completion/failure. User-selected output goes through SAF; cancellation or crash may leave a partial output which must be deleted manually.
- Work runs off the UI thread with a progress bar and cancel button. Leaving the activity stops work; this version does not offer persistent background conversion or video/audio codec conversion.

## Not yet supported

- Media encoding/transcoding (MP4, MP3, AAC, etc.), Office documents, PDF OCR, password-protected PDFs, multi-volume archives, or converting AAB / source project directly to an Android application.
- No false guarantee of lossless round trips: JPEG and WebP can be lossy; image-to-PDF uses an A4 page.

## 开发分支已完成的验收

[develop/v0.9 run 48942675174](https://github.com/often591-create/Modify/actions/runs/48942675174)：Android APK 编译、lint、主机回归、固定签名核验全部通过；API 26／35 各完成 **33 项离线测试和 9 项真实 Shizuku 测试**。新增的图片 JPEG/PNG/WebP 转换、两张图片合成 PDF、PDF 转两种图片 ZIP 并回读、无效文件拒绝与外部 URI 安全检查均包含在本轮设备测试中。

早期两轮失败已修复：run 48942078888 为 Java 多重捕获写法错误；run 48942253011 为旧测试未将新增分享入口列入允许导出 Activity 清单。后来加入了非 content URI 必须拒绝的测试，不允许绕过 Android 文件授权。

正式 APK 只有合并 main 后，在同一提交的 GitHub Actions 全部通过并成功创建 Release，才算发布。本次转档仍未在 vivo／OPPO／红米真机验证。转换的中途停止或应用被杀可能在所选文档提供方留下部分输出；使用者应自行删除不完整文件。

## QA requirements

CI must compile and lint, run ConvertPolicyTest and all existing host regressions, confirm the fixed signature and existing emulator/Shizuku regressions on API 26/35. Converter UI and actual end-to-end PDF/image conversions on devices should be separately tested before calling format coverage fully verified. vivo/OPPO/Redmi remain unverified without physical devices.

- 支持从其他 Android App 的“打开 / 分享”入口接收图片与 PDF（只接受 content URI，仍要求用户自己选择保存位置）。
- 模拟器新增真实图片 JPEG/PNG/WebP 转换、多图片 PDF 生成、PDF 逐页 PNG/JPEG ZIP 回读、无效输入拒绝测试。PDF ZIP 完成后保留输出流的所有权，不提前关闭 SAF 目标。
