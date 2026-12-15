# Modify v1.1.35

Removes the personal brightness feature and the extra dim feature completely (code, strings in all locales, manifest entries, permissions SYSTEM_ALERT_WINDOW, WRITE_SETTINGS, FOREGROUND_SERVICE_SPECIAL_USE, host tests). Keeps the v1.1.33 file integrity center. Not a public release by itself.

v1.1.49 ports the whole Wi-Fi-Detection-new app (package app.wifianalyzer, 69 source files) into Modify as com.often591.modify.wifi: home diagnosis, Wi-Fi, site survey with floor plan and PDF report, cell networks, tools (ping, traceroute, DNS, ports, MTU, IPv6, speed test, LAN devices, download mode), monitor/record/observe/download services, SQLite storage and backup. Resources are prefixed wd_. It replaces the earlier partial Wi-Fi analysis screen. New permissions: READ_PHONE_STATE, WAKE_LOCK, RECEIVE_BOOT_COMPLETED, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, FOREGROUND_SERVICE_LOCATION, FOREGROUND_SERVICE_SPECIAL_USE. Cleartext HTTP is allowed because the source app probes and downloads over plain HTTP. Ported unit tests run through gradle testDebugUnitTest.

v1.1.49: professional mode now lists every standard-mode module (converter, installer, photo grading, integrity, Wi-Fi, Bluetooth, bug report) below its own groups, so no mode switching is needed. The Wi-Fi analysis header shows live download and upload speed as numbers, two line charts (last two minutes, Mbit/s) and session peak and average. The numbers come from the phone's own traffic counters, not from a speed test.

v1.1.49 adds three modules, usable in both modes. TV remote and auto redial are the Kotlin sources of the Apple-TV-xiaomi-TV and Auto-dial repositories (packages com.often591.modify.tv and .autodial; their keystore files were not copied; their on-screen texts are still Chinese only). Landscape clock is new (the clock repository only holds an empty README). New permissions: CALL_PHONE, USE_FULL_SCREEN_INTENT, SYSTEM_ALERT_WINDOW, VIBRATE, CHANGE_WIFI_MULTICAST_STATE, TRANSMIT_IR. Bouncy Castle comes in through pdfbox-android (no new dependency).
Auto redial: the default-phone role needs Android 10 or newer; on older Android the page opens but redial cannot be enabled.
Auto redial no longer asks for permissions or the default-phone role when opened; it asks when the user starts a call.
The native log engine is compiled with -Wall -Wextra again (warnings were fully disabled before).
v1.1.49 cleanup: the Wi-Fi part no longer asks for a second simple/professional mode, live-speed charts are taller with fewer grid lines, and the auto redial and TV remote texts are Traditional Chinese.
v1.1.49: the clock fills the whole screen with auto-sized digits, shows seconds by default, with a large date line below.
v1.1.49: auto redial removed (code, permissions CALL_PHONE, USE_FULL_SCREEN_INTENT, SYSTEM_ALERT_WINDOW). The bug report page now shows a short reason code when a file cannot be read.
v1.1.49: bug report ZIPs that keep the report text inside a sub-folder are read as well.
