# Modify 整合檢查點：BugReport ZIP 安全讀取

- 基準 1db4148fbd51e195dd838eb0f1da3117dcc333b2，main 27b1a548abd5b8dcee26792e4f4e8126b4f182ea，正式 v0.97；feat/official-signature-guard 11a1b6d4452a0fddd224b01521f207ba85e70d02。
- 前輪 v0.98/code 18 [CI](https://github.com/often591-create/Modify/actions/runs/49037833855) 已通過 APK、lint、host、固定憑證與包內容、API 26/35 離線及 Shizuku 安裝模擬器，release skipped；[測試 APK](https://github.com/often591-create/Modify/actions/runs/49037833855/artifacts/16643817072) 未過期，可能需登入及解壓。
- 新版整合測試 v0.99/code 19。SAF 允許 TXT/ZIP，使用 magic bytes 識別一般 ZIP，僅串流讀取第一個根目錄 bugreport-*.txt，不解壓到磁碟，不處理其他附件，不新增權限或依賴。128 條目、8 MiB 非目標解壓資料及 48 MiB 壓縮輸入限制，保留原 32 MiB 報告及 8 KiB 行限制；達限或找不到主報告則拒絕（主報告讀取達原上限時仍明示部分結果）。不驗證整個 ZIP 的中央目錄/其他項目，不支援任意命名、巢狀、加密或多磁碟 ZIP；若先前附件過大，請手動解壓主 TXT。取消仍可能受阻塞 SAF provider 影響，未聲稱解決。
- 本機 javac --release 8 編譯 BugReportZipInput.java / BugReportZipInputTest.java，java -Xmx64m 測試通過：純文字保留、短 magic 前綴、巢狀/路徑穿越名稱忽略、缺少主檔、空 ZIP、超出略過資料/條目限制、interrupt。確認遠端 Git blob 對應本機測試檔 551b01adbb2ceefe3025d67adf5d5a958d3c4482 / 3a497620d62f72727bac6a21984b976032e43821。新增 host CI，保留既有測試；Android 完整 CI 與真機未驗證，尚不可交付 v0.99 APK。測試未涵蓋實際 Android 文件提供者、完整 ZIP 破損與所有壓縮上限邊界。
- 依前次 Android 官方格式參考及既有獨立實作，使用 Java 標準庫，不複製其他專案。原簽章、Android 8+、原安全門檻不變，未修改 main/來源專案。
- 下一輪驗證本次 CI，補交測試 APK；再做 SAF 取消與匿名樣本測試、其他模組。需要回退時僅在整合分支 revert 本提交，不強制推送。
