# L06 — independent validation

- L06.1: fixed development benchmark, paired losses, explicit missing/late/conflict exclusion, bounded schedule, deterministic uncertainty diagnostic; synthetic fixtures, actual dataset UI caller. Candidate CI pending.
- L06.2: require prospective pre-registration with immutable candidate identity, future nonoverlapping holdout, prediction commitment before outcomes, independent scoring and audit trail. Current archive TEST is accessible via Replay and cannot be called blind. Not implemented.
- L06.3: compare actual Forecast/CScalp and later candidates against appropriate benchmarks per instrument/horizon; walk-forward train-only fitting, calibration/coverage and dependence/multiple testing controls, cross-regime coverage, promotion gate and real evidence. Not implemented.

No existing forecast or trade execution change. No synthetic fixtures claimed as market evidence. Hourly block resampling is exploratory and assumes exchangeable blocks; cross-hour dependence not controlled. Fixed log-return extrapolation is an engineering challenger only. Schedule depends on dataset boundaries/horizon, not outcomes; dataset choice itself is not blind. Run 78 engineering evidence: build and exact-artifact device-tests success, signed publish skipped.

Run 79: L06.1 engineering gate passed. L06.2a: pre-registration and future local prediction commitment implemented; build pinned, one cohort, no replace, fixed 24h window and 5m horizon/stride. Candidate CI pending. Local time and storage trust assumptions remain; no blind external holdout or result scoring. Existing .ena excludes prospective journal. Further L06.2b outcome/report/export and failure injection required before starting a meaningful real cohort.
