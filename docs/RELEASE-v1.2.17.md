# Development candidate v1.2.17 / versionCode 99

- Add continuous foreground PSS diagnostics using the existing package-bound Shizuku probe. The next query starts no earlier than five seconds after a completed read; no parallel or background polling.
- Keep up to 60 monotonic samples and report last 10, min, mean and max; missing processes count as gaps, not zero. Stopping, pausing, service identity change or failed query invalidates late results.
- Keep the in-flight guard until the stale read returns; rapid stop/start cannot create an unbounded queue.
- Correct fixture permission expectations after adding WAKE_LOCK. Require a live UserService at the memory probe and capture bounded fixture diagnostics if parsing fails. Verify stale-session refusal precisely; add live monitor cancellation and offline disabled-control smoke tests.

Development only: no main merge or release until all CI passes, plus real-device acceptance.
