# L01 Engine wiring audit
Baseline 6ee3eb0d7337e16bc0335b5ac50477c852fa8b43. Static review of selected Engine.java paths; not a runtime test.

## Existing wiring
- Engine constructor lines 183–186: captureLivePressure; calculate; researchTasks.run with prospective, regime, lifecycle shadow, scalp, hypothesis retest and automatic features; maintenance flow/archive/scenario flush/compaction/checkpoint; trainNextMinute.
- Lines 420–450: model attempt events deduplicate per family/market/minute/status; input identity is captured separately; failed journal writes release keys for retry. Actual cohort observation precedes model-attempt append, so verify cross-store reconciliation and idempotence before changing it.
- Lines 470–505: scalp research computes ScalpStudy, FlowResearch, ResearchExperience, LeadLagStudy and ResearchGraph; publication checks generation, epoch, revision, ingress gaps, origin, historical screen, fresh quote, scenario and provenance. Graph is separately recorded in ledger.
- Lines 925–970: Forecast publication requires current origin, quote, provenance and successful forecastWithEvidence. Existing published curve remains immutable through its horizon. Retrospective score is not admission evidence. Preserve this distinction.

## Risks to investigate with tests
1. Actual cohort and attempt journal can diverge if the second write fails; inspect idempotence and recovery before concluding defect.
2. Shared analytics executor can delay minute work; measure queue delay rather than infer from fixed-delay cadence.
3. Revision changes can discard work before publication; measure per-market rejection and starvation under active ingress.
4. Selected CScalp research and all-market Forecast may have unequal coverage; trace AutoScalp separately before concluding.
5. Do not duplicate existing ResearchExperience, model journals or prospective lifecycle. Extend with paired outcome evidence only after schema and ownership review.

## Next
Inspect ResearchTasks, StageMonitor, model attempt/cohort stores and forecast scoring. Add regression tests for verified failure paths before production changes. No promotion guard removal.
