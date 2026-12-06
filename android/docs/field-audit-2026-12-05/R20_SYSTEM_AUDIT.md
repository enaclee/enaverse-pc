# R20 — architecture and operational audit (70025)
Base R19 c9aa82a, build #59 green (build + two emulator jobs + accepted focused preview). The active branch is Android only; root repo name is historical. No order execution, no built-in LLM, keep Enaverse label, icon, preview application ID, existing history and M1 +60s analysis.

## Inventory and method
Exact base tree 035abcd561279b4e0a8660ddb3d30b5006db2f85: 150 main Java source files, 99 other app/src blobs (tests and fixtures as categorized by the tree inventory), C++ JNI and CMake, manifest/resources, Gradle and CI. Reviewed tree, repository rules, architecture/continuation docs, central service, feed, ingress queue, engine, scheduler, task graph, learning/quality, archive, export and selected UI paths. Added machine-generated full main-Java inventory with package/class names, checksums, LOC, lexical source dependencies and manifest components to CI reports. Existing audit retains exact class inventory and public network boundary. This is not a complete semantic manual review of every source or proven call/lock graph.

## Findings and corrective action
| ID | Finding | Action / status |
|---|---|---|
| A01 | Heavy all-market calculate() and flow maintenance share scheduling lane with 5s AutoScalp | Split fixed single-owner live, analytics and laboratory lanes; preserve calculate/maintenance ordering. Lane metrics in ZIP. Deterministic latch test. No unbounded task submissions. |
| A02 | Cold compression/SQLite copy in capture path can add latency | Move pressure compaction to analytics maintenance; only sealed older buckets; preserve source on failure. Hot replay marks a concurrent moved file incomplete. |
| A03 | Instrument identifier mismatch: dated symbols allowed by Market, rejected by AutoScalpMemory | Canonical Market.ID_PATTERN and validId for checkpoint/export/scenario/capture; dated fixture. Other legacy regex sites not all migrated. |
| A04 | Checkpoints deleted once 32 files reached | Keep inactive/delisted market checkpoints. Adaptive RAM LRU remains distinct. |
| A05 | MarketObservationArchive deletes >6h or >24k rows, 160MiB storage ceiling, table count on every append | Keep compressed indexed observations, use SQLite capacity instead of small policy cap, remove age/count delete and count scan; read queries bounded by span and row count. Existing schema/index intact. Retention regression fixture. |
| A06 | AutomaticFeatureArchive deletes old features | Verified cold copy before removal; preserve on error. |
| A07 | ScenarioEventJournal stops at 100k and counts entire table every batch | Keep exact idempotent append, disk reserve check, remove lifetime count quota and scan. |
| A08 | Documentation describes older two-lane graph and legacy limits | R20 dependency map supersedes older documents on these points. CI inventory as reusable artifact. |
| A09 | Engine monitor still encloses Store writes and copies, and ingress shares that lock | OPEN high risk: profile lock wait and move durable mutations to ordered writer with generation checks, atomic commit/replay. Do not remove locking indiscriminately. |
| A10 | Fixed ingress 1024 queue and one JSON consumer; actual prior field loss | OPEN: load-test actual bursts, measure per-stream queue wait and allocation; sharding only with ordering/reconnect safety. Do not claim extra RAM fixes throughput. |
| A11 | Cold evidence grows, offline verifier still builds in-memory join maps; no incremental export or verified all-data restore | OPEN: period-based incremental export, dedup cursor/manifest and restore staging; large archives may be impractical to send. |
| A12 | Additional research/provenance/cohort/capture quotas, historical archives, lifetime model rolling windows | OPEN: per-store retention/identity/migration audit. No removal of safety quotas without replacement. |
| A13 | Shutdown waits finite time, FGS background policy, no long duration proof | OPEN: complete producer drain admission gate and physical endurance run; Android OS can stop service. |
| A14 | AutoScalp only selected instrument, no independently established M1 predictive skill | OPEN: field logs and independent matched forecast tests. No model promotion. |
| A15 | MainActivity and Engine are large integration classes; UI currently snapshots off-main | OPEN: characterize allocation/GC and real UI jank before modular extraction; preserve public API and gesture state. |

## R20 dependency boundaries
BybitFeed -> IngressQueue -> Engine / immutable quote/book/flow snapshots -> live AutoScalp lane -> pressure append -> checkpoint -> immutable frame -> MarketChart/MarketPresentation. Analytics lane: snapshot -> Structure/LevelStudy/CrossMarket/Forecast -> generation-guarded publish; flow and maintenance remain serial on same lane. Laboratory lane: ResearchTaskGraph -> validation/regime/lifecycle/hypotheses/feature archive, resource-aware deferral. Shared Store/Engine monitor remains a contention point; no new parallel database writers deliberately introduced. Cold pressure maintenance is separate from capture; committed checksum-verified source before unlink. Observations remain in existing compressed SQLite store; ZIP includes all allowlisted current and cold data, metadata and diagnostics. Missing/stale data is explicit.

## References and acceptance
Android threading: https://developer.android.com/topic/performance/threads ; ANR: https://developer.android.com/topic/performance/anrs/diagnose-and-fix-anrs ; SQLite performance: https://developer.android.com/topic/performance/sqlite-performance-best-practices ; SQLite atomic commit: https://www.sqlite.org/atomiccommit.html ; FGS timeout: https://developer.android.com/develop/background-work/services/fgs/timeout .
Build/test all existing gates and new concurrency, retention and dated identity fixtures. Verify exact APK before field deployment. No assertion that all defects are eliminated. Full physical ARM profiling, multi-day stress, fault injection, backup restore, independent market evidence and unresolved findings are required to close audit. No APK release or package ID change.
