# ENAVERSE 70038 — Firebase CFD transport preview

This branch is based on 70035, before the MT5/Winlator integration. It copies only the isolated quote model and 15-second experimental study from 70037. GOLD has one visible instrument, XAUUSD.s. Old GOLD definitions remain only for archive compatibility and research fixtures; the runtime engine no longer loads them and BybitFeed no longer discovers dated gold futures. Existing data are not deleted. No changes to the crypto calculation formulas or database schemas.

## Setup after APK build
1. Create a Firebase project (Spark), register Android application com.enaclee.enaverse (or com.enaclee.enaverse.studio for Studio preview), enable Email/Password authentication, create Realtime Database in locked mode.
2. Publish rules from android/firebase/database.rules.json. Create a dedicated reader user; add its UID as true under cfd_readers via Firebase console. No unauthenticated access or client writes. Never put admin/service account keys into APK, Git or chat.
3. In GOLD > Настроить Firebase, enter project ID, Firebase App ID, Web API key, HTTPS database URL, reader email/password. SDK retains authentication session; password is not stored by application code.
4. Use the Firebase console or a trusted local publisher to put a **synthetic** packet at cfd_test/v1/latest. Example (replace time with current UTC milliseconds, increase seq for every new quote): {"schema":1,"symbol":"XAUUSD.s","source":"synthetic","seq":1,"eventMs":1797000000000,"publishedMs":1797000000000,"bid":2500.0,"ask":2500.2}. Validity window 2 seconds. For repeat testing use emulator script.
5. The chart and experimental study consume synthetic quotes only. No live Bybit source is established, no order flow / exchange volume is invented, no trades, no synthetic observations go into ENACORE storage or model training.

Firebase is transport, not a quotation source. A production collector and a verified licensed Bybit feed are separate prerequisites. Firebase listener latest-state semantics can coalesce ticks; test throughput, loss, clock error, and disconnects before considering live use. No guaranteed free continuous collector.

## Tests
JVM tests exercise identity, stale and duplicate rejection, order and disconnect. Android workspace test checks GOLD isolation. Emulator test separately checks Firebase SDK listener streaming and rules using simulated authentication contexts (not production email/password authentication). Real project, physical phone and broker feed are not tested by these tests.

## 70039 — optional in-app synthetic writer
No Termux. Create a separate Firebase Email/Password user, grant its UID true under cfd_test_writers using the console, and publish the updated rules. Keep reader UID and rules. GOLD > Тест Firebase > enter writer credentials locally. The writer uses HTTPS REST, keeps credentials/tokens in memory only, and writes up to 120 synthetic packets to the exact test path, with one acknowledged request at a time. Backgrounding or disconnect stops the test. Reader permissions are unchanged. Never grant the reader writer access. The emulator tests authenticated writer permission, read denial, validation and SDK listener. It does not establish a broker feed or measure real cloud latency. No real quotes or model training are enabled.
