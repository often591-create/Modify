# Modify 整合檢查點：簽章驗收與網路診斷第一階段

- 基準：main 49fb42008dfd9be2625e900915196bff04e687c6，正式 v0.96。
- 簽章分支 11a1b6d4452a0fddd224b01521f207ba85e70d02 的 CI [48989472133](https://github.com/often591-create/Modify/actions/runs/48989472133) 全部通過（APK、lint、主機政策測試、API 26/35 模擬器與 Shizuku 安裝；release 跳過）。腳本包含錯誤簽章重簽後啟動拒絕測試。不是實體手機驗證，也不是不可破解的 DRM。
- 新分支 integration/modify-suite 自上述簽章分支建立；不修改 main 或來源專案。
- 實作：NetworkPolicy、NetworkActivity、首頁 Module 路由、非匯出 Activity、僅增加 ACCESS_NETWORK_STATE 普通權限；沒有 INTERNET、定位、掃描、背景服務或資料保存。英／繁／簡三語新增頁與首頁入口。清楚區別沒有預設網路、登入入口、無 Internet 能力、未驗證、已驗證、未知；VPN 及多 transport 不誤當唯一 Wi-Fi。僅手動更新及回頁刷新，未聲稱測速。
- 測試：本機以 Java 8 source/target 編譯並執行 NetworkPolicyTest，32 種旗標組合通過；新增 host CI 測試與 OfflineSmokeTest 的頁面、重建、重新整理、改動記錄不變驗收。整合 APK、lint、模擬器 CI 尚待確認。回退：在整合分支 revert 本次提交；保留原簽章基準。
- 研究：Android 官方 [network state](https://developer.android.com/develop/connectivity/network-ops/reading-network-state)、[capabilities](https://developer.android.com/reference/android/net/NetworkCapabilities)；[VREM WiFiAnalyzer](https://github.com/VREMSoftwareDevelopment/WiFiAnalyzer) GPL-3.0，參考產品的最小權限和離線理念，不複製程式碼或素材。尚無可確認 Modify 授權相容性的證據。
- 七個來源專案已檢查 README、Manifest 與類別目錄，未見根據檔名辨識的 LICENSE/COPYING/NOTICE；不代表已確認全部程式碼授權。下階段先逐依賴檢查再移植或自主重寫。
  - Wi-Fi-Detection-new：掃描、頻段、場勘、測速與多種敏感／網路權限；本次先獨立實作被動網路狀態。
  - phone-log-turn-people-can-understand：28 類報告與隱私遮蔽，原工程有 INTERNET；後續本機串流、限制檔案大小與遮蔽。
  - Switch-Bluetooth-Codec：來源需 Android 14+，BLUETOOTH_CONNECT；保留 Android 8 安裝基線，能力探測與不支援狀態。
  - Photo-Post-Processing：本地調色、LUT、曲線；後續非破壞性與記憶體限制。
  - Photo-Categories：README 和類別顯示調色程式，未確認真正照片分類功能，不把它當現成分類器。
  - contract-scan：含 Gemini 與 INTERNET；不得直接匯入雲端客戶名識別，優先本地掃描及 OCR。
  - ADB-Host：網路 ADB 與配對，需分離權限與使用者明確授權；不能靜默遠端命令或繞過裝置安全。暫未移植。
- 排除指定五個專案。保留 minSdk 26、原簽章、原始版本號及無收費。下一步確認本次 CI 後逐步加入有實測資料的 Wi-Fi 診斷與 bugreport 分析，再做共用介面與其他模組。尚未正式發布。
