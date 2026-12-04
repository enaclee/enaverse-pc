# Field cycle architecture delta
Existing native pipeline: AnalysisService -> BybitFeed -> IngressQueue -> Engine -> Store/EventRecorder -> feature/regime/structure/flow -> research validation/journals -> immutable Engine.View -> MainActivity/MarketChart. Existing agents are bounded scheduled tasks, not autonomous trading bots.

R01 introduces explicit availability/coverage alongside data, with additive versioned storage. Shared instrument identity remains category:symbol with registry metadata; distinguish quote, order book, executed trades, candle and derivative fields. Use actual timestamps and units, separate event/receipt/availability and missingness.

R02 splits descriptive fast state from slow historical research and admitted prospective distribution. Never feed an inferred forecast back into observed state or silently substitute another model. Generation-scoped immutable snapshots. Keep forecast publication guards and actual outcomes. Event invalidation may be fast without expensive model retraining.

R03/R04 consume one read-only coherent viewport snapshot. Native Canvas, no web runtime. Panel modules share market/interval/time transform, separate y-axis scales and provenance labels. Store queries and expensive computation off UI thread. Live-follow mode does not imply fresh data. Data gaps visually distinct.

Dependency DAG: R01 data quality -> R02 analytical semantics -> R03 coherent rendering -> R04 panels; R05 validation cross-cuts all; R06 integration only after gates. No second feed/core and no independent per-panel network clients. Existing model registry, DATA_CONTRACT, test matrix and historical ADRs remain authoritative where unchanged.

Design choices introduced in R00: separate cycle namespace, docs-only branch, conservative no-source-change baseline. Thresholds for latency/storage/coverage to be fixed in R01/R03 based on measurements, not fabricated here.
