# Modernization cycle R00–R06 (owner-facing L00–L06)
New cycle IDs avoid collisions with established L00–L15. All dependencies run inside native Android; public-data analytics only; no assistant, execution, credentials, paper positions or desktop/remote runtime. Reuse existing code before creating any new class. Never weaken evidence gates to produce more forecasts.

## R00 / L00 — baseline and acceptance
Pin tree, exact export identity, test baseline, inventory, findings and traceability. No runtime patch. Read AGENTS and legacy plan on every continuation.

## R01 / L01 — market data (F01–F03,F08)
1. Audit full BybitFeed/IngressQueue/Engine/OrderFlow/Store contracts and tests. Introduce instrument-specific flow quantity semantics, accepted/partial/rejected/missing counters, reason and availability, reconnect coverage. Replay malformed/dedup/reconnect fixtures.
2. Fair bounded resumable history per market, exact gap repair with no invented bars, listing limits, preserved legacy archive path; separate network cooldown and budget.
3. Classify live/archived/nontrading/unknown and observed liquidity separately; no stale price labeled live.
4. Versioned additive bounded storage for actual trade bins, book snapshots/deltas, OI and quote/basis evidence; source clocks and retention, no synthetic backfill. Measure write/queue/storage, preserve schema7 migration.
5. Export coverage, missing reasons, source lineage and session counters; verify migration/restore/ZIP, real physical trace pending separately.
Exit: unit/negative/replay/instrumentation gates; no silent holes, no fake data, no blocking UI. Actual coverage measured not promised.

## R02 / L02 — ENACORE (F04,F05)
1. Separate observed state, historical analog and validated forecast in typed read-only views. Reuse RegimeDetector, MicroFeatures, CrossFeatures and ScenarioGuard.
2. Fast bounded micro updates from actual trades/book; M1 research primary; M5–H1 context from completed bars only.
3. Event-driven invalidation and recomputation, generation/market/time safeguards; no synchronous UI or heavy KNN on every tick.
4. Separate +1..5 horizons; independent no-lookahead tests vs persistence and simple return baseline, frozen non-overlap splits, confidence/calibration, abstention with explicit reason.
5. Immutable attempt/accepted forecast/invalidation/outcome journal, timestamp and hashes; preserve old rows and no retrospective forecasts.
6. Verify all-pair shared DAG and resource limits; no model promotion without independent evidence.
Exit: synthetic trend reversal/reconnect/stale/symbol-switch tests and actual coverage diagnostics; unsupported predictions remain withheld.

## R03 / L03 — chart engine (F06,F07)
1. Shared viewport transform for time and price, independent pinch/vertical scale; no unwanted reset on tick.
2. Optional adaptive scenario pane, analog/forecast labels and separate autoscale; hide invalid/empty pane.
3. Collision-aware overlays, visible axes, stable candle width; historical vs live clearly separated.
4. Synchronize crosshair, zoom and pan across every enabled panel; same market/interval/snapshot generation.
5. Portrait/landscape, fullscreen, cutouts, both themes, automatic live-follow and double-tap resume (no redundant LIVE button).
6. Render budget and bounded decimation/cache off UI thread; measure frame timings, memory, rotation and gesture tests.
Exit: emulator screenshots/assertions plus physical-device UX pending; no invented chart values.

## R04 / L04 — tools (F08)
Eight optional synchronized panels/layers: true executed Footprint (bid/ask aggressor), actual L2 Liquidity Heatmap, CVD/Delta (gaps explicit), trade-based Volume Profile (POC/VAH/VAL, distinguish estimates), OI (contract units and sampled cadence), Spot/Perpetual basis (matched timestamp/units), Momentum/Volatility (causal windows), probabilistic forecast (only evidence-qualified distribution; analog otherwise separate). Implement in this order as data dependencies permit; chart read-only, no execution. Missing history shown as unavailable not zeros; bounded history and no default all panels active.
Exit: known hand-computed fixtures, source/units/coverage labels, consistent crosshair, no fake history.

## R05 / L05 — evaluation (F05,F09)
1. Audit full attempt denominator and lifecycle; invalidation records immutable.
2. Replay event-clock parity and leakage tests.
3. Walk-forward and frozen holdout, baseline/MAE/directional calibration/coverage/abstention, report by regime/instrument/horizon.
4. Physical ARM long-run/reconnect, battery/thermal/storage, Android dataSync lifecycle constraints, p50/p95 frame and ingest latency.
5. Diagnostic export includes data/quality/model versions, hashes, session clocks/coverage and actual tests, excludes private info.
6. Run prior full gates, failure triage and retest. No arbitrary accuracy target.

## R06 / L06 — integration
All dependencies, migrations from actual supported schema versions, ABI/API26+ checks, exact APK identity, full Android CI and physical UX checklist. Signed install/upgrade and release require explicit authorization; provide debug APK for tests only when CI confirms. No merge/release here. Preserve every working Android feature, old evidence and user data.

### Workflow and status
For each layer: inventory full changed modules and callers -> reproduce -> minimal design/ADR -> negative tests -> implementation -> integration/CI -> independent review -> checkpoint. Use NOT_STARTED/CODE_READY/UNIT_VERIFIED/DEVICE_VERIFIED/PROSPECTIVE_RESEARCH_PENDING/BLOCKED as appropriate. Separate code, emulator, physical, and model evidence. Do not declare a layer verified without tests; if unavailable record exact blocker.
