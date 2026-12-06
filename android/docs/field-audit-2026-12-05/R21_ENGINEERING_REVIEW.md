# R21 — measured engineering boundaries (70026)
Base R20 ecdc5fac, CI #60 passed mandatory build and both Android emulator jobs. No change to Enaverse identity, M1 horizon, model formulas, existing stored schemas or read-only scope.

## Research and architecture decision
Studied LMAX single-writer / event-processing design, mechanical sympathy and batching, Android SQLite lock guidance, Google SRE latency/traffic/errors/saturation, Bybit snapshot/delta contracts.
- https://martinfowler.com/articles/lmax.html
- https://martinfowler.com/articles/mechanical-sympathy-principles.html
- https://lmax-exchange.github.io/disruptor/disruptor.html
- https://developer.android.com/topic/performance/sqlite-performance-best-practices
- https://sre.google/sre-book/monitoring-distributed-systems/
- https://bybit-exchange.github.io/docs/v5/websocket/public/orderbook

Decision: no busy-spin ring buffer, unbounded threads, external messaging runtime or speculative native rewrite on Android. Use bounded per-connection FIFO, one owner per connection, canonical bar commit serialization, immutable snapshots and measured contention. External HFT throughput is not a mobile benchmark.

## Ownership and ordering
- Two independent input partitions (Spot and Linear), each FIFO, 1024 frames, 8 Mi UTF-16 code units budget, 256 Ki code units/frame, one consumer per partition. No assumed global cross-connection total order. Existing timestamp/metadata/skew admission remains authoritative. Overflow quarantines only affected generation; reconnect requires fresh order-book snapshot. Invalid/rejected L50 message now forces recovery instead of continuing on a potentially incomplete delta sequence.
- Incoming confirmed bar or REST backfill -> barCommitLock -> capture current Feed reference under Engine -> release Engine -> Store canonical commit -> release Store -> Engine recheck Feed identity and closed -> merge only canonical committed bars. Serial bar writer gate preserves commit/publication ordering among those callers. Nonconfirmed forming candle remains memory-only. Archived history queries and market initialization no longer hold Engine during disk access. Store close takes bar gate and Store monitor after marking Engine closed.
- Settled flow persistence occurs outside Engine monitor; captured historical evidence remains durable, graph publication requires current epoch and no ingress gap. Retrospective scores read outside Engine monitor, then applied in the revision-guarded update.
- Three existing scheduled lanes remain LIVE, ANALYTICS, RESEARCH. No new agents besides the second independent ingress consumer. EventRecorder is already synchronized and captures a single selected market.

## Instrumentation and verification
Preserve aggregate ingress JSON keys; partition counts and channel latency added. Sum of peaks is upper bound, not simultaneous peak. Per-channel queue/apply percentiles and worker alive flags. Separate bar writer queue wait, Store write including wait, publish lock wait, live snapshot lock wait/build, View construction and settled flow write latency in market-quality ZIP. No prediction skill claim.
Mandatory fixtures: intentionally block Store monitor during backfill and verify Engine market access remains available; confirm canonical immutable price survives conflicting WS candidate; isolate overflow and recovery between partitions, verify counter totals; reject malformed/rejected L50. Existing tests remain mandatory. Real ARM measurements still needed.

## Remaining architectural limitations
Engine monitor still protects all mutable Feed state; legacy forecast/scalp journal admission can hold it during SQLite transactions. Store methods serialize access even with WAL. Separate ingress lanes still share Engine and canonical bar writer gate; no lock-free or wait-free claim. Confirmed bars wait for durable commit on their input consumer. No full asynchronous persistent command log yet. Reconnect and shutdown may wait for an in-progress operation. Per-partition capacities double theoretical raw-frame memory ceiling (16 Mi code units total, object overhead additional). Require field evidence before tuning capacity.
Next: isolate remaining journal admission with explicit two-phase evidence contract, measure queue wait, lock wait, allocation and thermal throttling on real data; incremental checked backup/restore and remaining archive quota audit; fault-injection/endurance test; independent forward model qualification.
