# Current models — inventory, not validation
| ID | Current method | Caller | Evidence | State |
|---|---|---|---|---|
| Forecast legacy | 3-bit bucket, 5m median paths, 4000 minutes | Engine.calculate | historical split, prospective journal | PROSPECTIVE_RESEARCH_PENDING |
| cscalp-knn-v1-own/peer | 32 historical neighbors, <=20160 M1 | Engine.computeScalp | terminal historical gate, separate journal | PROSPECTIVE_RESEARCH_PENDING |
| flow-v1 | linear fit settled flow | Engine.computeScalp | chronological standalone experiment | NOT_VALIDATED |
| lead-lag | fixed peer, train-selected lag | Engine.computeScalp | descriptive historical screen | NOT_VALIDATED |
None has sealed independent evidence/calibration across all horizons. Do not promote or report validated. Future registry stores immutable artifact hashes, datasets, all trials, model version, gates and rollback.
