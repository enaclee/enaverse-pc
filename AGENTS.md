# ENAVERSE — Android-only engineering rules

- The only product is the native Android application under `android/`; package `com.enaclee.enaverse`.
- Do not create or restore a PC/desktop application, desktop worker, CLI product, Python web server, HTML/CSS/JavaScript interface or WebView-based product UI.
- If a useful capability exists only in retired desktop code, port the underlying capability to Android-native Java/C++ with tests; otherwise remove it. Never make Android depend on desktop code.
- Python under `android/tools/` is permitted only for build, audit, artifact-validation and CI tooling; it must not become a runtime dependency of the APK.
- ENACORE v2 is the analytical source. No automated order execution, exchange credentials, account login or paper-trading execution.
- No built-in AI assistant/chat. Do not reintroduce assistant, OAuth, LLM runtime or chat-memory UI without a new explicit owner decision.
- Never fabricate quotes, candles, history, forecasts, metrics or test results. Missing/stale/conflicted data must remain explicit.
- Preserve Android user databases, history, archives and research evidence. Schema changes must be additive/non-destructive and tested against existing versions.
- Keep market ingestion, storage, features, research, model validation and UI boundaries explicit; avoid look-ahead and circular synchronous dependencies.
- Run the narrow tests for each change and the full Android CI gates before claiming success. Emulator success is not physical-device proof or evidence of predictive skill.
- Do not access secrets, change live user data, publish a release or bypass required approvals.
