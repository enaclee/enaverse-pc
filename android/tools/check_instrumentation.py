"""Fail closed on incomplete, skipped or failed AndroidJUnitRunner raw output."""
import argparse
import json
import re
from pathlib import Path

REQUIRED = {
    "BuildIdentityDeviceTest": {"installedArtifactMatchesRequestedCommit", "upgradeFixtureSurvivesAndMigrates"},
    "ArchiveQueryDeviceTest": {"databaseCursorPreservesEveryForecastHorizon"},
    "NativeDeviceTest": {"nativeBatchParity"},
    "EventCaptureDeviceTest": {"actualPrivateCaptureVerifiesOnlyAfterWriterCloses"},
    "DatasetDeviceTest": {"frozenDatasetDoesNotChangeWhenMarketArchiveChanges"},
    "MultiMarketDeviceTest": {"fixedCatalogRoundtripAndNoFuturePeerOrTestAccess"},
    "FamilyIntervalAuditDeviceTest": {"earlyOnlyExpansionAndLaterMetrics", "insufficientCalibrationRefusesAllHorizons"},
    "HypothesisEngineDeviceTest": {"plantedVolumeEffectAndNullHoldout", "missingSourcesAndTestMutation", "matchedLeadLagControlsFixedFactor"},
    "com.enaclee.enaverse.data.HypothesisJournalDeviceTest": {"durableDuplicateAndRetestExecution"},
    "LifecycleStudyDeviceTest": {"fixedFitMaturedLabelsAndTestIsolation", "futureWindowAndInsufficientEvidence", "controlledDriftAndDelayedLabels", "researchChampionGateRejectsWeakOrUnmatchedEvidence", "datasetBoundVerificationRejectsSelfConsistentWrongTraining", "calibrationRefusesAlteredEvidence"},
    "com.enaclee.enaverse.data.ModelLifecycleDeviceTest": {"restartAndBlockedPromotionRace", "interruptedTrainingPreservesReservation", "actualPointerCasAndRollbackFixture"},
    "com.enaclee.enaverse.data.ResearchZipDeviceTest": {"actualDatabaseArchiveAndManifest","exportBeyondLegacyEntryCeilingPreservesEveryFile","completedPersistentJournalDoesNotBlockExportButUnknownJournalDoes","oneTouchDownloadsExportPublishesVerifiedArchive","segmentRotationAndSessionAuditRetainMissingEvidence","legacyLearningFilesArePreservedWithoutSeedingTheNewPolicy","corruptLearningMemoryCannotBecomeTrainingState","coldStorageVerifiesBeforeDeletingAndRejectsIdentityConflict","datedInstrumentMemoryAndLongTermFeatureNames"},
    "WorkspaceDeviceTest": {"actualWorkspacesKeepChartAndOfflineStates", "filteredJournalPreservesUnknownAndConflict", "scalpWorkspaceOfflineAndLocalNotes", "nativeChartDrawAndGesturesOnIsolatedObservedFixture", "designSystemTargetsAndTheme"},
    "PerformanceFixtureDeviceTest": {"burstSlowConsumerAndNativeParity", "concurrentBoundedQueueShutdown","separateFeedQueuesPreserveOtherChannelDuringBurst","rawFrameAccountingBalancesOverflowReconnectAndShutdown"},
    "CalibrationDeviceTest": {"intervalRankAndTemperatureHeldOut", "actualCalibrationDagExplanationAndTestIsolation"},
    "ModelArtifactScopeDeviceTest": {"typedScopeAndArtifactMismatchAreRejected"},
    "ResearchRegistryDeviceTest": {"registryUniqueAndAdvancedGateBlocked", "sharedRunnerBindsProtocolAndReusesVerifiedResult"},
    "VolatilityRangeDeviceTest": {"zeroVolAndNoHitGoldenAndTestIsolation"},
    "FlowAblationDeviceTest": {"actualFlowAblationCausalMatchedAndTestInvariant"},
    "RegressionFamilyDeviceTest": {"fixedOptimizersAndAblationAreCausal"},
    "RegimeForecastDeviceTest": {"actualRegimeForecastCausalFitAndTestMutation"},
    "ScalpV2DeviceTest": {"actualMatchedAnalogExperimentAndFutureMutation"},
    "ModelLibraryDeviceTest": {"deterministicArtifactCausalFitAndOod", "libraryDagDoesNotUseTestAndRetainsDenominator", "trainOnlyOnDeviceExcludesTestAndRefusesEmpty"},
    "FrozenHoldoutDeviceTest": {"testPricesCannotAlterFitAndOverlappingTrialIsConsumed","streamingRegistryRetainsReservationsBeyondFormerLimit"},
    "WalkForwardDeviceTest": {"testPartitionMutationCannotChangeWalkForwardAndTrainIsPurged"},
    "com.enaclee.enaverse.data.AdaptiveModelLifecycleDeviceTest": {"directClaimAlsoChecksScheduleAndReplayBindsTrigger","blockedPredecessorsDoNotFreezeOrStarveReadyWork"},
    "ActualCohortDeviceTest": {"allSlotsRetainedAndSealSurvivesReopen", "commonOriginsExcludeUnmatchedAndDisputedEvidence", "cannotSealOrReplaceFuturePlan", "migrationRetainsOriginalSchedule", "independentMarketsAndRepeatedSeriesSurviveRestart", "observationsAreScopedBySeries", "migrationPreservesClosedEvidence"},
    "BackgroundResearchDeviceTest": {"cleanInstallExplicitGrantRotationRestartAndRevocation", "forecastAloneTriggersOneFutureStudyAndNextSeries"},
    "com.enaclee.enaverse.BackgroundResearchSwitchDeviceTest": {"consentIsOffInitiallyAndSurvivesActivityRestart"},
    "AtomicProvenanceDeviceTest": {"missingEvidenceRollsBackBothFamiliesAndLegacyRemainsUnknown", "v6MigrationRetainsLegacyAndV7EvidenceRoundTrips","publicationBeyondFormerCountQuotaStillCommitsAtomically"},
    "ModelAttemptDeviceTest": {"firstStatusIsImmutableAndTransitionsPersist", "filteredStatusHistoryIsObservedNotScheduled","v2UpgradeRetainsRowsAndIndexesObservedTime"},
    "JournalValidationDeviceTest": {"auditJoinsBothFamiliesAndKeepsUnknownOutcomesSeparate"},
    "ProspectiveDeviceTest": {"registrationPersistsAndCannotBeReplaced", "sealedEvaluationAccountsForEverySlotAndSurvivesReopen", "prematureAndCorruptInputsNeverScore"},
    "RegimeDeviceTest": {"immutableJournalPreservesActualConfirmationTimeAndRejectsReplay","appendBeyondFormerLifetimeQuotaRetainsHistory"},
    "FeatureDeviceTest": {"strictFeatureFrameMatchesFrozenReplayAndRejectsFutureInputs", "liveFeatureCallerWorksOnIsolatedEngineWithoutNetwork"},
    "ResearchLedgerDeviceTest": {"archiveOnlyStateChangesAndPreserveTransitions", "evidenceBackupRoundtripAndRejectDamage"},
    "StoreDeviceTest": {
        "reobservedBarRecoversInterruptedAvailabilityWithoutBackdating",
        "blockedBarCommitDoesNotHoldMarketMonitor","publicationWaitDoesNotHoldMarketMonitor",
        "migrationRetainsHistoryAndJournal",
        "migration2And4RetainExistingTablesAndRows",
        "flowArchiveIsImmutableAndMigrationPreservesRows",
        "chartViewportStateControls",
        "portableBackupRestoresAllTablesAndRejectsDamage",
        "scalpJournalIsSeparateImmutableAndBackupCompatible",
        "migration3AndLegacyBackupRetainArchive",
        "serviceNotExportedAndNoTradingPermissions",
        "observedLineageAndConflictsSurviveBackup",
        "publicationGateAppliesToBothModels",
        "observedOutcomesAreAtomicAndRetainRealTimes",
        "migration5DoesNotInventLegacyOutcomeTimes",
        "replayUsesOnlyDecisionAvailableBars",
    },
}

def validate(raw, required=REQUIRED):
    statuses, finals, errors = [], [], []
    fields = {}
    totals = set()
    started, passed = set(), set()
    for line in raw.splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: "):
            key, sep, value = line[len("INSTRUMENTATION_STATUS: "):].partition("=")
            if sep:
                fields[key] = value.strip()
        elif line.startswith("INSTRUMENTATION_STATUS_CODE:"):
            try:
                code = int(line.partition(":")[2].strip())
            except ValueError:
                errors.append("Malformed status code")
                fields = {}
                continue
            statuses.append(code)
            identity = (fields.get("class", ""), fields.get("test", ""))
            if "numtests" in fields:
                try:
                    totals.add(int(fields["numtests"]))
                except ValueError:
                    errors.append("Malformed test count")
            if code in (0, 1):
                if not all(identity):
                    errors.append("Missing test identity")
                elif code == 1:
                    if identity in started:
                        errors.append("Duplicate test start: " + repr(identity))
                    started.add(identity)
                elif identity not in started or identity in passed:
                    errors.append("Unmatched/duplicate test completion: " + repr(identity))
                else:
                    passed.add(identity)
            else:
                errors.append("Non-passing test status: " + str(code) + " " + repr(identity))
            fields = {}
        elif line.startswith("INSTRUMENTATION_CODE:"):
            finals.append(line.partition(":")[2].strip())
        elif line.startswith(("INSTRUMENTATION_FAILED", "INSTRUMENTATION_ABORTED", "INSTRUMENTATION_RESULT: shortMsg=")):
            errors.append(line[:400])
    if finals != ["-1"]:
        errors.append("Missing or unsuccessful final instrumentation code: " + repr(finals))
    if totals != {len(passed)} or not passed or started != passed:
        errors.append("Incomplete test run: declared=" + repr(totals) + " started=" + str(len(started)) + " passed=" + str(len(passed)))
    for cls, methods in required.items():
        for method in methods:
            qualified = cls if "." in cls else "com.enaclee.enaverse.core." + cls
            if (qualified, method) not in passed:
                errors.append("Required test not passed: " + cls + "#" + method)
    if "FAILURES!!!" in raw:
        errors.append("JUnit failure summary")
    return {"ok": not errors, "passed": len(passed), "started": len(started),
            "declared": sorted(totals), "tests": sorted(c + "#" + m for c, m in passed),
            "errors": errors}

def self_test():
    sample = "\n".join(
        "INSTRUMENTATION_STATUS: class=com.enaclee.enaverse.core.Fixture\n"
        "INSTRUMENTATION_STATUS: test=ok\n"
        "INSTRUMENTATION_STATUS: numtests=1\n"
        "INSTRUMENTATION_STATUS_CODE: " + str(code)
        for code in (1, 0)
    ) + "\nINSTRUMENTATION_CODE: -1\n"
    required = {"Fixture": {"ok"}}
    assert validate(sample, required)["ok"]
    data_sample = sample.replace("com.enaclee.enaverse.core.Fixture", "com.enaclee.enaverse.data.Fixture")
    assert validate(data_sample, {"com.enaclee.enaverse.data.Fixture": {"ok"}})["ok"]
    assert not validate(data_sample, required)["ok"]
    for bad in (sample.replace("CODE: 0", "CODE: -2"),
                sample.replace("CODE: 0", "CODE: -3"),
                sample.replace("CODE: 0", "CODE: -4"),
                sample.replace("numtests=1", "numtests=2"),
                sample.replace("INSTRUMENTATION_CODE: -1", ""),
                sample.replace("INSTRUMENTATION_CODE: -1", "INSTRUMENTATION_CODE: 0"),
                sample + "INSTRUMENTATION_FAILED: crash\n",
                "", sample.replace("test=ok", "test=other")):
        assert not validate(bad, required)["ok"], bad
    print("Instrumentation validator self-test passed (12 cases).")

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("log", nargs="?")
    ap.add_argument("--json")
    ap.add_argument("--self-test", action="store_true")
    args = ap.parse_args()
    if args.self_test:
        self_test()
        return 0
    if not args.log:
        ap.error("log is required")
    result = validate(Path(args.log).read_text(encoding="utf-8", errors="replace"))
    report = json.dumps(result, indent=2, ensure_ascii=False)
    if args.json:
        Path(args.json).write_text(report + "\n", encoding="utf-8")
    print(report)
    return 0 if result["ok"] else 1

if __name__ == "__main__":
    raise SystemExit(main())
