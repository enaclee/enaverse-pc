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

Run 69 verified 22/22. L03.2a EventRecorderTest verifies selected topic scope, file bound, increasing offer sequence, exact UTF8 payload, terminal count conservation and SHA256. These are JVM fixtures; Android physical resource cost, service/UI integration and reader tests pending.

L03.2a third fixture: oversized raw frame creates explicit gap 1,3 and footer counts 3/2/1. Hash covers footer metadata as well as payload. Candidate CI pending.

L03.2a exact-source standalone JVM: 60 synthetic scenarios, 3240 assertions passed, two exact source blob IDs in PROJECT_STATE. No Android resource or exchange completeness claim. Run 70 build passed; device gate pending.

Run 70: replay SQLite passed; assistant stale count caused one failure. Retry 71 checks exact allowlist. EventCaptureReaderTest fixtures: actual writer roundtrip, oversized gap, truncated/appended/corrupted bytes, rehashed inconsistent footer, wrong market with valid checksum, path rejection. Full CI pending.

L03.2b candidate required EventCaptureDeviceTest.actualPrivateCaptureVerifiesOnlyAfterWriterCloses uses production open/close in private app cache, rejects active file and path traversal, checks actual file/topic counters. Unit tests extended with per-topic counts. No real network capture and no SAF provider instrumentation yet.

Run 71 verified 23/23. L03.2c EventReplayTest tests prefix isolation, missing record, gap reset and snapshot recovery, trade totals, terminal reset, corrupt future suffix, malformed book and clock reversal. Candidate CI pending.

L03.2c review: independent suffix fingerprint test, ticker delta field provenance, duplicate and future trades, unsupported frame counts; required Android EventCaptureDeviceTest extended to verified prefix reconstruction. Candidate CI pending.

L03.3 DatasetArchiveTest: split boundaries, late feature, future conflict, target separation, rolling coverage vs brute-force, readback/digest and damage. Android integration test pending.

L03.4 HistoryPlanTest covers 129600 calendar minutes across 130 pages, fixed cursor/resume, listing/delivery alignment, boundaries. Network, actual multi-month coverage and physical resource measurement remain unverified. Android integration test pending.

Run 73 verified 24/24. Final L03 candidate: required DatasetDeviceTest freeze/roundtrip/late conflict/coverage; randomized 30 scenarios compare optimized sample counts against per-origin reference; no model accuracy claim. Full build and exact APK device tests pending.

L03 optional application markers: unit fixture checks paired marker, prefix before/after marker, old records without marker, invalid unpaired marker. Actual live trace pending.

HistoryPageTest checks real JSON schema parser on synthetic exact/empty/wrong identity/duplicate/out-of-window/future/nonzero retCode fixtures. Cursor is immutable; only caller advances after DB write. Not proof of actual API access.

L03 aggregate local exact-source harness: 3442 assertions passed, 500 seeded datasets, 50 binary roundtrips, 130 fixed pages, real temp-file readback/corruption. See L03_ACCEPTANCE.md for blob hashes/limitations. EventReplayTest adds deterministic diagnostic snapshot hash and partial flow coverage assertion. Final candidate CI pending.

L04: FeatureStoreTest manual returns, volatility, slope, volume, cache, late conflict invariance, empty/zero/extreme inputs, future availability. MicroFeaturesTest exact L1 microprice, explicit funding/OI changes, aggregate vs footprint quality and legacy settlement. CrossFeaturesTest economic-group breadth, gold proxy coverage, aligned rank correlation and missing basis. Required FeatureDeviceTest SQLite/frozen parity, later conflict, JSON null and metadata. Assistant allowlist includes get_features. Full CI pending.

L04 final fixtures: exact same-base quote basis and dated premium, reject mismatched base; 16-frame cache capacity and zero range/volume; isolated Engine actual live-feature caller with synthetic L1 and empty history, no network; replay micro feature suffix invariance. Final CI pending.

L05 RegimeDetectorTest: known trends/range/shock, different M1/H1, gap/wide spread/short history, two distinct closes, skipped minute reset, future conflict invariance, fixed experimental filters, zero variance and known synthetic reversal delay. RegimeDeviceTest mandatory actual SQLite immutable journal and known/confirmed timestamps, replay write rejection and market scope. Assistant tool allowlist/stopped engine check. CI pending. No real OOS quality evidence.

L06.1 candidate: IndependentValidationTest covers analytic rising/flat fixtures, missing/conflicted inputs, forbidden TEST/EXCLUDED, invariance to changed TEST rows, bounded schedule and deterministic hourly resampling. Full CI pending; no real-data benchmark run or blind OOS.

L06.2a: ProspectivePlanTest schedule, causal complete inputs and window boundaries; required ProspectiveDeviceTest persistent registration and replacement refusal. Commit crash/restart and actual outcome evidence still require L06.2b tests. CI pending.

L06.2b required ProspectiveDeviceTest: sealedEvaluationAccountsForEverySlotAndSurvivesReopen; prematureAndCorruptInputsNeverScore. Android SQLite fixture uses synthetic past records, never claims real prospective evidence. Candidate CI pending.

L06.3a: JournalValidationTest disposition and analytic loss fixtures; required JournalValidationDeviceTest joins both real table families, known/unknown outcomes and target mismatch. CI pending. No real-data skill claim.

L06.3b1: ModelInputIdentityTest value/order/time/output changes; required ModelAttemptDeviceTest immutable first status and persisted transitions. CI pending. Actual caller/fault injection, training membership and scheduled coverage tests remain.

L06.3b2: TrainingMembershipTest exact digest and forbidden overlap/test neighbor; existing required ModelAttemptDeviceTest extends persisted payload check. Migration and actual engine caller tests still required. CI pending.

Required WalkForwardDeviceTest: TEST mutation invariance and purge check, common denominator, bounded CScalp slots. Synthetic fixture, not real market skill. CI pending.

L06.3b3 required AtomicProvenanceDeviceTest: missing evidence rolls back both model families; legacy remains unknown; v6->7 migration and v7 evidence backup roundtrip. Legacy schema fixtures updated. CI pending.

L06.5 required ActualCohortDeviceTest: future plan cannot be replaced or sealed; synthetic past fixture covers all 288 slots, exact proof and one outcome, immutable seal/reopen. No claim of live model skill or actual successful runtime confirmation until observed.

Integrated gate: CI 89 compile failure fixed; CI 90 failed only BuildIdentityDeviceTest old schema text (34/35 passed), actual Store schema assertion updated to v7. CI 91 independent walk-forward passed. Combined candidate includes future VALIDATION mutation check, exact build identity, all existing tests. Combined CI pending.

Required MultiMarketDeviceTest: fixed catalog roundtrip, late peer and future candle excluded, TEST decision refused, scheduled denominator, corrupt checksum rejected. Synthetic test only; full live parity and actual predictive skill not established.

L06 hardening: HistoricalSampleGateTest rejects late historical peer, late training label and future sample; existing walk-forward/multi-market instrumentation still required. CI pending.

ValidationStatisticsTest covers neutral boundary, missing class, temporal grouping of simultaneous observations, insufficient intervals and deterministic block resampling. Candidate CI pending.

Required FrozenHoldoutDeviceTest: future TEST price mutation leaves fixed coefficients identical, altered frozen model rejected, full denominator, sealed reopen, overlapping TEST across horizons refused. Synthetic only, CI pending.

ActualCohortPlanTest fixed extended schedule and tampered bounds; required ActualCohortDeviceTest migrationRetainsOriginalSchedule, new 672-slot registration and existing 288-slot seal. Candidate CI pending.

Extended required FrozenHoldoutDeviceTest checks corrupted sealed payload rejected and history reports CORRUPT. AtomicProvenanceDeviceTest checks local integrity report and rejects corrupted training membership. No test waiver. CI pending.

FrozenHoldoutDeviceTest also checks report JSON roundtrip/recomputed metrics and a forged aggregate with matching new SHA-256. Existing test remains required.

AtomicProvenanceDeviceTest extends capacity estimate insufficient-history check. Candidate CI pending.

L07.1 required ModelLibraryDeviceTest: deterministic golden constant response, artifact roundtrip and corruption, future label rejection, OOD and cutoff refusal, actual research DAG TEST mutation invariance and paired denominator/purge. Synthetic fixtures not market skill. CI pending.

Required ScalpV2DeviceTest: actual fit and analog predictions on synthetic matched inputs, K trials, no TEST mutation impact, training cutoff, quantile order, delayed peer rejection, bounded full denominator. CI pending.

ScalpV2DeviceTest now requires six inner trials per variant and valid selected weight, fixed baseline shape. CI pending.

Required RegimeForecastDeviceTest: actual M1/M15 forecast on synthetic trend, common scored denominator, fold hash/purge checks, TEST mutation invariance and late input refusal. CI pending.

RegressionFamilyDeviceTest constant-response golden, TEST mutation invariance and common denominator, direction class. CI pending.

Required FlowAblationDeviceTest tests actual matched ridge fit, lag, TEST mutation invariance and missing flow abstention. CI pending.

VolatilityRangeDeviceTest flat-volatility and no-hit golden, TEST mutation and denominator; missing class undefined balanced accuracy. CI pending.

Required ResearchRegistryDeviceTest verifies unique entries, advanced-model gate, shared archive protocol binding and immutable result reuse; RegressionMathTest nonconstant analytic ridge/Huber slope and constant pinball approximation. Combined CI pending.

ModelArtifactScopeDeviceTest required: maturity, scope, checksum, shape/quantile rejection. Existing regression/flow/volatility fixtures now exercise restored artifacts. CI pending.

Existing ScalpV2DeviceTest now checks artifact digest and exact sample count; Forecast regime fixtures exercise restored conditional group membership. Combined CI pending.

L08 required CalibrationDeviceTest interval rank/temperature, future-label rejection, empty metrics, actual DAG and contribution reconstruction, TEST isolation and late input refusal; ForecastDecisionGateTest numeric/time/model/market/context rejection. CI pending.

Required FamilyIntervalAuditDeviceTest proves later-outcome mutation cannot change early expansion, later coverage changes, insufficient sample all-horizon refusal. CI pending.

Required HypothesisEngineDeviceTest planted volume effect / null outer, TEST mutation and missing sources; HypothesisJournalDeviceTest durable dedup, reopen, cooldown and actual new-window retest. CI pending.

HypothesisSchedulerTest validates monotonic polling/cooldown guard; actual persisted retest exercised by HypothesisJournalDeviceTest. Physical automatic cadence not tested yet.

HypothesisJournalDeviceTest additionally checks actual replication output and no recursive queued job. CI pending.

HypothesisEngineDeviceTest matchedLeadLagControlsFixedFactor: planted peer lag with common factor, train-only choice, matched outer denominator, late factor refusal. CI pending.

CI128 runner passed all 58, checker package mismatch corrected with qualified class identity and package self-tests. Final CI pending.

L10 required LifecycleStudyDeviceTest causal maturity/TEST isolation, frozen later-window insufficient evidence, controlled feature/skill/coverage drift and delayed labels; ModelLifecycleDeviceTest failed candidate restart, duplicate, stale revision, blocked promotion and interrupted training reservation. ChampionChallengerTest fail-closed revision/production. CI pending.

Final L10 required fixtures: exact numeric training replay and tampered-label refusal, unknown input telemetry vs observed missingness, nominal block gain-change diagnostic, research comparator gate, actual isolated SQLite CAS/revert/reopen. CI pending.

ExperienceTest retains nonoverlap and now checks unknown lineage, insufficient short sample and controlled versioned 14-day deterioration. CI pending.

L11 IngressQueueTest verifies overflow quarantine, unaffected channel order, next-generation recovery, oversize, shutdown and exact bounded percentile behavior. CI pending.

Required PerformanceFixtureDeviceTest burst/slow-consumer loss accounting, native parity on fixed workload, queue bounded concurrency and shutdown. Timing logged, no hardware-independent pass threshold. Physical ARM and full replay stress outstanding.

ResearchTaskGraphTest verifies actual ordered invocation, optional resource deferral and dependent memory skip after research error. CI device benchmark log retained. CI pending.

Required WorkspaceDeviceTest actual MainActivity navigation, preserved chart instance, offline state labels, actual filtered SQLite journal and unknown/conflict fixture. UiAutomation screenshots market-offline/research/history required in device-test artifact. CI pending.

WorkspaceDeviceTest scalpWorkspaceOfflineAndLocalNotes: actual offline CScalp workspace screenshot, real quote comparison/refusal, persisted isolated user note and invalid note refusal. Four actual APK screenshots required. CI pending.

ResearchTaskGraphTest adds deterministic mid-cycle hard pause, invalid/throwing budget refusal, recovery and InterruptedException flag restoration. History form usability follow-up needs emulator/manual verification; CI pending.

L13 groundwork: required AssistantMemoryDeviceTest.actualContextExclusionsRecoverOmittedRecentAndOversizedTurns checks actual SQLite selection, char cap gaps, oversized excerpts, no duplication of included turns, profile separation and preservation; actual prompt and search_memory caller use same selection. New CI pending.

Required ModelAttemptDeviceTest.filteredStatusHistoryIsObservedNotScheduled: real SQLite filtering, duplicate status, same-minute transition, other market/family, time cutoff, invalid filter, unknown missingness. Actual History UI caller wired; physical UI test pending.

Owner retirement: historical assistant test entries above are archival, no longer applicable. Dedicated chat-only tests removed; mandatory ArchiveQueryDeviceTest preserves archive pagination and SQL rejection regression. WorkspaceDeviceTest verifies absent chat navigation/manifest activity and legacy workspace fallback. All other analytical tests retained. New CI pending.

Post-removal: StoreDeviceTest migrated to archiveRows without changing its assertions. FeedTelemetryTest and DerivativeStateTest assert native observations instead of removed chat serialization; status history tests now verify build matching and mismatch. CI pending.

L14.1–2: DatasetArchiveTest.exportVerifiedRetainsExactIdentityAndRejectsDamage verifies actual binary roundtrip, checksum mismatch, wrong identity, traversal and source preservation. Standalone research-pc Gradle test exercises exact shared Java source reader/replay/evaluate, corrupted data and TEST replay refusal. CI builds independent worker; physical device parity still pending.

L14 train-only: PC ResearchCliTest asserts actual matured TRAIN fit, exact membership boundary, TEST mutation invariance of training SHA/coefs, dataset SHA changes, insufficient samples produce null artifact, build identity format. No signed import or market evidence. CI pending.

Owner override: previous PC tests are retired with the worker. Required Android ModelLibraryDeviceTest.trainOnlyOnDeviceExcludesTestAndRefusesEmpty verifies real shared trainOnly implementation, exact training membership/embargo and TEST mutation invariance, insufficient samples null. Prior Android archive export test retained. CI pending.

L14 local dataset-bound verification: required LifecycleStudyDeviceTest.datasetBoundVerificationRejectsSelfConsistentWrongTraining; actual ModelLifecycleDeviceTest.restartAndBlockedPromotionRace verifies private dataset readback, exact candidate reconstruction, missing source refusal and unchanged champion. No independent predictive proof. CI pending.

L14 follow-up: required restartAndBlockedPromotionRace also verifies validation-inclusive local audit and rejects altered registry build before restoring original metadata. CI pending.

L15 AppUpdaterTest checks redirect allowlist, scheme, port, credentials, deceptive host, missing Location, tampered/short bytes; release_manifest.py --self-test validates deterministic metadata and rejects bad identity. Actual network download, signed APK upgrade and physical evidence OPEN. CI pending.

CI158 successful build and required emulator suite. L15 next: actual Node24 pinned actions, CI mirror consistency and Android-only source guard; compiler warnings now show exact locations. New CI pending. No warning suppression, no skipped mandatory tests.

CI159 passed build/lint/device suite; no Node20/setup-java warnings or Maven 429 in actual logs. Detailed javac exposed 19 existing deprecation diagnostics. Replaced direct system UI flags/inset getters with existing AndroidX Core WindowCompat/InsetsController/ViewCompat; system bar + cutout protection in both orientations; Android 13+ native Back callback registered only for internal navigation; old Android 8–12 Back and pre-35 color setters retained in narrow compatibility methods; PackageInfoCompat version and isolated API26–27 signature fallback, exact signer comparison unchanged. Existing required workspace instrumentation now sends real Back from History and checks chart restoration. No global warning suppression, no raised minSdk, no new dependency. Third-party emulator Buffer/unmap warnings remain upstream. New CI pending, actual API26/27/physical gesture and cutout checks open.

CI160 green on ca487a1: build, lint, required Android tests; no javac warning annotation in build log. L08/L10 follow-up: one canonical six-bar feature and source identity construction for calibration and lifecycle, no numerical model change. Development calibrator validates protocol, model identity, ordered non-overlapping schedule/count, label maturity and reproduces stored scored calibration predictions from feature values; rejects altered calibration fit. OOS admission, shadow registration and research reference/rollback require exact frozen source replay (canonical local dataset); OOS result calibration must match the recalculated stored TRAIN/VALIDATION evidence, including cached shadow load. Explicit L14 reproducibility avoids duplicate fitting by comparing all deterministic report fields and restored artifact against one source evaluation. Old schema and report format unchanged; no production authorization, no generated market evidence. Mandatory device regression for altered expansion/prediction/scope/schedule. Physical and future data acceptance still open; new CI pending.

L11/L12 follow-up: preflight normal DeviceBudget for optional heavy on-device studies (model library, calibration, regimes, walk-forward, holdout, flow/multimarket, hypothesis and lifecycle training/OOS/sealing/reference operations), before reserving or writing evidence. History/report reads and backups remain available; this is admission control, not continuous thermal monitoring. Cooperative cancellation now stops remaining DAG nodes for that cycle and allows subsequent cycles without fabricating completion; unit regression added. Lifecycle fit UI reports actual calibration sample count, measured expansion, research-only status and explicit unconfirmed future coverage. No new worker, dependency, schema or PC path. CI pending; physical ARM, continuous workload, SQLite writer decomposition and real calibration remain open.

Owner mobile UX revision: three visible tabs Market/Export/Settings; M1 CScalp automatically active with selected market and running analysis, no LIVE button (double tap resumes current chart). Main screen concise observed movement, guarded scenario, actual execution histogram with partial/gaps, native chart overlays. Research/history preserved as secondary tools in Export; backup/restore buttons removed, databases retained. Unified user-initiated ZIP to Android document picker, stopped-maintenance consistency guard, explicit allowlist all local market DBs plus WAL and known completed archives, per-entry SHA and readback SHA, 512 MiB input cap; no personal notes or login material, no fake data, no network transmission. Physical UX and actual data quality pending. CI pending.

Follow-up UI/ZIP acceptance: removed unused Activity backup/restore entry points (existing tested data codecs preserved; no deletion or migration). Required emulator fixture creates isolated SQLite DB, checks exported database opens and reads the actual row, all manifest entry hashes/size, excluded pending and login files; navigation screenshots use actual secondary research/history panels and Back returns via Export. ZIP refuses hot rollback journal and only copies known archive suffixes. CScalp UI distinguishes +5m historical screen from unverified +1m trajectory. Source snapshot text and actual DBs/reports, not rendered chart PNGs. CI pending.


Android candidate CI run 12 (8e1735c) built successfully and API26 passed, but API35 ran 71 tests with two viewport assertions failing. The test scrolled to the bottom of the entire market workspace (past the chart). Changed revealChart to scroll directly to the measured descendant rectangle and verify visibility on the UI thread after layout idle; retained the >= half-chart criterion and actual screenshots. No test skipped or weakened, no product/model/data changes. Reverification required on both API levels.
