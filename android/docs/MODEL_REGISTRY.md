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
