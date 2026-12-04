# ENAVERSE / ENACORE — карта продолжения разработки
Срез исходников: 8ca990380ca13479a4ce93b6981947565c4a2d1d, android-l12-workspaces-candidate. CI #147 green: https://github.com/enaclee/enaverse-pc/actions/runs/47347110823. Дерево: 281 tracked blob, без truncation. Это инвентаризация дерева и статическая сверка ключевых вызывающих модулей, не построчный аудит всех 281 файлов и не доказательство рыночной точности.

## Что создаём
ENACORE — единая адаптивная количественная система для анализа публичных рынков, ENAVERSE — её пользовательский интерфейс. Не торговый робот. Нет исполнения ордеров, биржевых секретов, автоматических позиций. Исследовательский replay, тесты прогнозов и гипотезы разрешены. Android Java/C++ JNI, одно APK, русский монохром; PC отдельно и опционально. Корневые README/PROJECT_MEMORY описывают старый PC demo, не заменяют android/PROJECT_MEMORY.md. Не переносить legacy paper.py и MT5 в Android. Не менять main/android-v7.

## С чего начать каждый новый чат
1. Список веток и HEAD, последний CI именно этого SHA, наличие более новых candidate. Не предполагать, что основная ветка самая новая.
2. android/docs/MASTER_PLAN.md (все L00–L15), android/PROJECT_MEMORY.md (решения), android/docs/PROJECT_STATE.md (последняя запись), данный файл (навигация), AUDIT_FINDINGS.md (исторический backlog), TEST_MATRIX.md, DATA_CONTRACT.md, MODEL_REGISTRY.md, соответствующие Lxx_ACCEPTANCE.md.
3. Открыть весь код меняемого модуля, вызывающий код, тесты и контракты. Сверить статусы с CI, а не доверять старому NOT_STARTED или CI pending. Не повторять уже сделанное.
4. Минимальный связанный патч, негативные тесты, проверить новый CI, обновить checkpoint. Не менять стабильную ветку, не публиковать релиз без разрешения. Если нет среды выполнения, зафиксировать, не утверждать локальный прогон.

## Реальная карта связей
Пути Java ниже относительно android/app/src/main/java/com/enaclee/enaverse/.
| Область | Вход и вызывающие точки | Выход и проверка |
|---|---|---|
| L01 сеть | AnalysisService -> data/BybitFeed -> core/IngressQueue -> core/Engine; Market, InstrumentRegistry, SubscriptionTracker, FeedTelemetry, Book, TopBook, DerivativeState | Public spot/linear WS + REST; generation/sequence/freshness; Store, EventRecorder; без private API |
| L02 хранение | Engine.insert/archive -> data/Store (enacore7.db schema 7), provenance/outcomes | bars/lineage/conflicts; транзакции; неизменяемые origin/horizon; ResearchBackup/EvidenceBackup отдельно от MemoryBackup |
| L03 исследовательские данные | EventRecorder -> EventCaptureReader/EventReplay; Store.replayWindow -> ReplayWindow -> ResearchDataset/DatasetArchive | As-of, реальные availability; frozen partitions/holdout; HistoryPlan/HistoryPage; отсутствие данных не восстанавливать выдуманным потоком |
| L04 признаки | Engine.calculate -> FeatureCache/FeatureStore/FeatureFrame, MicroFeatures, CrossFeatures; Structure, LevelStudy, MarketContext, PriceActivity, VolumeProfile, OrderFlow, Liquidations | Описательные факты и кандидаты; общий CrossMarket граф, computeFlow считает каждую пару один раз; не все признаки потребляются текущей моделью |
| L05 режимы | Engine.computeRegime -> RegimeDetector/RegimeStudy/RegimeJournal | Наблюдаемые режимы; не прогноз и не причинность |
| L06 legacy + validation | Engine.calculate -> Forecast (target instruments), Engine.computeScalp -> ScalpStudy + FlowResearch + LeadLagStudy + ResearchExperience + ResearchGraph -> ResearchLedger | PredictionGate, ModelInputIdentity, TrainingMembership, PredictionProvenance; ModelAttemptJournal/ActualModelCohort/ProspectiveJournal; WalkForward/MultiMarketStudy/FrozenHoldout/ValidationStatistics; prospective != validated |
| L07–L08 лаборатория | MainActivity maintenance -> ResearchStudyRegistry -> archives -> RidgeReturnModel/ModelLibraryStudy/ScalpV2Study/RegimeForecastStudy/RegressionFamilyStudy/FlowAblationStudy/VolatilityRangeStudy -> ModelAdapter/ModelArtifactCodec -> CalibrationStudy/FamilyIntervalAudit/ForecastDecisionGate | portable research artifacts, paired metrics and abstention, no live promotion; PredictionGate legacy journal guard != ForecastDecisionGate research policy |
| L09 гипотезы | CandidateGenerator -> HypothesisEngine -> HypothesisWorker/HypothesisJournal -> HypothesisScheduler called by Engine.computeHypothesisRetest | ограниченные заранее определённые тесты и повторные проверки, журнал не равен доказательству causality |
| L10 жизненный цикл | ModelLifecycle/LifecycleStudy/LifecycleQualification -> Engine.computeLifecycleShadow -> DriftMonitor/ChampionChallenger/ResearchMemoryAgent | frozen TRAIN -> reserved OOS -> actual shadow -> owner approved research reference/rollback; production blocked; fresh retraining only maintenance |
| L11 ресурсы | Engine -> AgentCoordinator (two periodic lanes), ResearchTaskGraph, StageMonitor, DeviceBudget, LatencyWindow; NativeKnn JNI -> app/src/main/cpp/native_knn.cpp | bounded queue, telemetry, optional deferral; no independent agent process per market; no proven ARM speedup |
| L12 UX | MainActivity -> Engine/View + Store history; ui/Workspace, MarketPresentation, MarketChart, ChartSeries; data/ObservationNotes | Market/CScalp/Research/History/Assistant; notes local not model evidence; chart interval != forecast horizon |
| L13 assistant | AssistantActivity -> AssistantPrompt/Context + AssistantMemory -> AssistantOpenAI + AssistantLoop -> AssistantRuntime -> Engine or AssistantGitHub (pinned public scope) | local account-scoped turns; review-only SourcePatch, not trading or second market engine. AssistantVault/OAuthProtocol and encrypted backup separate. Shared notes are currently unscoped, not multi-chat. |
| L14–L15 | root Python PC demo legacy separate; android/data/AppUpdater and .github/workflows | later portable research/verified extra feeds and signed release; no release on development branch |

## Важные ограничения и текущий backlog
- Market.defaults содержит 17 стартовых инструментов: шесть crypto (BTC ETH SOL XRP DOGE HYPE) x spot/linear + пять gold proxies/contracts. Семь targets (six linear crypto + linear:XAUUSDT); XAUT/PAXG reference, not CFD. Наличие в каталоге не означает live listing; датированные инструменты динамические. Все активные потоки общие, CScalp heavy research selected own/peer only; не изображать как все модели для всех потоков.
- L06_REAL_DATA.md: 522 общих M1, Python reference only; нет устойчивого преимущества, h4/h5 insufficient. Новые модели research-only. Не считать green CI или cross-correlation доказательством прогнозного качества.
- Engine.calculate имеет общий snapshot, но публикация и SQLite пишутся под Engine monitor; Store synchronized не равен dedicated writer. L11 full single-writer / live stress / physical ARM / thermal / UI jank открыты.
- Global nonoverlap OOS/TEST registry across modules и полный live/replay feature parity не доказаны.
- L12 baseline CI146 + filter improvement CI147 green. Открыты: abstention history, полные workflow и physical accessibility/landscape, verified live comparison; user notes отдельно и ограничены 64.
- L13: turns(profile) + global notes, нет chats/messages/turn_tools schema. Старый retrieval OFFSET 20 пропускает строки, не вошедшие в char cap. Следующий патч устраняет это, не объявлять весь L13 готовым. Проверять account/privacy scopes и migration/backup прежде, чем добавлять multi-chat; реальный OAuth/tool roundtrip только с разрешением.
- Audit tracker содержит устаревшие состояния (M03/M06/M08/I01–I03/U01/U02); не закрывать их без критериев. Актуальные промежуточные evidence в L06–L12 acceptance/PROJECT_STATE.

## Definition of done
Для каждого узла source/units/as-of/availability/version/quality, для модели immutable actual evidence and baseline; отсутствие данных = reason. Engineering CI отдельно от live market data и independent OOS/shadow. Никаких обещаний прибыльности. Следующий шаг: CI нового патча, завершение L12 acceptance gaps, затем L13 schema migration/isolated memory and tools. Сохранять прежние данные.

Follow-up: L12 now exposes observed status history via Engine.attemptHistory / ModelAttemptJournal.statusHistory / MainActivity, with market/family/period/build/status filters and JSON export. Details limited to 50, no complete scheduled denominator. CI pending.
