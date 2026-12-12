# Official APK signing guard

The current installed signer must be exactly the pinned SHA-256 certificate used by CI. Checks run before Android providers and components in each app process, and in the Shizuku UserService context constructor. API 26–27 uses legacy signatures; API 28+ uses current APK signers. Missing or multiple signers and missing context are denied. No network or new permissions. Legacy Shizuku implementations without a context constructor are intentionally unsupported for privileged features.

CI checks a deliberately re-signed APK on API 26 and 35, then installs and tests the original APK. Do not change the fingerprint or signing key for routine releases. This is local tamper resistance, not unbreakable DRM: someone modifying source or bytecode can remove checks. Never distribute the private signing key. A signed APK redistributed unchanged is still accepted. This is not a purchase entitlement check.
