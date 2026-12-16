# Development candidate v1.2.21 / versionCode 103

- Each reviewed base APK and split is bound to its exact byte length and SHA-256 while preparing the archive.
- Shizuku sends the reviewed byte count through a reliable pipe, hashes the actual transferred bytes and waits for the producer's verified completion before committing the Android install session. Same-length changes, shortened/grown files and cancellation prevent commit; uncommitted sessions are abandoned where the original service remains available.
- Android's normal installer path also rechecks the complete reviewed APK, size and digest before granting its URI. The external installer remains responsible for its own signature and commit validation.
- After Shizuku returns success, PackageManager must confirm the expected installed package and version for user 0. No successful result is inferred from command output alone.
- Host read/transfer mutation tests and an actual Shizuku fixture test mutate the final byte during transfer and verify no commit and observed session abandonment. OBB transaction integrity and external installer URI lifetime hardening remain separate work.

Development only; not a release.
