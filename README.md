# ENAVERSE — Android only

ENAVERSE is a native Android analytical application. The only supported product target is the Android APK in `android/`.

- Platform: Android 8.0+ (API 26), Java 17 and the native C++ component.
- Package: `com.enaclee.enaverse`.
- Bybit supplies the primary market data. Optional cross-exchange comparisons use public WebSocket trades for the same USDT market. No exchange credentials are required.
- Purpose: market observation, CScalp research, historical analysis, calibration and evidence collection.
- No automatic order execution, no built-in AI assistant, no PC/desktop client, no desktop worker, no Python web server and no HTML/WebView product interface.

## Версия 70051

[Сборки Android 70051 на GitHub](https://github.com/enaclee/enaverse-pc/actions/workflows/android.yml?query=branch%3Aandroid-enaverse-70050) · В разделе **Artifacts** успешного запуска выберите **ENAVERSE-70051-GITHUB-TEST**, распакуйте ZIP и откройте `ENAVERSE-70051-GitHub.apk`. В этом архиве один установочный файл.

Тестовое приложение «ENAVERSE GitHub» устанавливается отдельно от «Enaverse» и «ENAVERSE 50». У каждого приложения своя история. Удалять прежнюю версию для установки этой сборки не нужно.

[Как приложение учится во время работы и где посмотреть результат](android/docs/LEARNING_70051.md)

[Как читать график, результаты проверки и сведения о биржах](android/docs/VENUES_70050.md)

## Build and verification

See [Android build notes](android/README.md), [master plan](android/docs/MASTER_PLAN.md), [roadmap](android/docs/ROADMAP.md) and [current project state](android/docs/PROJECT_STATE.md).

Local build and tests (JDK 17, Android SDK 35, Gradle 8.9):

```bash
gradle -p android :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
```

GitHub Actions workflow: [android.yml](.github/workflows/android.yml). It builds the APK, runs JVM tests, native checks, lint and the configured emulator suite. A green CI run verifies engineering checks, not predictive performance or real-device battery/thermal behavior.

## Product boundaries

All application functionality must run natively on Android or be removed. Python scripts under `android/tools/` are build, audit and CI utilities only; they are not an application runtime. Historical Git commits may contain retired PC implementation files, but they are not part of the current product or supported development target.

Preserve user market history and research evidence. Never fabricate quotes, candles, forecasts or test results. Research output remains descriptive/experimental until independent evidence supports stronger claims. No trading execution.
