# L03 — aggregate acceptance evidence
Baseline 45151aac99a76c56fc44e2788592510cdec88d21. Scope: D09–D11, M02 (source layer only). No trade execution, no model accuracy claim.

| Requirement | Implemented | Evidence / remaining gate |
|---|---|---|
| Explicit live, replay, historical research | LIVE service; separate event-prefix and saved dataset replay dialogs; HISTORICAL_RESEARCH archive | No live state or journal writes from replay; prior run 73 device verified; final candidate CI pending |
| Point-in-time closed M1 | ReplayWindow, known receipt/store availability, first conflict receipt, strict lookback and decision delay | Runs 71–73; frozen dataset device fixture in run 74 |
| Raw public event capture | One selected market, 32MiB/session, 128MiB archive, 512 files, queue bounds, checksum and gap accounting | Run 72 device verified; optional application-completion records in final candidate; actual live capture not measured |
| Event replay | Shared Book/TopBook, OrderFlow, DerivativeState, Liquidations, confirmed M1; conservative discontinuity resets; deterministic prefix and diagnostic state hashes | Run 73 core subset verified; extended replay final CI pending. No claim of exact original engine state or complete exchange flow |
| History coverage | Opt-in fixed 90d range, 1000-minute pages, six per REST cycle, current instrument metadata, persistent checkpoint after DB write, exact JSON parser, calendar coverage | Local 130-page bound check; actual API access/multi-month coverage not validated |
| Separate live/research archive | 4500-bar live cap unchanged; extended archive SQLite, 14d per frozen dataset chosen historical UTC range | No fabricated gaps or inferred listing times; >90d/PC archival and resource measurements pending |
| Higher timeframe causal context | Full UTC M5/H1/H4/D1 aggregates from eligible M1 inputs | No partial or future data; model feature registration L04 |
| Immutable dataset manifest | .end v2, UTC/source/terms reference, exact rows/metadata/hash, fixed chronological 60/20/20 UI split, per-partition lookback/target, embargo and delay | Source data only; independent sealed OOS, experiment registry and validation belong to L06 |
| Availability and coverage | Per-source quality, retrospective coverage vs strict input, separate target, observed/settled/partial flow minute diagnostics | Unknown lineage remains unknown; no exchange completeness claim |
| Real parity | Not established | Need physical capture, observed completion and independent same-input online/offline feature/model hashes. L04/L06 and real runtime evidence are required. No promotion of model status. |
| Resource constraints | Bounded recorder, archive, dataset; no prior files automatically removed | Physical ARM/thermal/IO/network measurement pending. |

## Local exact-source evidence
Git blobs:
- Market.java 2efc29788fbe3e464d89b4ea6a8e176dda866908
- ReplayWindow.java 665baec2ce70454cbb0ff472177543a1a2e2d680
- ResearchDataset.java f9765f0f25dc6f1c3a5b7594abe2c9c1f32d5980
- DatasetArchive.java b0e99c83b1621d8ff5953b471e622cbfc5ad4fb3
- HistoryPlan.java 5bef45c2fd36355624c51926d6a795c45fd85e2f

Compiled with javac --release 17, compile-only org.json stubs for ReplayWindow (JSON path not executed). Standalone Java harness: 3442/3442 assertions, 500 seeded randomized datasets, 50 memory roundtrips, 130 history pages, real temp-file readback/corruption. These are synthetic data and do not establish forecasting skill or real market coverage.
Run 74 (e29b5da) build/unit/native/Lint success, device tests in progress at this checkpoint. Final review commit not promoted before that device gate. Stable branches unchanged.
