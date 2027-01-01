from pathlib import Path
import hashlib,re
root=Path(__file__).resolve().parents[1]
repo=root.parent
src=root/"app/src/main/java/com/enaclee/enaverse"
# Retired PC product sources must not return to the Android-only repository root.
assert not list(repo.glob("*.py")), "Root-level Python application/runtime is not allowed"
assert not (repo/"start.cmd").exists(), "Retired PC launcher returned"
assert not (repo/"web").exists(), "Retired HTML/CSS/JavaScript UI returned"
assert not (repo/"tests").exists(), "Retired PC-only test suite returned"
files=list(src.rglob("*.java"))
assert not any(p.stem.startswith("Assistant") for p in files), "Retired in-app assistant source returned"
assert not any(re.search(r"\b(?:WebView|WebViewClient|WebChromeClient)\b",p.read_text()) for p in files), "HTML/WebView product UI returned"
assert not list((root/"app/src/main").rglob("*.html")), "HTML product assets returned"
expected={"AnalysisService","MainActivity","MarketChart","Market","Book","VolumeProfile","Structure","CrossMarket","LevelStudy","Forecast","Engine","Liquidations","PriceActivity","MarketContext","OrderFlow","StageMonitor","ChartSeries","ScalpStudy","ScalpStructure","FlowResearch","ResearchBackup","Store","BybitFeed","NativeKnn","FeatureCache","ResearchEvidence","AgentCoordinator","ResearchExperience","LeadLagStudy","ResearchGraph","DataQuality","DeviceBudget","ResearchLedger","BuildIdentity","DerivativeState","TopBook","FeedTelemetry","SubscriptionTracker","FeedRepairPolicy","InstrumentRegistry","PredictionGate","EvidenceBackup","ReplayWindow","EventRecorder","EventCaptureReader","EventReplay","ResearchDataset","DatasetArchive","HistoryPlan","HistoryPage","FeatureFrame","FeatureStore","MicroFeatures","CrossFeatures","RegimeDetector","RegimeCandidates","RegimeJournal","RegimeStudy","IndependentValidation","ProspectivePlan","ProspectiveJournal","ProspectiveEvaluation","JournalValidation","ModelInputIdentity","ModelAttemptJournal","TrainingMembership","PredictionProvenance","ActualModelCohort","WalkForward","WalkForwardArchive","MultiMarketStudy","MultiMarketArchive","HistoricalSampleGate","ValidationStatistics","FrozenHoldout","HoldoutRegistry","ActualCohortPlan","ModelAdapter","RidgeReturnModel","ModelLibraryStudy","ScalpV2Study","RegimeForecastStudy","RegressionFamilyStudy","FlowAblationStudy","VolatilityRangeStudy","ResearchStudyRegistry","ResearchExperimentArchive","ModelArtifactCodec","ForecastDecisionGate","IntervalCalibration","ProbabilityCalibration","CalibrationStudy","FamilyIntervalAudit","CandidateGenerator","HypothesisEngine","HypothesisJournal","HypothesisWorker","HypothesisScheduler","LifecycleStudy","DriftMonitor","ModelLifecycle","LifecycleQualification","ChampionChallenger","ResearchMemoryAgent","IngressQueue","IngressPartitions","LatencyWindow","ResearchTaskGraph","Workspace","MarketPresentation","ObservationNotes","ScenarioGuard","MarketPulse","ResearchZip","HistoryGap","MarketQualityFile","MarketObservationArchive","HistoryProgress","FlowCoverageLedger","LiveMarketState","ScenarioEventJournal","LiveCrossContext","ChartViewport","FootprintModel","ChartEvidence","HeatmapModel","FlowSeries","SampledIndicators","WindowProfile","MomentumSeries","AnalyticsPanel","EvaluationAudit","CohortAudit","EvaluationIndex","ChartTape","PairDynamics","ResearchActivityPolicy","AutomaticFeatureArchive","LivePressure","MicrostructureChart","LivePressureArchive","ChartStudies","DesignSystem","AutoScalp","MarketSessions","MarketSampling","MarketLinkStudy","MinuteRidge","MinuteQuality","AutoScalpMemory","ScalpTimeline","AutoScalpAudit","LongTermEvidence"}
expected.update({"ExecutionMap","FlowContext","MinuteContest","ChartKind","ImpactChart","ChartLevels","CandleFlow","DepthImpact","FlowOutlook","AutoScalpDisplay","PressureSeries","FlowGuard","MinuteLab"})
expected.update({"ContradictionMemory","AdaptiveStudyWindow","ResearchCompetition","SealedQualificationReplay"})
expected.update({"DecisionHistory","MinuteCalibration","MinuteSpecialists","TargetQuotes","ResearchSchedule","BackgroundResearch","AutomaticQualification","ReplayTargets"})
expected.update({"AppHealth","VenueRange","VenueMatrix","VenueStudy","VenueProtocol","VenueFeed","VenueSession","VenueHistory","VenueCard","MarketCards","QuickReadings"})
assert expected=={p.stem for p in files}, "inventory mismatch"
for p in sorted(files):
    s=p.read_text()
    expected_package="com.enaclee.enaverse"+("."+str(p.parent.relative_to(src)).replace("/",".") if p.parent!=src else "")
    assert f"package {expected_package};" in s,p
    assert not re.search(r"/v5/(order|position|wallet|account|trade)/",s),p
    assert "http://" not in s,p
    assert not re.search(r"api\.openai\.com|auth\.openai\.com|chatgpt\.com|\bAssistant(?:OpenAI|Runtime|Memory|GitHub|Vault|Loop|OAuthProtocol)\b",s),p
    assert not re.search(r"(?i)(paperEnabled|class Paper|api[_-]?secret|X-BAPI-API-KEY)",s),p
    print(hashlib.sha256(p.read_bytes()).hexdigest()[:16],p.relative_to(root))
gradle=(root/"app/build.gradle").read_text()
assert not re.search(r"(?i)(openai|langchain|llm[_-]?sdk|litellm)",gradle), "AI assistant dependency returned"
manifest=(root/"app/src/main/AndroidManifest.xml").read_text()
assert 'usesCleartextTraffic="false"' in manifest
assert ".AssistantActivity" not in manifest
assert 'android.permission.INTERNET' in manifest
assert "android.permission.SYSTEM_ALERT_WINDOW" not in manifest
assert 'android:foregroundServiceType="dataSync"' in manifest
assert 'android:exported="false"' in manifest
assert "com.enaclee.enaverse" in (root/"app/build.gradle").read_text()
assert 'android.permission.REQUEST_INSTALL_PACKAGES' not in manifest
assert 'FileProvider' not in manifest and '.updates' not in manifest
assert not (root/"app/src/main/res/xml/update_paths.xml").exists()
assert not (src/"data/AppUpdater.java").exists()
topics=(src/"core/FeedTelemetry.java").read_text()
feed=(src/"data/BybitFeed.java").read_text()
for prefix in ("publicTrade.","kline.1.","orderbook.1.","orderbook.50.","tickers.","allLiquidation."):
    assert prefix in topics, "Missing public topic "+prefix
for caller in ("Topic.TRADES","Topic.M1","Topic.L1","Topic.L50","Topic.TICKER","Topic.LIQUIDATIONS","t.prefix+m.symbol","core.feedMessage("):
    assert caller in feed, "Missing topic integration "+caller
print("Inventory and public-network checks passed; this is not a security or Android runtime proof.")

# Android-only product boundary: no desktop worker/source set or unsupported desktop Java runtime.
assert not (root.parent/"research-pc").exists(), "Retired desktop worker returned"
settings=(root/"settings.gradle").read_text()
assert re.findall(r"(?m)^\s*include\s+['\"]([^'\"]+)['\"]",settings)==[":app"], "Unexpected Android module"
for p in files:
    s=p.read_text()
    assert not re.search(r"(?m)^\s*import\s+(?:java\.awt\.|javax\.swing\.|javafx\.|java\.lang\.management\.|com\.sun\.|jdk\.)",s), "Desktop-only Java API: "+str(p)
    assert not re.search(r"\b(?:ProcessBuilder|Runtime\s*\.\s*getRuntime\s*\(\s*\)\s*\.\s*exec)\s*\(",s), "External process in APK: "+str(p)
    assert not re.search(r"research-pc|com\.enaclee\.research\.",s), "Retired PC module reference: "+str(p)
print("Android-only source boundary passed; this is static coverage, not physical-device proof.")

# Retired CFD product and transports must not return. Migration key names are allowed.
assert not re.search(r"com\.google\.firebase",gradle), "Retired Firebase dependency"
for p in files:
    assert not re.search(r"com\.google\.firebase|cfd_live/v1/latest|cfd_test/v1/latest|FirebaseCfdPanel|chooseCfd|CFD_SYMBOL",p.read_text()),p
assert not (root/"firebase").exists(), "Retired Firebase test infrastructure"

