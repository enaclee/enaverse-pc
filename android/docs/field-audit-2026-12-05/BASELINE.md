# Field audit — R00, 2026-12-05

This is a new post-device-test modernization cycle (R00–R06 = owner-facing L00–L06). It supplements, never replaces, ../MASTER_PLAN.md (historical L00–L15), AGENTS.md, DATA_CONTRACT.md, MODEL_REGISTRY.md, TEST_MATRIX.md and acceptance documents. Historical L13 remains canceled.

## Source and test identity
- Android candidate `a659d3116f618f27d5e5607a674fa1d3d3898757`, branch android-l12-workspaces-candidate.
- Export manifest source SHA `691e67b2c42344789c61ffaa38d5f71e4e2c05a6` is a merge commit with identical Git tree `02a1481b080ed4398adfe300457c613838fc60af`. Git compare has zero changed files.
- Default main is stale (`123953f6f21db786976533a4d73446a9367bf544`); never base new Android work on it.
- Complete recursive Git blob inventory: 252 files, 114 main Java, 42 JVM test files, 36 Android test files. See inventory.json. File counts are not test case counts.
- Baseline CI: [run 47395544427](https://github.com/enaclee/enaverse-pc/actions/runs/47395544427), build/unit/static lint/native ABI/alignment, API26 and second emulator jobs successful; publish-release skipped. No signed release or physical performance proof.
- Java17/C++ JNI, min26/target35/compile35, NDK28.2.13676358, CMake3.22.1, Gradle8.9, OkHttp4.12.0, AndroidX Core1.13.1. VersionCode 70008, 7.0.0-alpha08-native-dev. No dependency changes in R00.
- Manifest public INTERNET, explicit dataSync foreground service, notification and user-approved update installer; service/provider not exported. No assistant runtime or desktop product.

## Evidence
The owner-provided research-export-v1 ZIP is a stopped-analysis snapshot. Reopened manifest and SQLite copies: all eight DBs quick_check ok; market schema7, 102764 bars and lineage rows, 0 conflicts, 7 flow_minutes, 0 forecasts/forecast_points/scalp_points/prediction_provenance, 113 model attempts/61 membership rows, 19 regime observations/11 markers, 16 research transitions. Cohort/prospective/lifecycle/hypothesis tables empty. Event captures, datasets, holdout and walk-forward archives excluded/missing. No raw user archive or private notes committed. Prior video audit: 125 sampled frames at three-second intervals; all-frame decoding is not all-frame visual review; audio not analyzed. This snapshot cannot establish a full-session capture denominator, actual predictive accuracy or cause of a network outage.

## Limitations
R00 is inventory plus targeted static source inspection, not a line-by-line audit of all 252 files. Existing green CI is for the exact baseline tree, not a fresh run of R00 or future patches. Physical device, raw trade trace, long session, real out-of-sample results and signed upgrade remain open. No source runtime or schema modifications in this stage. No merge to stable or publish.
