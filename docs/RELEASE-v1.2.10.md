# 特殊访问检查 · v1.2.10 开发版

进入 **专业模式 → 权限中心 → 特殊访问**。选择访问类别，查看声明过这项权限的应用。可用名称或包名筛选，也可选择包括系统应用。这里会列出只声明特殊访问、未声明常规权限的应用。

| 类别 | 应用声明 | AppOps 操作 | 支持的系统 |
| --- | --- | --- | --- |
| 安装未知应用 | REQUEST_INSTALL_PACKAGES | REQUEST_INSTALL_PACKAGES | Android 8 起 |
| 悬浮窗 | SYSTEM_ALERT_WINDOW | SYSTEM_ALERT_WINDOW | Android 8 起 |
| 修改系统设置 | WRITE_SETTINGS | WRITE_SETTINGS | Android 8 起 |
| 使用情况 | PACKAGE_USAGE_STATS | GET_USAGE_STATS | Android 8 起 |
| 所有文件 | MANAGE_EXTERNAL_STORAGE | MANAGE_EXTERNAL_STORAGE | Android 11 起 |
| 精确闹钟 | SCHEDULE_EXACT_ALARM | SCHEDULE_EXACT_ALARM | Android 12 起 |

在主用户连接 Shizuku 后，点击「读取本页策略」。每页最多 8 个应用。换页、切换筛选、断连或离开页面会停止后续查询。所有结果只用于本次查看，切换回来需要重新读取。

系统默认、未查询和无法核实会分开显示。AppOps 的值只是系统策略的一部分，还可能受到设备管理、应用角色和厂商限制。系统可通过其他机制提供相同能力，例如采用其他闹钟权限的应用不会出现在精确闹钟声明列表中。最终状态以系统设置为准。系统不支持单应用入口时可能打开设置列表或应用信息。

本页不写入 AppOps，不自动请求新权限，也不会把特殊访问状态加入常规权限的对比基准或 CSV。有关常规权限收回和恢复，请参阅[权限中心](RELEASE-v1.2.9.md)。
