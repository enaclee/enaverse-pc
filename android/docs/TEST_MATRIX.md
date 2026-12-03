# Test matrix
Baseline run 58: unit/lint/native checks pass; 15/15 device tests confirmed, exact app/test artifact pair; no signed release. Test APK not production signer.
| Scope | Path / caller | Positive / negative evidence | State |
|---|---|---|---|
| Baseline preservation | tools/check_baseline.py / CI | full git tree, missing-path rejection and changed-path detection | CODE_READY |
| Installed identity | BuildIdentity / MainActivity, Engine, AssistantContext | BuildIdentityDeviceTest requires expected SHA and debug variant | CODE_READY |
| Native/feature parity | NativeAgentsTest, CrossCacheTest, NativeDeviceTest | ties, nonfinite, feature parity and native vs reference | baseline verified |
| Storage | StoreDeviceTest / Store, ResearchBackup | v1–v4 migrations per existing fixtures, corrupt/empty/nonempty backup, journal invariants | baseline verified; new lineage absent |
| Assistant | AssistantLoopTest, AssistantMemoryDeviceTest, AssistantRuntimeDeviceTest | duplicate calls, incomplete streams, profile scope, pagination | baseline verified; real authenticated tool roundtrip unverified |
| Forecast | CoreTest, ScalpTest, ExperienceTest, HypothesisTest | synthetic fixtures and historical method guards | technical baseline only |
| Live feeds | Book / BybitFeed | extend stale/clock/ACK/reconnect/status fixtures in L01 | pending live trace |
Commands: python3 android/tools/audit.py; python3 android/tools/check_baseline.py; python3 android/tools/check_instrumentation.py --self-test; cd android && bash tools/gradle_ci.sh :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug. Emulator runs exact hashed APK pair. Full Android CI is authoritative; local javac fixtures cannot substitute.

L01.1: DerivativeStateTest (3 tests): missing delta field, invalid numeric input, out-of-order sequence/time, snapshot missing fields, disconnect, distinct TTL, JSON null on stale. Actual caller path: BybitFeed.message -> Engine.ticker -> View -> UI and AssistantContext. CI pending. No claim of live trace verification.

L00 candidate run 59: full build, Lint, ABI/zip alignment and exact APK emulator test successful, including installed SHA. Signed release skipped. Manual instrumentation requires expected_sha argument for CI identity assertion.

L01.2: QuoteClockTest (4 fixtures), existing CoreTest book/OFI and ScalpTest quote freshness retained. Actual path: BybitFeed.message -> Engine.topBook/book -> TopBook/Book -> Quote.prefer/age -> MainActivity, MarketChart and AssistantContext. Clock and sequence fixtures are synthetic, not captured market evidence. CI pending.

L01.2 review adds fifth QuoteClockTest fixture: single-depth repair marks the sequence generation unknown; even matching seq does not override publication time. All previous cases retained.

Run 60 completed successfully (16/16 Android tests), JVM/Lint/ABI passed. L01.2 local standalone JVM assertions 19/19, exact source blob IDs in PROJECT_STATE; not a full Android integration or live test. L01.2 CI still required.

Run 61 verified (16/16). L01.3 FeedTelemetryTest: ACK vs receipt vs application, negative wall delta and null JSON, independent repair/disconnect, lifetime counters, timeout and request ID isolation. Actual integration BybitFeed -> Engine -> View/UI/AssistantContext. Candidate CI pending; no live capture.

L01.3 follow-up: FeedRepairPolicyTest two fixtures (42-topic fairness across pulses, cooldown/eligibility/reset); full operator vs compact assistant diagnostics assertions. CI pending.

Run 62 passed 16/16. L01.4 InstrumentRegistryTest: exact category/symbol, duplicate/missing, decimal preservation, retained failed/empty result, known non-trading/delivery gate, stale monotonic timestamp and invalid precision. Actual caller BybitFeed.refreshInstruments -> Engine -> View/UI/AssistantContext and publication gates. Candidate CI pending.

Run 63 passed 16/16. L02.1 new required observedLineageAndConflictsSurviveBackup checks source times, as-of exclusion, immutable canonical, conflict count, backup roundtrip, legacy unknown. Existing v1/v3 migration and legacy backup tests retained with schema 5 expectation. Candidate CI pending.

Run 64 failed Java compilation (ResearchBackup duplicate local n); corrected in separate commit. No Android tests ran. Retry required.

L02.2a candidate: PredictionGateTest malformed ranges/time and StoreDeviceTest.publicationGateAppliesToBothModels missing/mismatched/late/conflicting anchors, preexisting target, accepted valid and duplicate rejection. No schema migration for gate. Run full Android tests before marking verified.

L02.2a standalone exact-source JVM 30103 assertions and SQLite 11 assertions passed locally. Boundary and nonfinite fixtures carried into JUnit. These are synthetic checks only. Run 65 build successful, emulator pending; gate candidate not yet promoted.

Run 65 verified 17/17 Android tests. L02.2b candidate: observedOutcomesAreAtomicAndRetainRealTimes (both families, delayed receipt, conflict before/after resolution, terminal mirror, backup roundtrip); migration5DoesNotInventLegacyOutcomeTimes (v5 migration, repeated old bar, v5 backup import). All prior tests retained. Candidate not yet CI verified.

L02.2b local SQLite 3.46.1: 16/16 synthetic assertions on reconstructed production SQL, including restore relationship validation and timestamp CHECK; no Android runtime claim. Device tests also assert conflict quarantine in score/experience and known-vs-unknown counts.

L02.2b device test includes forced SQLite abort in second journal, checks atomic rollback of both families, preserved canonical bar, and retry with original receipt. No new runtime trigger.

L02.3a candidate: ResearchLedgerDeviceTest.evidenceBackupRoundtripAndRejectDamage tests exact history, truncated/damaged rollback, nonempty refusal, post-restore deduplication. MainActivity stopped-analysis maintenance path wired; Android CI pending.

Run 66 verified 18/18. Evidence archive test extends checksum corruption with rehashed inconsistent graph; no CI claim for L02.3a.

Run 67 verified 20/20. L02.3b MemoryCipherTest random envelope, authenticated roundtrip, wrong password, corruption, truncation, short password. AssistantMemoryDeviceTest.encryptedBackupIsProfileScopedAndTransactional tests profile isolation, notes consent, semantic rollback after valid encryption, no overwrite, time/order, other-profile preservation, notes-free restore. Candidate Android CI pending.

L02.3b exact-source local JVM verification 22/22 assertions, blob 025d9ddffd3118820d30def24315716a9b8b8892. Not Android security proof. Picker profile binding added; Android CI required.

Run 68 verified 21/21. L03.1 ReplayWindowTest covers immutable inputs, stable hash after future evidence, quality partition, missing tail, duplicate/outside bounds. StoreDeviceTest.replayUsesOnlyDecisionAvailableBars exercises real SQLite join, exact cutoff, late and unknown rows, conflict before/after, market isolation and future-decision refusal. Candidate CI pending.

L03.1 device fixture also checks stored inactive market catalog, lexical cursor and retained historical rows. Candidate CI pending.

L03.1 local verification: 59/59 exact-source JVM assertions (compile-only JSON stubs, no JSON execution) and 10/10 SQLite synthetic checks (reference predicates; not Android). Query plan uses PK on each of three joined tables. Android CI still required for new layer.

Run 70: 22/23 device tests, failed stale tool count. Replay fixture passed. Exact allowlist and stopped-engine argument regression added; retry pending.
