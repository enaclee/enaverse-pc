# Current models — inventory, not validation
| ID | Current method | Caller | Evidence | State |
|---|---|---|---|---|
| Forecast legacy | 3-bit bucket, 5m median paths, 4000 minutes | Engine.calculate | historical split, prospective journal | PROSPECTIVE_RESEARCH_PENDING |
| cscalp-knn-v1-own/peer | 32 historical neighbors, <=20160 M1 | Engine.computeScalp | terminal historical gate, separate journal | PROSPECTIVE_RESEARCH_PENDING |
| flow-v1 | linear fit settled flow | Engine.computeScalp | chronological standalone experiment | NOT_VALIDATED |
| lead-lag | fixed peer, train-selected lag | Engine.computeScalp | descriptive historical screen | NOT_VALIDATED |
None has sealed independent evidence/calibration across all horizons. Do not promote or report validated. Future registry stores immutable artifact hashes, datasets, all trials, model version, gates and rollback.

L06 checkpoints: run 83 actual journal audit, run 85 input/output digest and observed states. Forecast/CScalp remain PROSPECTIVE_RESEARCH_PENDING, no verified model skill. L06.3b2 records actual split/fit/scored/neighbor origins when split reached; sidecar v2 candidate, not full numeric feature lineage or frozen artifact.

Development protocol walk-forward-development-v1: persistence, train median, fixed reversal/zero-slope/momentum residual quantiles, inner-selected, bounded legacy CScalp own. No promotion. Forecast and CScalp peer require multi-market archive.

L06.3b3 candidate: Engine publication requires atomic input/output/membership identity in market v7. Legacy model status unchanged; no full feature availability or validated skill.

Actual-model-cohort-v1 candidate: Forecast legacy and dynamically selected CScalp own/peer; 288 fixed slots, 1–5m, paired persistence, no promotion. Missing selection explicitly not equivalent to independent own/peer evaluation.

walk-forward-development-v2 candidate removes redundant zero-slope entry (same as train median), same fixed weights and selection. Local real reference showed no robust skill, no promotion.

| ridge-return-v1 | fixed regularized return regression, train-only scaling, residual quantiles | ModelLibraryStudy via stopped-maintenance dataset menu | fixed development protocol, artifact and paired metrics; CI pending | RESEARCH_ONLY / NOT_VALIDATED |

CScalp v2 development candidates: cscalp-v2-own-equal, cscalp-v2-own-weighted, cscalp-v2-peer-equal, cscalp-v2-peer-weighted; caller ScalpV2Study via MultiMarketArchive.runScalpV2, matched peer-required inputs, inner K selection, robust scaling, density/OOD abstention. All RESEARCH_ONLY / NOT_VALIDATED. Fixed feature weights and fixed outer fit; no live deployment.

CScalp v2 protocol v2: K/feature group weight selected only on inner tune; paired persistence and TRAIN median. No promotion.

Forecast v2 candidates forecast-v2-m1 and forecast-v2-m15, RegimeForecastStudy through WalkForwardArchive.runForecastV2. Raw observed regime conditional empirical quantiles, matched strict eligibility, 6h fit boundaries, minimum 30 regime rows, no fallback, uncalibrated, RESEARCH_ONLY / NOT_VALIDATED. CI pending.

Forecast v2 protocol v2 strengthens training identity and explicit paired persistence baseline. No live change.

Regression family: ridge-fixed, huber-fixed, quantile-fixed, ridge-plus-volatility; separate uncalibrated softmax direction; RegressionFamilyStudy via WalkForwardArchive.runRegressions. Fixed bounded optimizer, no calibrated status or promotion.

flow-imbalance-ablation-v1: price-only and price-plus-flow ridge, separate research-only caller via Store.freezeFlowStudy and WalkForwardArchive.runFlow. NOT_VALIDATED.

volatility-range-development-v1: volatility-ridge (future close-return RMS), range-hit-logistic (+/-10 log bps high/low event), separate tasks, caller WalkForwardArchive.runVolatilityRange. NOT_VALIDATED.

Runtime ResearchStudyRegistry enumerates all new implemented research families and existing Forecast/CScalp legacy; study-level adapters, common archive runner, no automatic promotion. Per-model portable ModelAdapter remains Ridge only. Trees/ensemble blocked pending independent evidence.

Typed portable protocol updates: regression-family-development-v2, flow-imbalance-ablation-v2, volatility-range-development-v2, forecast-v2-regime-development-v3, cscalp-v2-matched-development-v3. All actual research predictions use checked fit->serialize->restore, scoped to dataset and horizon/cutoff. No external provenance claim or promotion.

L08 calibration candidate: ridge-calibration-development-v1 plus separate direction-softmax-fixed-v1, held-out split and temperature grid. RESEARCH_ONLY / NOT_CALIBRATED; no live replacement.

L10 lifecycle-ridge-v1 / lifecycle-fixed-oos-v1 / lifecycle-forward-v1 / drift-block-ewma-v1 / research-champion-v1. Frozen research reference only. No production promotion or independent certification.
