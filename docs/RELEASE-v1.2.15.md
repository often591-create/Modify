# v1.2.15 — Shizuku AppOps 实机回归修复候选
API 35 模拟器上，v1.2.12 的新 WAKE_LOCK 用例在强设 default 后错误假定读取模式必可限制，首次真实权限测试拒绝这一假设。代码保留默认不明时禁止更改的安全规则；测试在独立的无代码 fixture 上先核实 default 的拒绝路径，然后明确设置 allow、读取真实状态、验证会话拦截、ignore 写入和原模式恢复，同时增加 WAKE_LOCK 正常声明。若设备未返回可核实的 allow，断言输出实际系统回复。应用诊断功能及前序修正全部保留。versionCode 97。
