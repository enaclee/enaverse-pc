# R19 — long-term evidence and adaptive cache (70024)
Base R18 48d685b, build #58 passed both device jobs. No change to prediction horizon or automatic execution.

## Contracts and dependencies
1. Market feeds -> immutable sampled observation -> AutoScalp calculation -> raw journal append -> committed learning checkpoint -> chart. Missing data remains missing.
2. Hot pressure/quality files -> cold SQLite evidence (gzip, exact raw length + SHA256, stable source ID) -> verify committed copy -> remove hot duplicate. If copying fails or identity conflicts, leave source intact and report failure. Cold tier has no automatic age/count deletion. Migration occurs incrementally, not a blocking full rewrite.
3. Learning checkpoint -> verify identity/version/checksum -> bounded live model. After >7 days retain fitted rows but discard old calibration and recent monitor; new observations required before interval display. Do not equate historical training rows with current market validity. Existing checkpoint binary schema remains compatible.
4. Resource policy selects inactive learner cache size 2/16/32 from real available RAM and JVM heap headroom. LRU only, no alteration of forecast training window or stored history. More RAM is not inherently more predictive power.
5. User export -> stop producers -> include hot, cold, learning and prior diagnostic files in allowlist -> streaming ZIP -> SHA256 verification -> publish. No fixed 512 MiB raw export quota; actual free-space and manifest entry safeguards remain. Local analyzer reads verified compressed cold segments; larger ZIP requires explicit --max-gib. All paths remain read-only analysis, no credentials.

## Tests
Device fixture verifies cold copy before removal, repeated identical move and conflicting content rejection; ZIP contains cold DB. Unit fixtures check old checkpoint warm-start without stale calibration and resource capacity boundaries. Existing tests remain mandatory.

## Scope / remaining
No absolute infinite storage, no guarantee months-long operation until endurance tests. R19 preserves pressure and quality history from this revision; data already deleted by earlier retention cannot be recovered. Other archives (minute L50 snapshots, event captures, research datasets, forecasts) retain their own prior retention/quotas and need separate migration audit. Cold archive not automatically replayed into live model; raw data can support future offline research. Full ZIP may become too large to upload; next step incremental verified exports and backup/restore across device replacement, schema migrations and multi-week endurance tests. Cold database itself grows with evidence and low disk stops new capture rather than deleting old evidence. User must retain enough disk and external backups. No claim independent prediction skill.
