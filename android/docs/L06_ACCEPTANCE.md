# L06 — independent validation

- L06.1: fixed development benchmark, paired losses, explicit missing/late/conflict exclusion, bounded schedule, deterministic uncertainty diagnostic; synthetic fixtures, actual dataset UI caller. Candidate CI pending.
- L06.2: require prospective pre-registration with immutable candidate identity, future nonoverlapping holdout, prediction commitment before outcomes, independent scoring and audit trail. Current archive TEST is accessible via Replay and cannot be called blind. Not implemented.
- L06.3: compare actual Forecast/CScalp and later candidates against appropriate benchmarks per instrument/horizon; walk-forward train-only fitting, calibration/coverage and dependence/multiple testing controls, cross-regime coverage, promotion gate and real evidence. Not implemented.

No existing forecast or trade execution change. No synthetic fixtures claimed as market evidence. Hourly block resampling is exploratory and assumes exchangeable blocks; cross-hour dependence not controlled. Fixed log-return extrapolation is an engineering challenger only. Schedule depends on dataset boundaries/horizon, not outcomes; dataset choice itself is not blind. Run 78 engineering evidence: build and exact-artifact device-tests success, signed publish skipped.

Run 79: L06.1 engineering gate passed. L06.2a: pre-registration and future local prediction commitment implemented; build pinned, one cohort, no replace, fixed 24h window and 5m horizon/stride. Candidate CI pending. Local time and storage trust assumptions remain; no blind external holdout or result scoring. Existing .ena excludes prospective journal. Further L06.2b outcome/report/export and failure injection required before starting a meaningful real cohort.

L06.2b candidate: final-only 288-row audit and paired log-bps errors, fixed outcome grace, recomputed input SHA and prediction, conservative conflict quarantine, no missing-result imputation. Local immutable seal with SHA-256 and readback-verified explicit export; not externally timestamped or tamper-proof. No portable restore yet, no significance/promotion, no existing Forecast/CScalp validation. Required device tests cover persistent seal, missing/unconfirmed slots, pre-cutoff refusal and invalid inputs. CI pending.

Runs 80 and 81 device verified L06.2a/b, signed release skipped. L06.3a candidate: bounded actual journal audit, separate unknown timing and invalid anchor/target, horizon-wise UTC grid, persistence plus momentum common subset, descriptive 80% interval score. No full model input/train/build proof, no scheduled nonpublication denominator, no calibrated probability or promotion. Actual-model prospective commitment and walk-forward remain pending.

Runs 82/83 device verified. L06.3b1 candidate: fingerprint supplied OHLCV/catalog and output, record observed status transitions. Separate post-publication sidecar, not atomic, no complete training/feature availability proof. L06.3b2/c remain. CI pending.

Runs 84/85 passed. L06.3b2 candidate: exact ordered split/fit/scored/neighbor example origins stored in additive sidecar v2. Master plan re-read; L06 cannot be accepted until full experiment registration, actual model fixed prospective denominator, walk-forward/nested/purge/leakage tests, complete metrics/baselines, block uncertainty and multiple-trial policy, regime evidence and real-data reports or explicit blocked states. No model promotion.

L06.3c/L06.4 development candidate: fixed rolling outer VALIDATION, purged chronological inner selection, label-availability gate, full scheduled disposition and paired metric report. Fixed trial list; no statistical significance or promotion. Actual CScalp own bounded replay; Forecast/peer need multi-market archive. Block CI exploratory; real OOS/forward and multiplicity replication remain open.

Runs 86/87 device verified membership. L06.3b3 candidate atomic market publication identity + v7 backup migration. No full input availability proof or model validation; complete L06 gates remain open.

L06.5 candidate actual model cohort: fixed future slots, build pin, post-commit observation, score all horizons with paired persistence and explicit missing state; local immutable report. Actual Forecast/peer retrospective replay and true full as-of evidence still pending. No real cohort has run. CI pending.

Integrated candidate after CI 90/91: preserve v7 schema identity assertion by verifying actual Store.getVersion()==7; merge independent walk-forward with actual cohort; v2 removes redundant zero-slope trial, stronger future mutation canary. Real local reference result: L06_REAL_DATA.md. L06 remains IN_PROGRESS/PROSPECTIVE_RESEARCH_PENDING, no model promotion.

Multi-market development candidate: fixed default catalog, actual Forecast and distinct CScalp own/peer, <=32 outer origins, paired and common-origin metrics, descriptive M15 regime strata, immutable dataset/report. Strict local as-of outer decision, not full inner as-of lineage or exact live catalog. Real prospective and independent statistical acceptance remain pending.

Runs 95/96 passed; multi-market candidate fast-forwarded. Inner sample parity gate candidate fixes retrospectively enriched feature windows and late fit labels in research calls only. Canary unit tests, rejection counts. Multi-market v2 and walk-forward v3, archive format unchanged. Still need sufficient independent cohorts, neutral-zone/confusion and stronger statistical acceptance/multiplicity gates; no VALIDATED.

Shared evidence diagnostic candidate: explicit neutral three-class metrics and fixed sample/coverage/block gates; nominal Bonferroni-adjusted bootstrap sensitivity only within declared family (6 walk-forward, 15 multi-model/horizon). No formal significance, effective n, cross-trial FDR or promotion. Actual forward evidence still required. Existing <=32-origin replay cannot pass sample gate by design. CI pending.

Local one-use historical TEST candidate: fixed fit before TEST, all tuning trials recorded; paired metrics; overlapping test periods consumed across horizons/builds, reservation before outcome scoring, immutable result. This does not satisfy blind external final holdout; true prospective replication and sufficient independent data still required. CI pending.

Prospective schedule correction: new actual model cohorts 14d/672 slots, 30-min nonoverlapping stride, 1–5m horizons; legacy 24h cohorts preserved. Calendar design can cover 20 x 12h blocks, but actual scored coverage and dependence still require evidence. No automatic start, promotion or claim of sufficient power. Candidate CI pending.

Integrity candidate: verify historical registry hashes, linkage, ordered slots and metric denominators; preserve reservations and block damaged records, capacity precheck before TEST. Market provenance membership/path integrity and capacity report. No claim of external immutability, full recomputation or real model skill. CI pending.

Stored holdout metrics must match deterministic recomputation from the sealed individual rows; hash-only tampering test also updates the hash and is rejected by metric recomputation. No source authenticity or independent statistical validation claimed. CI pending.

Engineering handoff is not acceptance: see L06_HANDOFF.md for each remaining gate. New global 14d budget projection is advisory. L07 research-only development may proceed with no live model replacement or promotion. CI pending.
