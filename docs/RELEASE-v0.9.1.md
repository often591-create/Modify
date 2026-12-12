# Modify v0.9.1

Base: v0.9. Android 8.0+; package com.often591.modify; versionCode 10. Fixed signing certificate unchanged.

## Fix

- The recycle bin keeps items inside Android/data/<package> (or Android/obb/<package>). Android deletes that whole folder when the owning app is uninstalled or its data is cleared, so recycled items disappear with it. This was not stated anywhere. The recycle page, the "moved to recycle bin" message and this note now say so. No behaviour change: files are still moved by an atomic rename, never copied.

## Not verified

Text-only change. Real-device behaviour of the recycle bin and the v0.8/v0.9 features is still unverified on vivo, OPPO and Xiaomi phones; see docs/QUALITY.md.
