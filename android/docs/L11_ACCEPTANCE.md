# L11 engineering candidate

I01 baseline instrumentation: bounded recent latency p50/p95/p99 and max for ingress queue, apply, M1 write and registered stages; actual counters and device ABI/model, Java/native heap, available system RAM, disk, thermal and battery readings. No physical ARM trace or measured speedup yet.

I02 bounded FIFO WS dispatch shared across two channels; 512 frames / 4 Mi UTF-16 code units, maximum 256 Ki code units per frame. Overflow quarantines affected generation, drops pending affected frames with count, prioritized recovery marker; actual channel retry invalidates session. Per-channel ordering preserved; no silent delta coalescing. Existing Store still serializes writes, Engine lock and REST interactions remain. Queue metrics are session-local. Tests burst, oversize, recovery and percentiles. CI pending.
