# Development candidate v1.2.23 / versionCode 105

Add a foreground network traffic monitoring topic with independent bounded scheduling, actual monotonic receive/transmit deltas, cumulative counters, and explicit unavailable/warming states. Prefer shell /proc/net/dev when available; fall back to Android TrafficStats device totals without Shizuku. Do not sum overlapping VPN/interface counters or label them as billing or per-app traffic. Dropped connections, source changes, missing/new interfaces, counter resets and invalid sample timing invalidate rates. No packet content, no network requests, no background monitoring.

Also fix a CI-discovered downloader request cancellation race. HttpURLConnection disconnect may throw a runtime exception while response headers are pending; a stopped request now reports InterruptedIOException and the cause, while non-cancellation runtime failures remain visible. Cleanup cannot mask the cancellation result. Add deterministic concurrent-close regressions without relaxing the real server timeout test.

Host tests verify rate math and malformed data; Android monitor tests must observe the new topic updating with/without Shizuku. Existing OEM limitations remain explicit.
