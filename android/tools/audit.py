from pathlib import Path
import hashlib,re
root=Path(__file__).resolve().parents[1]
src=root/"app/src/main/java/com/enaclee/enaverse"
files=list(src.rglob("*.java"))
expected={"AnalysisService","MainActivity","MarketChart","Market","Book","VolumeProfile","Structure","CrossMarket","LevelStudy","Forecast","Engine","Liquidations","PriceActivity","MarketContext","OrderFlow","StageMonitor","ChartSeries","ScalpStudy","ScalpStructure","FlowResearch","ResearchBackup","AppUpdater","Store","BybitFeed","NativeKnn","FeatureCache","ResearchEvidence","AgentCoordinator","ResearchExperience","LeadLagStudy","ResearchGraph","DataQuality","AssistantContext","AssistantMemory","AssistantPrompt","AssistantActivity","AssistantVault","AssistantOAuthProtocol","AssistantOpenAI","ChatExport","DeviceBudget","ResearchLedger","ReasoningSettings","SourcePatch","AssistantGitHub","AssistantLoop","AssistantEvents","AssistantRuntime","AssistantMarkdown","BuildIdentity","DerivativeState","TopBook","FeedTelemetry","SubscriptionTracker","FeedRepairPolicy","InstrumentRegistry","PredictionGate","EvidenceBackup","MemoryCipher","MemoryBackup","ReplayWindow","EventRecorder","EventCaptureReader","EventReplay","ResearchDataset","DatasetArchive","HistoryPlan","HistoryPage","FeatureFrame","FeatureStore","MicroFeatures","CrossFeatures","RegimeDetector","RegimeCandidates","RegimeJournal","RegimeStudy","IndependentValidation","ProspectivePlan","ProspectiveJournal","ProspectiveEvaluation","JournalValidation","ModelInputIdentity","ModelAttemptJournal","TrainingMembership","PredictionProvenance","ActualModelCohort","WalkForward","WalkForwardArchive","MultiMarketStudy","MultiMarketArchive","HistoricalSampleGate","ValidationStatistics","FrozenHoldout","HoldoutRegistry","ActualCohortPlan","ModelAdapter","RidgeReturnModel","ModelLibraryStudy","ScalpV2Study","RegimeForecastStudy","RegressionFamilyStudy","FlowAblationStudy","VolatilityRangeStudy","ResearchStudyRegistry","ResearchExperimentArchive","ModelArtifactCodec","ForecastDecisionGate","IntervalCalibration","ProbabilityCalibration","CalibrationStudy","FamilyIntervalAudit","CandidateGenerator","HypothesisEngine","HypothesisJournal","HypothesisWorker","HypothesisScheduler","LifecycleStudy","DriftMonitor","ModelLifecycle","LifecycleQualification","ChampionChallenger","ResearchMemoryAgent","IngressQueue","LatencyWindow","ResearchTaskGraph","Workspace","MarketPresentation","ObservationNotes"}
assert expected=={p.stem for p in files}, "inventory mismatch"
for p in sorted(files):
    s=p.read_text()
    expected_package="com.enaclee.enaverse"+("."+str(p.parent.relative_to(src)).replace("/",".") if p.parent!=src else "")
    assert f"package {expected_package};" in s,p
    assert not re.search(r"/v5/(order|position|wallet|account|trade)/",s),p
    # Official inbound OAuth loopback only; no external cleartext networking.
    checked=s.replace('"http://127.0.0.1:"+port+"/auth/callback"', "") if p.stem=="AssistantOpenAI" else s
    assert "http://" not in checked,p
    assert not re.search(r"(?i)(paperEnabled|class Paper|api[_-]?secret|X-BAPI-API-KEY)",s),p
    print(hashlib.sha256(p.read_bytes()).hexdigest()[:16],p.relative_to(root))
manifest=(root/"app/src/main/AndroidManifest.xml").read_text()
assert 'usesCleartextTraffic="false"' in manifest
assert 'android.permission.INTERNET' in manifest
assert "android.permission.SYSTEM_ALERT_WINDOW" not in manifest
assert 'android:foregroundServiceType="dataSync"' in manifest
assert 'android:exported="false"' in manifest
assert "com.enaclee.enaverse" in (root/"app/build.gradle").read_text()
assert 'android.permission.REQUEST_INSTALL_PACKAGES' in manifest
assert 'android:grantUriPermissions="true"' in manifest
assert 'path="updates/"' in (root/"app/src/main/res/xml/update_paths.xml").read_text()
topics=(src/"core/FeedTelemetry.java").read_text()
feed=(src/"data/BybitFeed.java").read_text()
for prefix in ("publicTrade.","kline.1.","orderbook.1.","orderbook.50.","tickers.","allLiquidation."):
    assert prefix in topics, "Missing public topic "+prefix
for caller in ("Topic.TRADES","Topic.M1","Topic.L1","Topic.L50","Topic.TICKER","Topic.LIQUIDATIONS","t.prefix+m.symbol","core.feedMessage("):
    assert caller in feed, "Missing topic integration "+caller
print("Inventory and public-network checks passed; this is not a security or Android runtime proof.")
