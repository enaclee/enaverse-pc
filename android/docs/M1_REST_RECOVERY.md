# M1 recovery review against 6029ef6

Run from the Android directory with the project toolchain.

```sh
./gradlew :app:testDebugUnitTest --tests '*HistoryPageTest' --tests '*BybitRestPauseTest'
```

A request leaving at T−1 ms can return at T+1 ms. The newest M1 can still be forming at the exchange. Require a positive integral exchange timestamp, retain the two-second clock tolerance, and use the earlier of publication and receipt. Missing, null, fractional, zero and malformed timestamps reject the page before cursor advance. With publication T−1 the recent path skips the forming candle and the closed-only path rejects it. At T it is eligible.

For HTTP 403 at elapsed minute 1 on the repair worker, the old periodic callback at minute 15 hit the shared guard and waited until minute 30. The new callback sleeps the remaining minute and checks again at minute 16. The same guard covers HTTP 429 and Bybit codes 10006, 10009 and 10024. A second refusal can extend the deadline. The normal interval after work remains 15 minutes. No early network retry.

Host checks used the actual HistoryPage and isolated HttpError and RestPause classes. Nine test methods passed. A virtual scheduler reproduced minute 30 before and minute 16 after. These checks do not measure scheduling delay on hardware. Next verify reconnect after a background pause on HyperOS with collection permission, logging actual receipt and contiguous M1 for every stream. Check trades and depth independently.
