# Development candidate v1.2.20 / versionCode 102

System-package per-user install/removal transactions now bind the underlying system APK's package, UID, version, update timestamp, base and split code paths and current signing certificate digests. The identity deliberately excludes per-user first-install timestamps, which can change when restoring a system app. Unreadable or changed identity blocks mutation/automatic recovery.

The journal records the original install and explicit enabled state, plus confirmed applied/intermediate states. Recovery checks the same underlying APK, current user, guard, connection and expected state before each inverse; interrupted transactions with ambiguous state refuse further writes. Legacy package-name-only system removal/installation inverses are no longer automatically replayed. No actual system package is modified by the integration identity test.

Development candidate only. Real OEM recovery acceptance remains required.
