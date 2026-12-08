# Android 70034 — sessions, market parity and BTC context

Base: `099220234acd18fe8797493469a160ee8ec5ec72` on `android-field-audit-r09-focused-terminal` (70033). The old PC `main` is not the product baseline.

## Data and ownership

Public Bybit spot/linear WebSockets → per-category FIFO → per-market Feed (quotes, bars, trades, book) → immutable snapshots → native Android UI. SQLite/file archives are written outside the Engine monitor. Core is analytical only; no accounts, order execution or LLM.

The three existing single-owner lanes remain. The live lane now dispatches the oldest due market every 50 ms, with a five-second desired cadence **per market**. All subscribed markets (17 defaults, discovery capped at 32) use the same AutoScalp logic. Feed generations, models, learning, frames and archive identities are separate by category:symbol. Expired markets leave the live RAM cache while their stored evidence stays intact; quality exports include per-market sampling generation/frame/quality. Changing tabs does not reset or discard learning. Severe resource pressure pauses all markets; late/missing observations retain the existing abstention rules. No catch-up data is invented. Observed L50 liquidity comes from each market's book, not the selected chart tape.

Historical CScalp studies and regime display remain demand-driven, available to every selection. The legacy multi-minute forecast is still scoped to the seven configured economic targets; this change does not relabel unavailable research or derivatives-only metrics as universally supported. Spot instruments do not have funding/OI. The tick-detailed chart tape remains a bounded selected-display cache; archived flow and shared analytical input are independent of it.

## BTC and other markets

The existing shared graph compares time-aligned returns across all markets, and spot/perpetual context remains separate by instrument. A new fixed BTC reference uses the same category as the selected instrument. BTC is never regressed against itself; GOLD receives no assumed crypto dependency.

`MarketLinkStudy` assesses a fixed lag-one-minute relation with chronological rolling fits: 60 candidate training origins (at least 40 matched), 120 validation origins, zero-intercept ridge prior 16 and beta bounded to [-3, 3]. Each fit sees only target bars already closed at its decision time. Candidate absolute error is compared on identical rows with zero return and own previous return; historical support requires at least 40 validation outcomes and 10% lower MAE than both. Missing timestamps are skipped, not filled. Unsupported links are described as unconfirmed. Directional disagreement is contextual and never overwrites a committed forecast.

This is a retrospective OHLC screen, not proof of causal BTC influence or independent prospective validation. It does not have historical arrival lineage or trading costs. The study runs through the task supervisor so its failure is isolated from other analytics. The latest result, baseline errors and conflict state are recorded beside live AutoScalp observations in the existing exported pressure archive, so later observed outcomes can be inspected. There is no automatic production promotion, no recursive forecast-to-forecast input and no guarantee of reduced error. Existing model checkpoint format and user databases are preserved.

## Sessions

`MarketSessions` uses IANA zones and local weekday business-hour conventions: Sydney 08–17, Tokyo 09–18, London 08–17, New York 08–17. It accounts for independent daylight-saving transitions, including the US/UK mismatch weeks. The next transition is shown in the device time zone. The calendar indicates potential activity, not measured liquidity or exchange opening status. Public holidays, broker breaks and CFD sessions are not inferred. Actual spread and observed trade count are separate, freshness-gated observations. Crypto remains 24/7.

## Gold CFD and phone access

GOLD includes an explicit `XAUUSD.s · CFD` selection. It opens a native explanation panel and a user-initiated external Bybit link. The existing chart is hidden and cleared, never relabelled from XAUUSDT, XAUT or PAXG. Bybit mobile route: TradFi → CFD → Metal → XAUUSD.s. A computer is not needed to view it there.

Bybit documents CFD as a separate MT5 product unavailable through V5. No supported public direct Android CFD feed has been verified, so an embedded CFD chart, quotes and AutoScalp are **not implemented**. No PC bridge, credentials, private endpoint scraping or WebView was introduced. The external link opens the TradFi entry page, not a claimed direct chart deep link.

## UI and verification

Native Studio-inspired cool dark/light surfaces, restrained blue selection, rounded controls/cards, preserved 48dp touch targets. Sessions and market links are visible on the market screen; ZIP remains one button. CFD selection, native-source return, offline sessions and no proxy chart are covered by an Android instrumentation test. JVM tests cover cadence/fairness for 32 markets, independent models, overloaded scheduling, DST boundaries, Sunday local opening, chronological BTC fitting, missing bars, flat/unrelated gold and future-data exclusion.

Validation status at initial commit: source inventory and diff whitespace checks passed locally. No local Android SDK/JDK compiler; GitHub Actions must pass JVM tests, native build, lint and device suites on API 26 and 35 before APK handoff. Physical-device speed, thermal impact, live broker connectivity and predictive performance remain unverified.

## Sources checked 2026-12-08

- https://bybit-exchange.github.io/docs/zh-TW/v5/tradfi-integration — CFD/V5 product boundary; XAUUSD.s versus XAUUSDT.
- https://www.bybit.com/en/learn/tradfi/bybit-tradfi-how-to-trade-on-bybit-app — mobile CFD/Metal navigation.
- https://www.oanda.com/us-en/skills-and-insights/education/trading-asset-classes/forex/when-is-the-best-time-for-forex-trading/ — session overlap and liquidity context; clocks here deliberately use explicit local-time conventions.
- https://developers.googleblog.com/making-it-easier-to-build-with-the-gemini-api-in-google-ai-studio/ — Studio workspace design reference, adapted to the existing native app.

## APK delivery and signing

The restored CI debug key does not match the accepted 70033 APK certificate. A compatible update of that legacy preview cannot be claimed. Studio uses the separate `com.enaclee.enaverse.studio` package and launcher label `Enaverse Studio`; Gradle explicitly uses the restored key path, with its public SHA-256 fingerprint pinned before and after the build. Missing or changed key blocks delivery.

Both emulator jobs install exact SHA-pinned main 70010 and preview 70033 APKs, seed disposable markers/SQLite, install Studio separately and verify both legacy sandboxes remain intact through instrumentation. No uninstall, data clearing, signature bypass or automatic history import. Existing history stays in the old application; Studio begins with its own data. Deliver the accepted APK through GitHub Actions artifacts, per the owner's request.
