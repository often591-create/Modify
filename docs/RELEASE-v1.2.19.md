# Development candidate v1.2.19 / versionCode 101

Correct the old Android smoke test that assumed an untouched AppOps policy must be restored to explicit allow. Verify the pre-operation origin, durable inverse, actual applied mode and exact reset; exercise unrestrict only after establishing a restriction. This preserves the v1.2.18 behavior rather than loosening its checks.
