# 裝置驗收操作

在首頁右上角「設定」開啟「裝置驗收與報告」。選 1 分鐘檢查流程，或選 30、60 分鐘比較長時間使用。按確定收起視窗後可在 Modify 內切換到要測的工具。要查看進度或提前停止，請回到同一入口。離開 App 超過約 1.5 秒會中止。螢幕鎖定、程序被系統回收或重新開機會影響記錄，程序結束後未匯出的資料會遺失。

結束後按「匯出 JSON 報告」，自行選擇儲存位置。選擇雲端文件提供者可能讓報告同步到雲端。匯出前不會自動傳送。完成匯出並確認檔案可讀後，清除本次紀錄才能開始下一次。

## 每台手機的對照流程

1. 在 vivo、OPPO、Redmi 各選一台手機。記錄型號、系統版本、環境溫度與測試版本。使用相近初始電量和固定亮度、音量、更新率、網路條件。停用自動亮度，拔除充電線。先讓手機回到相近起始溫度。
2. 依序量測首頁靜置、黑底時鐘、相同圖片、相同影片。每組各開一份 30 分鐘記錄，第二輪反向執行。確保畫面維持開啟，匯出檔名另記場景，報告只記工具代碼，不含背景路徑。首頁若自動熄屏須重測。
3. 查看 state、最後一筆 elapsed_ms、coverage_pct、skipped 和 screen。中斷、插電、缺值或明顯缺樣需另列，不能用零代替。比較相同條件下的有效放電時段、溫度變化及程序 CPU 時間。記錄閃退、卡住、播放停止或系統警告。手機出現過熱警告即停止。
4. 報告的計時完成不是品質評分。實際遊戲請另外使用專業模式的跨應用監測，記錄遊戲內計數器與圖層取樣的同一時間窗口。精確功耗仍需獨立設備校準。

## JSON 欄位

- schema、version、manufacturer、model、api、environment 標明格式和來源。emulator 只供流程檢查，unverified_device 仍需人工核對。initial_brightness_setting 是系統亮度設定，並非面板亮度。initial_refresh_hz 是開始時的更新率。
- state 為 running、elapsed、manual、background 或 sensor_error。start_unix_ms 是開始時間，elapsed_ms 是單調時鐘經過時間。每 10 秒取樣，最後一段依剩餘時間調整。
- battery_C 是電池溫度，並非 CPU 或機身表面溫度。ram_used_pct 是全機記憶體使用比例，process_cpu_ms 是 Modify 自開始起累積的 CPU 毫秒。
- current_mA 正值代表充入，device_W 正值代表放電。discharge_mWh、mean_discharge_W 只計算相鄰有效放電讀數，排除充電與超過兩倍取樣間隔的區段。valid_s 與 coverage_pct 表示可用秒數與覆蓋率。缺值為 null，plugged 為 -1 或亮度為 -1 表示未取得狀態。
- 不採集手機序號、Wi-Fi 名稱、精確座標、應用清單或使用者輸入文字。報告包含機型、系統資訊和取樣時的 Modify 頁面類型，外傳前請檢查。

## 開發驗收

在隔離的 API 29 以上測試環境安裝同簽章的正式 APK 與測試 APK。執行下列指令會在測試環境切換一般模式、記錄一分鐘，經由新的 MediaStore 文件驗證寫入及回讀。測試結束會刪除測試文件，另留一份 JSON 供核對。此步驟不會操作系統檔案挑選器。

```sh
adb shell am instrument -w -r -e timed 1 -e class com.often591.modify.DeviceRunTest com.often591.modify.test/androidx.test.runner.AndroidJUnitRunner
adb pull /sdcard/Android/data/com.often591.modify/files/device-run.json
```
