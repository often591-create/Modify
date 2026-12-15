# Modify v1.1.32（开发中，未发布）

基于 integration/modify-suite 95c03f3（v1.0.9/29）加交接包累积补丁（2200–0400，31 个文件）。
本文件随开发持续更新，只写已经实际验证的内容；未发布前不构成发布说明。

## v1.1.32 changes
- Removed screenshot/recording and simulated tap/swipe.
- Network diagnostics replaced by Wi-Fi analysis (nearby networks, channel crowding, suggested channel, security check); adds Wi-Fi state, scan and location permissions.
- Bug report: analysis engine from the phone-log project (large ZIPs, general/professional modes, raw data viewer); report text is Traditional Chinese; 64-bit only.
- System monitor shows plain-language summaries; raw data stays in the detail view.
- Ultra dark appearance (from 1.1.23).
- CI: releases from main reuse the APK already tested on the integration branch (no second build).
- Removed the ultra-dark appearance theme.
- Extra dim (极暗模式) now draws its own black layer (darker than the system extra dim), no Shizuku grant needed; quick-settings tile and notification switch.
- New personal brightness: light-sensor auto brightness with a darker starting curve that learns from manual changes; overall darkness slider.
