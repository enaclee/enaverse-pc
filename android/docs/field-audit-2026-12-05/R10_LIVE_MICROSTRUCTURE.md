# R10 — independent live microstructure workspace (70013 candidate)

Base: f5aa8fe3924095e32ed47bfa201c9415cd876df5, CI run 45 passed. Scope: Android preview, read-only public market analysis. No trade execution, AI chat, private endpoints or database migration.

## Code inventory and field findings

| Finding | Evidence | R10 action | Status |
|---|---|---|---|
| Heatmap/Footprint scale inherited candle chart | MainActivity.syncChartMode, MarketChart.drawChart | Independent native panels: 5-minute sampled L50, 3-minute M1 executions, adaptive price groups and explicit coverage | CODE_READY |
| Panels hidden in dialog | MainActivity.chooseAnalytics | All former panels mounted together, no panel chooser; portrait and landscape vertical workspace | CODE_READY |
| Historical CScalp recalculates at closed M1 | Engine.computeScalp, ScenarioGuard | Keep historical model and its gates separate; add LivePressure read-side rule using 5s observed trades and L1 queue / price, 15/30s context, L50 OFI; fresh snapshots update within candle | CODE_READY |
| Historical reversal annotations are backward looking | Structure, ScalpStructure, RegimeDetector | Clearly distinguish price crossing of observed levels and contemporaneous pressure; no claimed prediction or reconstructed signal | CODE_READY |
| Current rapid-analysis evidence missing from export | R09 field audit; AutomaticFeatureArchive samples every 5min | LivePressureArchive append on existing 5s live lane; bounded 72 segments, <=256KiB each; include JSONL in ResearchZip and quality status. Actual intervals may vary; no backfill or fabricated completeness | CODE_READY |
| Field overload and missing data | R09: 1196 ingress losses and CPU chart p95 27.9ms | No new subscriptions; bounded display bins; do not lower correctness gates or lengthen freshness TTL. Need real-device measurement of extra panel cost | OPEN |
| Predictive edge not established | R09: 0/158 historical CScalp screens passed, 0 published of 1366 model attempts | Do not enable validatedForecastDisplay or fabricate probabilities. New rule v1 is descriptive, not independently tested predictive model | OPEN |
| L50 history limited | ChartTape: 600s RAM, archived snapshots coarser; exact event archive not continuous | No interpolation or order lifetime claims. Future durable L2/trade capture and leakage-safe replay | OPEN |

## External research

- Bookmap: current/historical resting liquidity, volume dots and distinction between displayed orders and trades. https://bookmap.com/knowledgebase/docs/KB-SettingUpAndOperating-HeatmapMainChart
- ATAS: Bid x Ask, Delta, volume and diagonal imbalance. https://help.atas.net/en/support/solutions/articles/72000606631-cluster-settings
- Sierra Chart: Numbers Bars require adequate tick-by-tick bid/ask data. https://www.sierrachart.com/index.php?page=doc%2FNumbersBars.php
- Bybit snapshot/delta orderbook and taker-side public executions. https://bybit-exchange.github.io/docs/v5/websocket/public/orderbook ; https://bybit-exchange.github.io/docs/v5/websocket/public/trade
- Cont, Kukanov, Stoikov, Price Impact of Order Book Events: OFI and short interval price changes in US equities. https://arxiv.org/abs/1011.6402
- Gould and Bonart, Queue Imbalance as a One-Tick-Ahead Price Predictor: testable relation, not evidence for Bybit or 5–30s forecast. https://arxiv.org/abs/1512.03492
- Stoikov, Micro-price: weighted mid here is only a simple size-weighted mid, not the fitted estimator. https://doi.org/10.1080/14697688.2018.1489139
- Optiver on event-based market data and modelling difficulty. https://prod-www.optiver.com/insights/technology-blog/why-market-data-is-a-deep-learning-challenge/
- Jane Street public role description: diverse statistical models, live validation, engineering. https://www.janestreet.com/join-jane-street/position/6302325002/
- Community experience (anecdotal, no evidence of profitability): https://www.reddit.com/r/FuturesTrading/comments/1lqvgs2/anyone_else_use_footprints_on_bookmap/ ; https://www.reddit.com/r/Daytrading/comments/1t0aqij/how_combining_orderflow_bookmap_footprint_with/

## Validation plan before any predictive promotion

1. Measure event age, coverage, dropped ingress, L1/L50 time alignment, UI snapshot age, actual panel CPU/thermal impact on physical Android. Keep missing intervals unknown.
2. Collect continuous raw event stream or explicitly sampled, timestamped decision features; pair only subsequent fresh quotes with same session/market and 5/15/30/60s horizon. Treat missing labels as censored and report denominator. Current JSONL is sampled observational evidence; no outcome claims. A partial trailing line after process death is invalid.
3. Fit and compare fixed rules, regularized logistic/ridge and no-change/momentum baselines using purged chronological walk-forward and frozen holdout. Include bid/ask, fees, latency and slippage assumptions; predictive metrics and economically executable return are separate. No automatic orders.
4. Only publish calibrated probabilities with enough independent prospective evidence and measured drift. Preserve rejected attempts and report coverage; stop rather than invent a signal.

R10 limits: three/five-minute independent windows are intentionally live, not scrolling history; other indicator panels share the candle viewport. Footprint display groups whole source bins into readable price bands; not exact tick prices or new diagonal imbalance estimates. The heatmap uses actual sampled book states, not full order lifetime. L1 queue threshold 10%, aggressive imbalance 20%, minimum five observed trades are unvalidated research defaults, not probabilities. Fast state may change within minute; UI coalescing remains 650ms plus processing. No physical device testing here, no assurance of profitability. Keep prior accepted preview and original 70010 until new CI passes and signer continuity is checked on user device. CI on exact new commit required.

Follow-up review: publish panel snapshots even when the main chart is scrolled offscreen, re-evaluate display age, hide historical transition labels in the live main chart, and draw only fresh sampled L50 maximum-size bid/ask levels near the live edge (when within the chart). Visible size is not proof of liquidity persistence or support/resistance. JVM fixture asserts source market isolation and expiry. Physical performance and independent predictive validation remain open.
