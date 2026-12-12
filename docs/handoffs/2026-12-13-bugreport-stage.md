# Modify 整合檢查點：離線錯誤報告第一階段

- 分支 integration/modify-suite；基準 ad166d01c04133f52978f7b4c084ee527b9816ae；main 49fb42008dfd9be2625e900915196bff04e687c6，正式 v0.96 不變。
- 上階段 [CI 49024950675](https://github.com/often591-create/Modify/actions/runs/49024950675) APK、lint、固定簽章、API 26/35 模擬器均通過，release 跳過；[已驗證測試成品](https://github.com/often591-create/Modify/actions/runs/49024950675/artifacts/16638866022)，可能需登入及解壓；此成品仍為 v0.96 / code 16，非正式新版本。
- 新階段：BugReportPolicy、BugReportActivity、Module 本地化路由、MainActivity、非匯出 Manifest 入口、五組英／繁／簡資源、主機及模擬器測試。v0.97 / code 17 為整合測試版，並非發布。
- SAF 由使用者選取 TXT，只接受 content URI，不保存原始日誌、不顯示原始內容、不上傳、不新增權限、不使用 Shizuku。以固定緩衝區讀取最多 32 MiB（加一位元組 EOF 探測），超過 8 KiB 的行略過，NUL 拒絕，截斷明示。只計算 logcat threadtime 格式中的 ANR、crash、fatal、low-memory、kill 標記；非獨立事件，不是健康評分，不能判定根因。背景執行、取消及生命週期保護；若文件提供者阻塞讀取，interrupt 未必立即解除阻塞，此風險仍需改善及測試。
- 本機 javac --release 8 編譯 BugReportPolicy.java / BugReportPolicyTest.java；java -Xmx64m -cp classes com.often591.modify.BugReportPolicyTest 通過。核心 Git blob e80061d4e66e8702a9d28cc19150e814e61ed6f1；測試 blob 0d0467f52da18ddea734b1aa73451887ceeffffd；新增主機 CI 及離線頁面重建、無改動記錄檢查。Android 編譯、lint、模擬器、完整 CI 待確認。實體手機未驗證。
- 參考 Android 官方 https://developer.android.com/studio/debug/bug-report 與 https://source.android.com/docs/core/tests/debug/read-bug-reports 的 log 格式；參考 ChkBugReport https://github.com/sonyxperiadev/ChkBugReport 的可讀摘要理念（已封存、未確認整體授權），及 ACRA https://github.com/ACRA/acra（Apache-2.0，參考產品方向，不加入上傳）。Modify 與 phone-log-turn-people-can-understand 的 GitHub license metadata 都是 null，未確認授權相容性，故本次獨立實作，未複製競品或來源專案程式碼，未加依賴。
- 回退：只在整合分支 revert 本階段提交，不動 main 或來源專案；保留原有簽章與測試關卡。
- 下一步：先驗證此階段 CI、補交已驗證 v0.97 APK；再改善實際文件提供者取消、真實匿名樣本測試、ZIP 安全匯入及完整格式分類。後續藍牙、照片、掃描與 ADB 模組仍未移植。交接與實作同一提交，SHA 由 Git 歷史取得；CI URL 於提交後補記。
