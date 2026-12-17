# Adaptive ENACORE audit

Baseline: 6ee3eb0d7337e16bc0335b5ac50477c852fa8b43 (Android 70048).

## Verified source findings
- AgentCoordinator: live capture every 50 ms fixed delay; analytics compute, maintenance and minute jobs share one executor. Research can bypass latency deferral after three consecutive deferrals. RuntimeException is counted without recording its cause locally.
- IndependentValidation: chronological paired persistence versus fixed M1 momentum benchmark; TRAIN/VALIDATION only. It explicitly does not evaluate Forecast/CScalp. Bootstrap is diagnostic, not a promotion test.
- ChampionChallenger: research-only qualification, productionAllowed() always false. Preserve this guard until external validation and resource qualification are implemented.

## Implementation sequence
1. Trace Engine wiring, data provenance, forecast journal and outcome matching; inventory existing tests before adding components.
2. Add bounded error telemetry and queue-delay measurements; test contention and lifecycle shutdown. Avoid starving live capture.
3. Freeze actual production forecast snapshots before outcomes; pair with persistence and candidate predictions on identical origins and horizons. Track missing data and abstention explicitly.
4. Evaluate chronological purged walk-forward folds and untouched holdout, stratified by instrument, horizon and regime. Track MAE, RMSE, calibration, interval coverage, sample counts, resource use and multiple testing.
5. Store versioned contradiction records and train challengers only on eligible past data. Shadow-test candidates without modifying live predictions.
6. Require independent replication, device qualification and rollback before any promotion. No automatic trading, synthetic live prices or CFD reintroduction.

## Status
Source review only. No runtime tests or production modifications verified by this document. Next: trace Engine and forecast lifecycle and implement regression-tested telemetry.
