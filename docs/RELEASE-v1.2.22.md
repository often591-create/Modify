# Development candidate v1.2.22 / versionCode 104

Converter single-file output now validates binary format magic in its private stage, streams a SHA-256/length receipt while writing the selected SAF document, then reopens and verifies all persisted bytes after closing the writer. Empty text/CSV outputs remain legal. Truncated, changed, appended, unreadable and cancelled outputs cannot be called successful. Readback is required, so a write-only provider may retain an unverified file; the interface reports this clearly and does not delete arbitrary user-selected documents.

The Android instrumentation provider offers a normal and deliberately corrupting file path, with a real UTF-8 conversion through ContentResolver. Folder extraction remains a separate transaction path. Magic checks are not full semantic document validation; existing format-specific conversion tests remain required.

Development only; no release.
