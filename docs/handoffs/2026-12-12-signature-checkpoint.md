# Modify 開發交接規範與檢查點

## 強制流程
每完成一個主要階段、模組或可獨立驗證的修復，先提交程式碼到獨立開發分支，再更新交接文件；不要等到整個專案完成。中途遇到阻礙也保存檢查點。下一次工作先讀最新交接與 Git 實際狀態，避免重做。

每份交接記錄包含：日期、分支、基準及實作 commit SHA、修改檔案、已完成與未完成項目、測試指令與結果、CI run URL、已知風險、回退方式、下一步。區分已實作、已驗證、待驗證及發布狀態。不可記錄私鑰、token 或敏感使用者資料。不得為了存檔而跳過安全關卡或發布未驗收版本。

建議路徑：docs/handoffs/YYYY-MM-DD-stage-name.md；以 Git 提交保留歷史。每階段確認遠端提交成功，CI 狀態若仍執行中則明確標示，完成後補記結果。

## 初始檢查點：正版簽章保護
- 正式基準：v0.96，main 49fb42008dfd9be2625e900915196bff04e687c6。
- 分支：feat/official-signature-guard。
- 實作提交：b274041c795f4a6b1d7ab5184190206b0b797562。
- 測試修復提交：1082a982bedf383e02aa051b1393abad6951a1f8。
- 原 CI 48986696602：APK 編譯成功；API 26/35 各 43 項測試中一項失敗，原因是舊測試使用無 Context 的 ShellService。修正測試以驗證拒絕行為，並使用正式 Context 測試舊路由。
- 修正後 CI：https://github.com/often591-create/Modify/actions/runs/48988987718 （最後觀察為執行中，需重新查證）。
- 尚未合併或發布；簽章防護不能保證抵抗修改程式碼後重建。
- 七個來源專案僅完成工程目錄盤點，未移植；下一步先確認簽章 CI，再建立整合分支與模組介面。排除 Apple-TV-xiaomi-TV、clock、Check-in-Records、Auto-dial、keyboard。
