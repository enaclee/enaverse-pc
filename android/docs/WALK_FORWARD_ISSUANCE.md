# Walk-forward issuance audit

Reviewed Android base `6029ef60bc2b30a15f255adfc03332dee511c608` on `research/android-adaptive-audit`.

## Source boundary

`Engine` initializes `Market.activeDefaults()` with BTCUSDT, ETHUSDT, SOLUSDT, XRPUSDT, DOGEUSDT and HYPEUSDT. Each has a linear target and a spot peer. The five GOLD entries in `Market.defaults()` are excluded from this active set. `BybitFeed` uses public Bybit V5 REST klines and public spot/linear WebSockets for L1, L50, trades and M1, plus linear tickers and liquidations. This is a source inventory. It establishes neither current connectivity nor historical coverage.

`WalkForward` evaluates one frozen M1 dataset on TRAIN and VALIDATION. It does not import live book, trade or peer observations. It uses recorded availability and conservatively excludes conflicts known by freeze. No change to ingestion, training, candidate selection, CScalp, score formulas or live decisions.

## What changed

Version 4 counted the first five candidates as issued before the outcome check but serialized their quantiles only for scored rows. In version 5, `slots[].predictions` contains the five issued P10/P50/P90 triples in protocol order even if the outcome is unavailable. An unavailable target has no `actual` and contributes no loss. Missing inputs or insufficient training cannot create a prediction. CScalp retains its separate field and denominator.

`ResearchExperimentArchive` keys immutable files by the hashed protocol manifest including build. The new protocol version gives a distinct key, even for an unchanged build identifier. The text renderer reads the stored protocol version. Existing reports stay untouched. An absent prediction in an old unscored row does not establish abstention. Never reconstruct it from subsequent prices.

## Reproduce

From `android/` with the project toolchain installed, run

```sh
./gradlew :app:testDebugUnitTest \
  --tests com.enaclee.enaverse.core.WalkForwardIssuanceTest \
  --tests com.enaclee.enaverse.core.CryptoMarketInventoryTest
```

For the negative control, run the same tests with the original v4 `WalkForward.java` in a separate checkout. The missing-target assertion fails on absent `predictions` and the protocol version assertion fails.

Local check used OpenJDK 21, Java 17 source and target, org.json 20240303, JUnit 4.13.2 assertions and direct invocation of test methods. All three issuance tests, the market inventory test and the existing `WalkForwardDeviceTest` method passed on the host JVM. The latter ran with Java fallback. Gradle, Android instrumentation, physical devices and full CI were not run here.

| Synthetic one-minute validation fixture | Scheduled per candidate | Issued | Scored | Final slot |
|---|---:|---:|---:|---|
| Complete | 57 | 57 | 57 | SCORED |
| Last label missing | 57 | 57 | 56 | TARGET_UNAVAILABLE |
| Last label conflicted | 57 | 57 | 56 | TARGET_UNAVAILABLE |

For all three fixtures, local comparison of parsed v4 and v5 results found semantic equality after normalizing the version and removing the newly retained unscored prediction array. The v5 renderer displayed v4 for those original results. These are engineering fixtures only.

## Remaining checks

Run the Android CI gates and exercise archive save, reopen and export with both versions on an isolated test device. Check file quotas on a maximum-size fixture. For empirical evaluation, separately measure per-market availability and conflict rates from verified eligible data. No predictive skill, live coverage or promotion follows from this regression check.
