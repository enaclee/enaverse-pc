# L14.3 — Source review and pre-registration (2026-12-04)
Purpose: estimate marginal value of public reference inputs, not add unproven feeds to the current model. Documentation checked on this date; actual reachability, licensing/redistribution rights and live data coverage NOT confirmed. No new network client is active.

| Candidate | Official contract | Research decision |
|---|---|---|
| Bybit settled funding | https://bybit-exchange.github.io/docs/v5/market/history-fund-rate — linear/inverse, symbol, timestamp ms, up to 200/page, per-instrument funding schedule | Distinguish settled historical rate from current estimated funding; no filling M1 with future settlement. Observe actual receipt and availability separately. |
| Bybit historical OI | https://bybit-exchange.github.io/docs/v5/market/open-interest — linear/inverse, interval, cursor, timestamp ms; linear BTCUSDT unit BTC; inverse BTCUSD unit USD. API can lag during volatility. | Only matching contract units, never compare raw OI across assets or inverse/linear. Keep sum-of-both-sides versus single-side distinct. No implied M1 precision from coarser series. |
| Binance public spot reference | https://developers.binance.com/en/docs/products/spot/rest-api — public market-data host data-api.binance.vision, default ms | Candidate BTCUSDT reference only; verify regional availability, market status, terms and time alignment. Keep venue key separate from Bybit. No credential requests, no workaround for restriction. |
| Gold | existing XAUUSDT / XAUT / PAXG from Bybit | No CFD claim. Independent XAUUSD requires a verified permitted provider with explicit units and timestamps; no provider selected. |
| Macro releases | not selected | Need genuine point-in-time release/revision archive with permitted local use; no inferred timestamps from today's revised historical values. |

Fixed research questions (design candidate, not claimed executed):
- S1: Bybit base price features vs identical features + observed settled funding/OI change. Matched eligible origins, same target/horizon, no forward fill across missing/stale records; compare to both persistence and base model.
- S2: Bybit price-only vs same model + time-aligned Binance BTCUSDT spot return. Same quote/base units, explicit venue keys, same folds and missingness; no merging price series into one candle history. Compare incremental MAE/coverage and block diagnostics; no in-sample parameter search.
- S3: separate gold proxy discrepancy diagnostic; independent CFD data blocked. Treat correlations as descriptive until fixed prospective evidence.

Admission: capture source/version/units/event/publication/receipt/availability/session/quality, checksum, measured coverage and gaps; no retroactive availability invented from REST history; preserve actual missingness. Check terms and lawful availability at intended deployment location before any acquisition. Use bounded read-only adapters with separate health and explicit disabled state. Reserve disjoint future test with existing holdout policy before evaluating any selected candidate; independent evidence before model integration. No default live feature promotion, no trading execution.

Workflow reference: Qlib's documented separation of data, model, evaluation and artifact recording (https://github.com/microsoft/qlib/blob/main/docs/component/workflow.rst; MIT code license https://github.com/microsoft/qlib/blob/main/LICENSE). Use the methodology only; no Qlib dependency, trading/backtest execution, or untrusted executable artifact deserialization. Dataset licenses are separate from code licenses. Current shared Java offline worker avoids a duplicated Python implementation; larger scientific-stack dependency only when measured need justifies it.
