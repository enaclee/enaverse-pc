# R23 — scalable attempt journal and isolated recovery trial (70028)
Base R22 e9ab4e2, CI #62 passed required build and both Android emulator suites. No changes to the minute AutoScalp formula, existing learning payload schema, package or launcher.

## Journal
- ModelAttemptJournal schema 2 -> 3: add index (m, observed) used by observed-time history. Preserve all prior rows, membership payloads and primary key. Migration supports v1 -> v2 -> v3.
- Remove fixed 100,000 attempt rows and 32 MiB membership lifetime quotas, and full-table count/sum scans before insert. Use filesystem free-space guard (256 MiB reserve), retain exact first-status identity and atomic batch/membership commit. Actual disk-full errors can still occur; no pruning. This does not remove independent legacy publication provenance or cohort quotas.
- Release in-memory first-status suppression on failed or interrupted sidecar write, so later same-slot observations can be recorded. Does not recreate the exact lost first observation; existing failure counters remain, status exported to ZIP. This is not a durable outbox. Cohort and sidecar remain separate transactions.
- Migration fixture verifies row survives schema upgrade and query planner uses observed-time index.

## Isolated recovery trial
`python3 android/tools/verify_recovery.py ENAVERSE.zip --max-gib 4` (adjust local resource budget; optional --full).
- Verify manifest inventory and every entry SHA256 and length before examination. Trial-open only fixed allowlisted SQLite databases and matching WAL files, one scratch pair at a time; original ZIP and live data not changed. No user-controlled extraction paths, no SQL from archive contents.
- Check SQLite quick_check or integrity_check, table inventory and schema version. Validate all cold segments' bounded gzip, length, SHA256; verify learning checkpoint outer identity and payload hash. Missing DBs and manifest exclusions remain explicit.
- CI fixture uses a real SQLite WAL containing a committed table, checks orphan WAL and checkpoint identity mismatch. Existing app fixtures retained.
- This is offline recovery readiness, not a phone restore operation. No automatic import into installed app. No claim that all databases are complete, binary learning state is semantically valid, or version migrations all proven. A production restore must verify schema compatibility, preserve current install backup, stage and atomically switch with rollback, and test on physical hardware.

## Open work
Legacy publication atomicity / Engine->Store contention remains; do not move journal write without a versioned prospective admission contract. Other research limits, true incremental exports and on-device staged restoration still open. Full archive can grow beyond upload limits; verifier has explicit local size budget. Long-duration physical profiling and independent M1 forecast qualification still required.
