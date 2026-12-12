# Modify v0.9 (candidate; not a release until main CI succeeds)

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

## QA requirements

CI must compile and lint, run ConvertPolicyTest and all existing host regressions, confirm the fixed signature and existing emulator/Shizuku regressions on API 26/35. Converter UI and actual end-to-end PDF/image conversions on devices should be separately tested before calling format coverage fully verified. vivo/OPPO/Redmi remain unverified without physical devices.

- 支持从其他 Android App 的“打开 / 分享”入口接收图片与 PDF（只接受 content URI，仍要求用户自己选择保存位置）。
- 模拟器新增真实图片 JPEG/PNG/WebP 转换、多图片 PDF 生成、PDF 逐页 PNG/JPEG ZIP 回读、无效输入拒绝测试。PDF ZIP 完成后保留输出流的所有权，不提前关闭 SAF 目标。
