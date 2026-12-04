# L07 engineering integration — 2026-12-04
Master plan L07 remains authoritative. No model is VALIDATED; no live replacement. L06 scientific acceptance remains OPEN. Earlier L07.1–3 verified runs 110, 113, 116. Combined L07.4–8 CI pending.

| Requirement | Implemented / limitation |
|---|---|
| Legacy Forecast and CScalp | unchanged live callers and history |
| CScalp v2 | four matched variants, robust TRAIN scaling, inner K/weight grid, density and OOD, neighbor origins, all 5 horizons; fixed outer fit; typed portable artifact with numerical training rows and restored parameters |
| Forecast v2 | raw canonical M1/M15 states; purged rolling fit; selected horizon 1–5; conditional quantiles, hashed fit and input identities; restored conditional fit; not confirmed live regime |
| Regression family | fixed ridge, Huber, pinball, three-class softmax; train-only scaling, bounded optimizer; no convergence certificate; probabilities not reported; separate volatility and range-hit tasks |
| FlowResearch | archived trade imbalance ablation with extra conservative delay after legacy recorded availability, not proven durable; matched price-only vs price+flow and two baselines; 1–5 chosen horizon |
| Ablation | 30-return RMS incremental feature and trade imbalance isolated; report paired incremental skill; peer and raw regime comparisons in existing studies |
| Other feature hypotheses | OFI/microprice/basis/OI/liquidity blocked until immutable historical source availability is supported; no substitution; no assumption of no value |
| Shared model contract | original Ridge ModelAdapter plus typed Family/Portable extension across every new research family; scope, training identity, finite shapes, serialized restore before prediction; shared research DAG and archive |
| Resource cost | actual entire-study elapsed and JVM heap samples saved in separately checked cost sidecar when run; no physical peak/RSS/CPU/thermal or per-candidate cost claim |
| Advanced models | gradient trees and ensemble BLOCKED: no independent individual evidence; no fake averaging |
| Evidence | full denominators, chronological causal development only; no TEST used, real independent OOS, calibration and statistical significance pending |
| Tests | deterministic synthetic/golden fixtures, future mutation, missing/late inputs, registry and immutable archive tests; integrated CI pending |
| Product | research UI caller for every implemented family; catalog and limitations visible; no automatic orders |
L08 may be implemented in isolated research mode after combined technical checks; no automatic calibration or promotion of unvalidated candidates. Remaining historical source evidence, independent validation, and physical resource gates are explicit tasks, not waived. Typed artifacts restore internally under an expected dataset scope; general user-facing artifact export/import is not included. Physical validation deferred by user until all layers implemented.
