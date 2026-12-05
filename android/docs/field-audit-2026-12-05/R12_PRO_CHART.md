# R12 — professional chart workspace (70015 candidate)
Base: successful R11 run 48. Read-only Android analytics; no trading endpoints or prediction promotion.

## Changes
- Long press and drag crosshair; actual touched price, selected candle, OHLC and range; M1 observed executions and delta, base candle volume when available. Archive aggregate labelled, missing values not synthesized.
- Right-side scrollable indicator rail in landscape: OF, P99 multiplier filter, BOLL, EMA, VWAP approximation, rolling range, levels, profile, expanded Footprint and Heatmap. Portrait indicator dialog remains available.
- BOLL(20,2) uses population standard deviation of closes; EMA20 seeded by SMA20; prior 10 complete contiguous candle high/low corridor; VWAP approximation uses HLC3 weighted by base volume across 20 closed M1 bars. Gap resets; only M1 forming candle may be included in BOLL/EMA provisionally. All studies are descriptive, not predicted prices.
- Live corridor under main chart: last 10 completed contiguous selected-interval candles and fresh quote position; can exceed 0–100% on a breach, no forecast.
- OF filters apply to retained actual trades above original adaptive P99: ×1, ×2, ×5. No reconstruction of trades excluded by collector. Labels still collision-limited.
- Separate native full-area dialogs for Footprint and Heatmap; latest snapshot updates while open; available in either existing screen orientation. Heatmap preset persists, plus chart layer toggles/filter and last main zoom count. History anchor not persisted across process starts.
- CPU draw-time metrics for main, compact footprint, compact heatmap, and expanded microstructure view (when open); included in existing diagnostics export. Measures CPU onDraw, not GPU or FPS.
- JUnit numerical fixtures and Android instrumentation assertions extended; mandatory original suite retained.

## Limitations
No on-device thermal, GPU, gesture feel or sustained throughput validation in this environment. Full raw order-book capture, historical exact quote turnover, validated predictive edge and calibrated scenario models remain open. No arbitrary probabilities or synthetic levels. Fullscreen microstructure dialogs use current orientation, not a forced orientation change. Need successful exact-commit CI before installation.
