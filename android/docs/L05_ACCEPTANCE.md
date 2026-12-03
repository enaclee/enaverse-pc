# L05 engineering acceptance — observed market regimes
Master plan L05 / M04, no forecast model or order execution changes.

| Requirement | Implemented | Evidence remaining |
|---|---|---|
| Distinct timescales and forecast target | M1/M15/H1 completed aligned bins; strict recorded availability; independent states. Fixed median slope / mean TR, direction consistency, efficiency, prior RMS percentile and range expansion | Real coverage and cross-regime forecast lift not established |
| Hysteresis | Raw/pending/confirmed, two distinct closes, minimum dwell, immediate gap/shock, repeated HTF close not counted, missing observation resets | Synthetic fixtures and CI pending |
| Uncertainty | Rule agreement explicitly not probability; missing/late/conflict and missing liquidity shown; live M1 spread fixed 20bps diagnostic | Instrument-specific spread quantiles and empirical calibration not fitted; no adaptive threshold |
| Online challengers | Fixed CUSUM, EWMA, causal scalar Kalman on prefix; reference strictly before tail; never change baseline state | HMM and rolling clustering deferred: insufficient real data, require independent train-only fit and state interpretation. No all-model activation |
| Evaluation | Known synthetic reversal, delay and stable run transition count; fixed first/last nonoverlapping TRAIN/VALIDATION blocks, coverage/state frequency, confirmation delay, experimental alert frequency | No ground truth for real regimes, no actual real blocks executed here, no false-alert or downstream lift claim; TEST untouched for L06 |
| Observation publication | Existing budgeted research lane selected market only, minute decision window 5–30s; skip missed minutes, session guard, append-only journal 20k cap; chart confirmed timestamp and UI explanations; assistant get_regime read-only | No physical timing or actual live capture, separate regime DB not yet portable backup; restart resets continuity |
| Replay | Single frame shows raw/pending only; frozen dataset study advances chronological observations, separate simulated timestamps | No fabricated historical liquidity; no online/offline parity claim |

Run 76: Android fixture failed due to undersized partitions. Corrected fixture, did not weaken guards. Run 77: compile failure local variable collision CrossFeatures, renamed spreadZ. Full candidate CI must pass before DEVICE_VERIFIED. All states OBSERVED_STATE only, no validated predictive improvement.
