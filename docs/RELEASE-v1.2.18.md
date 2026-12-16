# Development candidate v1.2.18 / versionCode 100

- Background AppOps modifications now preserve package-level versus platform-default origin; reset to default rather than writing an explicit allowance.
- Refuse UID scope, contradictory and truncated output; compare old state and package identity before mutation and verify effective state afterwards.
- Write the expected resulting mode to the durable journal. For new records restore only when current policy is the confirmed applied mode or already equals the original; refuse intervening third-party changes. Legacy records remain readable.
- Unit and fake-backend cases cover provenance, exact default verification and conflicting output. Real Shizuku fixture tests cover resetting default, verifying actual restriction and rejecting a stale undo.
- Development candidate only: no release before CI and real-device acceptance.
