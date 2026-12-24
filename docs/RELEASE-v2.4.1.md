# Modify v2.4.1 增加轉換格式

版本碼 190。

- 文件：文字、Word、PowerPoint、CSV、Excel → PDF；文字 → Word；CSV → Excel；Excel → JSON／網頁表格；JSON → CSV／Excel。
- PDF：提取文字、合併、逐頁拆分。
- 音訊：新增 FLAC（Android 10 以上）。
- 影片：壓縮為 720p／480p、轉 GIF（前 15 秒）、每秒截圖。

## 限制

- Word／PowerPoint 轉 PDF 只排文字，不保留原版面與圖片。
- 影片壓縮依賴手機的硬體編碼器。
- 尚未在真機驗證；以 CI 的編譯、單元測試、lint 與模擬器測試為準。
- 尚未支援 MP3 輸出。
