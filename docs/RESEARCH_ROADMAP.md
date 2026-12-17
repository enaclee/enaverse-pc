# ENAVERSE continuous research

Baseline tree: 123953f6f21db786976533a4d73446a9367bf544. This repository is a Windows Python host, not Android; ENACORE source is absent. Do not claim core validation until source is available.

## Findings
- app.py: quote freshness uses local receipt time rather than exchange event time; REST polling cannot reconstruct trade flow. Preserve exchange and receive timestamps separately.
- app.py: spot is requested only for Basis bots; cross-market coverage is incomplete.
- paper.py: four symbols; execution model omits queue, depth and funding. Treat paper results as approximate.
- core_host.py: external ZIP runs with user permissions; digest verifies integrity, not authenticity. Review trust boundary, process isolation and rollback data compatibility.
- windows.yml: push/main and manual triggers only. Existing tests cover host and paper behavior, not predictive quality.

## Layer gates
L00 inventory; L01 architecture/contracts; L02 timestamped ingestion, sequence gaps and replay; L03 numerical invariants; L04 trade/order-book reconstruction; L05 spot/perp and cross-asset alignment; L06 forecast baselines; L07 walk-forward training and calibration; L08 resource budgets and persistence; L09 UI provenance; L10 regression and security tests; L11 packaging and release.

## Research protocol
Record immutable event time, receipt time, source, symbol, category, sequence and quality flags. Never fabricate missing events. Record forecasts before outcomes with model version, feature cutoff and horizon. Compare against persistence and simple directional baselines. Use chronological splits with horizon purge, untouched holdout, fees and slippage for simulated outcomes, and calibration metrics. Candidate parameters remain separate until evidence supports promotion; no automatic trading. Keep experiments reproducible with configuration, dataset fingerprint, seed and metrics. Do not commit credentials or personal logs to this public repository.

## Status
Initial static review only; tests not executed in this session. Next: read remaining source and CI history, add targeted regression tests before fixing defects. No changes to main. Scheduled ChatGPT reviews are periodic, not a continuous market collector.
