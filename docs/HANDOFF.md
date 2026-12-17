# Modify 交接包

直接安裝根目錄的正式 APK。套件名稱為 com.often591.modify。若簽章不同，請先確認原安裝來源與資料備份，避免直接解除安裝。正式憑證 SHA-256 為 6915564d906ef4e4e0391acf724655245c8ef5549dcd5599e15cdcf5d8107428。

- release-info.json 記錄版本、版本碼、APK 檔名與 SHA-256。COMMIT.txt 指向 often591-create/Modify 的精確 Git 提交。根目錄的 SHA256SUMS.txt 可在解壓後使用 sha256sum -c SHA256SUMS.txt 驗證。外層 ZIP 的摘要請從同一個 GitHub Release 取得。
- Modify/ 是該提交的完整原始碼快照。對應版本的更新與限制請讀 Modify/docs/RELEASE-v版本號.md。若需歷史，從 https://github.com/often591-create/Modify 複製儲存庫，再切換到 COMMIT.txt 的提交。
- 建置環境請參照 Modify/.github/workflows/build.yml。使用 JDK 17、Gradle 9.6.0、Android SDK 37 minor 2、NDK 27.0.12077973 及 CMake 3.22.1。建議短英文目錄。先依工作流程取得公開測試樣本，再於 Modify/ 執行 gradle -PmodifySampleApk=樣本完整路徑 :app:testDebugUnitTest :app:assembleRelease :app:assembleDebugAndroidTest :app:lintRelease。
- 正式簽章由 CI 提供。本機自行建置的 APK 不具正式簽章，請保留簽章檢查。沒有附私人手機日誌、金鑰或本機快取。
- 驗收時優先確認真機的資料夾授權、檔案中斷復原、藍牙編解碼器、電視配對和 ADB 連線。模擬器測試無法涵蓋所有廠商。發布不需啟用開發排程。
