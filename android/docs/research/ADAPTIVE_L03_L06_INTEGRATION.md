# Adaptive research L03–L06: integration checkpoint

This follows the adaptive audit sequence, not the numbering of the older general Android roadmap. Android remains the only product. No live orders, synthetic prices, model promotion, or signed release is introduced.

| Stage | Implemented and testable | Remaining empirical gate |
| --- | --- | --- |
| L03 Data integrity | Read-only preflight and disposable DuckDB transaction for one bounded M1 recovery window; exact 24-stream key matrix, provenance ordering, conflict detection, inverse comparison, transactional rollback, and idempotence. | No canonical cloud writes. Capture evidence beyond 01:51 UTC has not been validated into this staging window. Full Order Flow and on-device parity still require observed field evidence. |
| L04 Evaluation | Actual Forecast and CScalp compared only at common scheduled origins/horizons, on the same market/build within one immutable seal. Separate marginal results and denominator are preserved. Missing, mismatched and late inputs do not enter paired metrics. | An engineering fixture is not independent market evidence. No external certification or generalisation over all markets. |
| L05 Contradictions | Deterministic versioned evidence view derived from locally verified sealed cohorts; target/receipt, input and output identity, and failure reason. Unknown or pre-seal results stay unknown. | New observed, sealed cohorts per target market are needed; a single selected cohort does not measure overall performance. |
| L06 Learning | Contradictions may request a new research study, never provide training rows. The future 14-day input window is frozen relative to the actual request and evidence timing, not selected later. | An isolated request is not a trained or qualified candidate. Requires newly observed eligible data, validation and later independent prospective testing. Production gate remains closed. |

## L03 reproducibility and boundaries

Observed at the audit: 62,232 canonical rows across 24 streams through 00:21 UTC on 2026-12-19. The evidence preflight identified exactly 2,160 eligible rows from 00:22 to 01:51 UTC, no duplicate, malformed, conflicting or out-of-scope keys. The read-only projection implied 64,392 rows if committed later under the right authorization; no such commit was made. Do not extrapolate to later archive objects.

Run a synthetic local engineering fixture (DuckDB Python module required):

```sh
python3 android/tools/check_l03_m1_recovery.py
```

With two previously authorized and reviewed local Parquet snapshots, an optional dry-run copies them into one disposable, single-owner in-memory database. It cannot attach or promote to MotherDuck. The first synthetic fixture adds 2,160 rows; its rerun adds zero. Rogue keys and conflicting canonical rows fail before commit.

Venue publication, collector receipt, evidence table import, and projection transaction time are different. The current warehouse macros `m1_asof_v1` and `m1_complete24_v1` use collector receipt only: not proof the warehouse or Android model saw a late-imported candle earlier. Never use them alone for prospective scoring or training availability. Any future shared write needs a confirmed single writer and a verified promotion receipt; the physical key includes observed time and cannot by itself enforce logical deduplication.

Eighteen previously observed cloud experimental outcomes matched prices and receipt times, but came from one time block (six assets × three baseline methods), not independent Android forecasts or evidence of predictive skill.
