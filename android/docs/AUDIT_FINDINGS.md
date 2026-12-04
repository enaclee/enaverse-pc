# Audit issue tracker — audited baseline 45151aac99a76c56fc44e2788592510cdec88d21

All 37 findings carried forward; not all are reproduced defects. Full audit and master plan remain the specification. No issue marked resolved on code alone.

| ID | Priority | Layer | Requirement | State |
|---|---|---|---|---|
| D01 | P0 | L02 | Bar provenance / actual availability | DEVICE_VERIFIED (run 65 offline) — full feature integration pending |
| D02 | P0 | L02 | Outcome resolution timestamps | DEVICE_VERIFIED (run 67 offline) — feature-level proof remains pending |
| D03 | P0 | L02 | Uniform publication invariant | DEVICE_VERIFIED (run 66 offline) — full feature lineage pending |
| D04 | P0 | L01 | Freshness incident needs real trace | IN_PROGRESS — per-topic instrumentation candidate; historical incident still needs real trace |
| D05 | P0 | L01 | Per-field derivative freshness | DEVICE_VERIFIED (offline build/run 60) — live coverage remains unverified |
| D06 | P0 | L01 | Separate publish/matching timestamps, sequence | DEVICE_VERIFIED (run 61 offline) — live capture pending |
| D07 | P1 | L02 | Conflicting duplicate candles | DEVICE_VERIFIED (run 65 offline) |
| D08 | P1 | L01 | Instrument registry/status | DEVICE_VERIFIED (run 63 offline) — live trace pending |
| D09 | P1 | L03 | History coverage | CODE_READY — 90-day checkpoint and coverage; actual multi-month history pending |
| D10 | P1 | L03/L04 | Microstructure capacity/coverage | IN_PROGRESS — separate aggregate/footprint flags and native units in L04 candidate; physical coverage pending |
| D11 | P1 | L03 | Event capture/replay | DEVICE_VERIFIED runs 72–73 baseline; extended replay candidate, live parity pending |
| M01 | P0 | L06/L07 | Per-horizon validation | IN_PROGRESS — journal audit run 83, development walk-forward run 91; actual multi-market replay, full independent evidence pending |
| M02 | P0 | L03/L06 | Frozen OOS/experiment registry | CODE_READY — immutable source datasets and partitions; L06 fixed local cohort and seal device verified runs 80–81; development walk-forward run 91; actual-model prospective candidate, true independent sealed holdout pending |
| M03 | P1 | L06/L07 | KNN fair comparison and OOD | NOT_STARTED |
| M04 | P1 | L05 | Regime discovery | CODE_READY — fixed observed-state baseline and experimental filters; real time-block and downstream lift evidence pending |
| M05 | P1 | L06/L09 | Multiple hypothesis control | IN_PROGRESS — fixed trials and no outer selection, formal multiplicity/replication pending |
| M06 | P1 | L09/L10 | Executable retest and drift | NOT_STARTED |
| M07 | P1 | L06/L10 | Versioned model journal | IN_PROGRESS — input/output digest and attempt states run 85; membership verified run 87; atomic v7 migration and actual cohort integrated candidate |
| M08 | P1 | L08 | Probability calibration | NOT_STARTED |
| M09 | P1 | L04/L07 | Incremental feature lift | CODE_READY — shared descriptive/candidate features; ablation and lift unvalidated |
| M10 | P1 | L06/L08 | Decision latency and anchor | IN_PROGRESS — journal anchor/outcome audit run 83; full as-of/latency/abstention evidence pending |
| I01 | P1 | L11 | Ingestion/writer contention | NOT_STARTED |
| I02 | P1 | L11 | Task deadlines/cancellation | NOT_STARTED |
| I03 | P1 | L11 | Android lifecycle and ARM evidence | NOT_STARTED |
| I04 | P1 | L04/L11 | Per-result timestamps/revision | IN_PROGRESS — feature availability, content hash and session guard; other results pending |
| I05 | P1 | L02 | Separate memory/evidence backup | DEVICE_VERIFIED runs 68–69 — cross-install profile limitation |
| I06 | P1 | L15 | Real-device/live proof | NOT_STARTED |
| A01 | P1 | L13 | Bounded source search/continuation | NOT_STARTED |
| A02 | P1 | L13 | Actual tool protocol compatibility | NOT_STARTED |
| A03 | P1 | L13 | Multi-chat and retrieval | NOT_STARTED |
| A04 | P1 | L02/L13 | Inactive-market archives | CODE_READY — archive catalog and historical read path; offline UI/CI pending |
| A05 | P1 | L13 | Context privacy and budget | NOT_STARTED |
| A06 | P1 | L00/L13 | Installed SHA vs candidate; reviewable patches | IN_PROGRESS — installed identity DEVICE_VERIFIED run 59; source selection still later |
| U01 | P1 | L12 | Five workspaces | NOT_STARTED |
| U02 | P1 | L12 | Evidence UX and accessibility | NOT_STARTED |
| P01 | P2 | L00/L14 | Android-only scope | OWNER_SCOPE_CHANGED — Android is the sole product; retired PC app removed from active branch |
| P02 | P2 | L14 | Local artifact reproducibility | CANCELLED — desktop transport removed; local Android SAF export remains |

## 2026-12-04 continuation cross-check (8ca9903, CI147)
Historical statuses above are retained; they are not current closure claims. M03: L07 matched analog/OOD research implementation exists; independent evidence pending. M06: L09 retests + L10 lifecycle/drift implemented in research scope, actual forward proof pending. M08: L08 calibration experiments implemented, production calibration blocked. I01–I03: L11 queue/telemetry/resource scheduling implemented, full writer/physical stress open. U01: workspace navigation emulator verified #146/#147. U02: evidence UI partially implemented, full accessibility/abstention acceptance open. A03: retrieval groundwork candidate; multi-chat/schema migration not started. See CONTINUATION_MAP.md and per-layer acceptance for current limitations.

Owner scope change 2026-12-04: A01/A02/A03/A05 and assistant-specific A06 work canceled; A04 archive browsing and A06 installed identity remain non-chat requirements. Do not reopen L13. CI149 duplicate UI variable fixed in new candidate; verification pending.
