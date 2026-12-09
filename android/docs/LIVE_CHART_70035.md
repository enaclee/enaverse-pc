# ENAVERSE 70035 — live chart and experimental estimate

## Changes

- AutoScalp +60s now has a reserved future area on portrait screens (64–150 dp, adaptive). The endpoint, calibration range and candles share one price scale. The dashed segment connects the frozen origin to a single estimated endpoint: it does not pretend to predict intervening ticks. Future time is expanded relative to candle history.
- The forecast's original timestamp and target remain unchanged. Current inputs refresh the display gate; the existing model refreshes approximately every five seconds. Stale input, replay, model pause and conflict hide the estimate. Calibration counts replace the ambiguous “набор / отмена / пауза”. No model thresholds were relaxed.
- Live snapshots use a separate executor from archive reads and user exports. Archive evidence refreshes independently (15s cache). Market/layout guards still reject snapshots for a previous tab. Event-driven UI coalescing is 250ms, not a guarantee of exchange-to-screen latency.
- Secondary panels receive every accepted viewport snapshot even when the main chart is offscreen. New 120s pressure panel shows observed spread, normalized executed buy/sell delta and L1 queue imbalance. Samples are bounded, missing windows are not interpolated, and changing markets clears this local trace. Missing trade delta does not suppress valid spread/queue observations on thinly traded gold feeds; each feature has its own gap.
- OI and spot/perpetual history are explicitly marked as minute observations; momentum updates on bar close. Live basis remains separate from archived movements. Model quality panel now describes AutoScalp +60s rather than the withheld historical +1…5m model.
- Launcher label is ENAVERSE. Package `com.enaclee.enaverse.studio` and pinned signing identity are preserved to allow upgrading the 70034 installation. No database schema change or automatic import from older separate packages.

## Gold and CFD boundary

All display changes apply equally to the existing exchange gold feeds. XAUUSD.s CFD is still NOT connected: it is not XAUUSDT perpetual or XAUT/PAXG spot. Do not interpret a different gold market as its price.

Official Bybit documentation describes CFD on its mobile app/web and MetaTrader 5. This establishes mobile viewing, not a documented quote-export interface for ENAVERSE. MT5's Python integration communicates with a running desktop terminal; installing Termux alone does not provide that terminal or a broker data connection. Wine/proot emulation on an ARM phone has not been validated on the owner's device and is not shipped as a supported solution.

A cloud bridge is technically plausible but requires the exact broker server to be supported, a read-only data route, and the owner's decision about cost. No paid service was provisioned and no credentials were requested. The detailed integration contract remains in GOLD_CFD_IMPLEMENTATION.md. Source access is the unresolved dependency; this update does not claim a working CFD feed.

Sources reviewed 2026-12-09:
- https://bybit-exchange.github.io/docs/v5/websocket/public/orderbook — visible levels and publication cadence; no participant identity.
- https://bybit-exchange.github.io/docs/v5/websocket/public/trade — observed executions and aggressor side.
- https://www.cmegroup.com/articles/faqs/market-by-order-mbo.html — anonymous order/queue data, not named institutional trades.
- https://www.bybit.com/en/learn/tradfi/bybit-tradfi-how-to-trade-on-bybit-app — CFD / perpetual product distinction.
- https://www.mql5.com/en/docs/python_metatrader5 — terminal IPC, not a standalone mobile price service.
- https://metaapi.cloud/docs/client/restApi/api/retrieveMarketData/readSymbolPrice/ — broker-symbol bid/ask and UTC timestamp via provisioned account.

## Validation scope

New JVM cases distinguish ready, calibration, replay and stale display states and verify pressure bounds, gaps and market isolation. An Android raster test exercises the actual production AutoScalp drawing method with an explicitly synthetic calibrated fixture at portrait dimensions, then verifies removal on stale input. Existing complete chart/gesture and workspace tests remain required on API26/API35. CI also installs the SHA-pinned 70034 APK first, seeds a marker and isolated SQLite fixture, upgrades in place and verifies the exact bytes before and after the tests. This is a bounded preservation fixture, not a claim to have tested every user database. Synthetic fixtures verify implementation only, never predictive value.

Full CI must pass before acceptance. Physical-device latency, long-running battery cost, model advantage after costs, and an exact live CFD connection remain unverified. More overlays or faster display do not establish greater forecast accuracy.
