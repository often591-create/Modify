# v1.2.12 — AppOps 安全管控与权限事务验收
开发基线：develop/v1.2.11（ff2131435d0ed651bbb37e661c1bf4e4d5169615），versionCode 94。

## 实作
- 完整读取系统对当前应用返回的 AppOps 清单，不再只匹配固定的 15 个名称；分别呈现 UID 与软件包模式。未知、截断和混合回报不授权任何写入。
- 将可核对的可逆限制从 VIBRATE、PLAY_AUDIO 扩展为 9 个操作，包括 WAKE_LOCK、SYSTEM_ALERT_WINDOW、WRITE_SETTINGS、GET_USAGE_STATS、REQUEST_INSTALL_PACKAGES、MANAGE_EXTERNAL_STORAGE、SCHEDULE_EXACT_ALARM（按 SDK 级别显示）。
- 每个写入经单项查询、明确确认、前后台用户及 Shizuku 会话核对、安装身份与 Guard 再验证、写前日志和系统回读。仅允许 allow → ignore，不开放任意 AppOps grant、UID 写入或重设全部策略。
- 记录原值来源：明示 allow 还原 allow；系统默认 allow 还原 default。恢复时拒绝覆盖其他模式或更新/重装后的应用；原值已存在则不重复写入。
- 运行时权限：检查角色/系统默认授予和权限标记变化；执行前重新读取 dumpsys，执行后同时核对 PackageManager 与 dumpsys 的权限和标记。
- 新资源同步英文、繁体与简体中文；限制操作始终提供实际影响与原值还原模式。

## 验收
主机 JVM 策略和回归测试新增 AppOpPolicyTest、权限标志比较、指令白名单以及 UndoVerifierHarness 默认模式回读案例。
已增加 Shizuku 仪器测试，覆盖默认模式回读、WAKE_LOCK、会话不匹配拦截和真实还原。Android 构建、签名、Lint、API 26/35 模拟器结果以本分支 CI 为准；vivo、OPPO、Redmi 实机尚待测。该阶段不宣称整个工具箱或所有 OEM 权限已完成。
