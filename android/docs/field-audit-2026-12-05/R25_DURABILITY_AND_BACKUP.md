# R25 — durability and verified incremental backup (70030)
Base R24 8ac0496, CI #64 passed build, API26 and current device suite, accepted focused preview. No change to AutoScalp formula, chart, M1 horizon, package, launcher or one-touch full ZIP action.

## Legacy storage admission
- PredictionProvenance: remove 100,000 lifetime records and 32 MiB lifetime membership limits and the full-table count/sum scans in every admission. Store checks 256 MiB filesystem reserve for evidence-bearing publications. Preserve the existing transaction that commits the forecast, points, membership and provenance together. Retain the old public constants as deprecated source compatibility, not enforced limits. Audit validates byte lengths, membership hashes, point identity, and orphan membership; no rejection based solely on historical count/size. Store integrity/capacity report now distinguishes storage availability and recent payload rate from a guarantee of total SQLite growth. No database schema change.
- RegimeJournal: remove 20,000 lifetime rows; preserve chronological/immutable admission, bounded record and query windows and free-storage reserve.
- HypothesisJournal: remove fixed 128 lifetime jobs and 64 MiB total payload quota, preserve per-result bound and actual disk reserve. Count PENDING/RUNNING retests only toward active queue limit 64; do not delete completed/failed history or retroactively change reserved windows. Previously refused retests remain recorded. 
- ModelLifecycle: remove fixed 32 lifetime candidates, 10,000 events and 64 MiB total report quota; preserve bounded reports, fixed validation schedule, overlap exclusion, state transitions and filesystem reserve. Old public constant kept for source compatibility. 
- Device fixtures add synthetic unrelated rows at old 100k and 20k boundaries to verify new atomic publication/observed-state append and duplicate rejection. These are storage tests, not market evidence. Existing hypothesis/lifecycle tests remain mandatory. No claims of physical throughput or indefinite available storage.

## Incremental backups (offline tool)
The new `android/tools/incremental_backup.py` creates a checked file-level delta between two complete ENAVERSE export ZIPs, preserving exact target manifest and file contents. Reconstructs a full analysis ZIP with the exact base manifest hash and changed files; detects wrong base, missing/extra entries, corrupted data, and existing output. No path extraction or modification/deletion of originals; temporary output verified and published using atomic no-overwrite hard link (filesystem support required).
```
python3 android/tools/incremental_backup.py --max-gib 4 create BASE.zip NEW.zip DELTA.zip
python3 android/tools/incremental_backup.py --max-gib 4 rebuild BASE.zip DELTA.zip REBUILT.zip
python3 android/tools/verify_recovery.py --max-gib 4 --full REBUILT.zip
```
Keep exact base until reconstruction and recovery trial succeed. Changed SQLite/WAL files copied whole, not byte-page patches. ZIP container compression/metadata may differ; all manifested file bytes and manifest are exact. No mobile delta export yet: the existing single button still produces a standalone full ZIP, so user is never dependent on a base they may have deleted. The offline tool reduces redundant storage/transfer after full ZIPs exist, not phone export volume automatically.
CI fixture verifies round trip, removed WAL path, wrong base, changed-file corruption, no overwrite. Local explicit byte budget and 1024 entry guard remain.

## Remaining and decisions
Do not remove the fixed holdout registry quota blindly: its present verify-all path loads metadata and recomputes every old report before new reservations; redesign into bounded read/verification without weakening non-reuse guarantees. ActualModelCohort is a single fixed registered protocol, not an indefinite AutoScalp journal. Its per-seal/slot constraints, other per-dataset caps and hot RAM windows remain. Real on-device recovery requires staging/transactional install/rollback; offline verified reconstruction is not import into live phone. True on-device incremental exports and large history multipart transfer need explicit base tracking. Real ARM profiling, endurance, market qualification and remaining SQLite transaction hold time still open. No automatic trading.
