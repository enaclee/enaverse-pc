"""Offline L03 M1 dry-run and disposable transaction; never a runtime importer."""
import argparse
import json
from pathlib import Path

PLAN = Path(__file__).resolve().parents[1] / "docs/research/l03_m1_recovery_plan.sql"
COLS = "source,market_type,symbol,interval_seconds,open_time,observed_at,open,high,low,close,volume,is_closed"
KEY = "source,market_type,symbol,interval_seconds,open_time"
CANONICAL = "enacore_research.market_candles"
EVIDENCE = "enacore_research.m1_capture_v1"
STAGED = "_l03_m1_plan"
RECEIPT = "_l03_m1_receipt"
EXPECTED = 2160


def promote_local(db):
    if db.execute("SELECT current_database()").fetchone()[0] != "memory":
        raise ValueError("only the disposable in-memory database is supported")
    plan = PLAN.read_text(encoding="utf-8").strip().rstrip(";")
    db.execute("BEGIN TRANSACTION")
    try:
        db.execute(f"CREATE OR REPLACE TEMP TABLE {STAGED} AS {plan}")
        totals = dict(db.execute(f"SELECT status,count(*) FROM {STAGED} GROUP BY status").fetchall())
        unexpected = db.execute(f"SELECT max(unexpected_evidence_rows) FROM {STAGED}").fetchone()[0]
        if sum(totals.values()) != EXPECTED or unexpected != 0 or set(totals) - {"READY", "ALREADY_IDENTICAL"}:
            raise ValueError(f"not eligible: {totals}, unexpected={unexpected}")
        before = db.execute(f"SELECT count(*) FROM {CANONICAL}").fetchone()[0]
        ready = totals.get("READY", 0)
        db.execute(f"INSERT INTO {CANONICAL} ({COLS}) SELECT {COLS} FROM {STAGED} WHERE status='READY'")
        if db.execute(f"SELECT count(*) FROM {CANONICAL}").fetchone()[0] != before + ready:
            raise RuntimeError("canonical delta mismatch")
        expected = f"SELECT {COLS} FROM {STAGED}"
        actual = f"SELECT {COLS} FROM {CANONICAL} SEMI JOIN {STAGED} USING ({KEY})"
        for left, right in ((actual, expected), (expected, actual)):
            if db.execute(f"SELECT count(*) FROM ({left} EXCEPT ALL {right})").fetchone()[0]:
                raise RuntimeError("projection differs from evidence")
        db.execute(f"""CREATE TEMP TABLE IF NOT EXISTS {RECEIPT} (
            source VARCHAR,market_type VARCHAR,symbol VARCHAR,open_time TIMESTAMPTZ,
            observed_at TIMESTAMPTZ,published_at TIMESTAMPTZ,imported_at TIMESTAMPTZ,
            protocol VARCHAR,object_key VARCHAR,projection_tx_at TIMESTAMPTZ,
            PRIMARY KEY(source,market_type,symbol,open_time))""")
        # A transaction clock sample, not the commit or historical availability timestamp.
        db.execute(f"""INSERT INTO {RECEIPT}
            SELECT source,market_type,symbol,open_time,observed_at,published_at,imported_at,protocol,object_key,now()
            FROM {STAGED} WHERE status='READY'""")
        db.execute("COMMIT")
        return {"inserted": ready, "canonical": before + ready}
    except BaseException:
        db.execute("ROLLBACK")
        raise


def fixture(db):
    db.execute(f"""CREATE TABLE {EVIDENCE} AS
        SELECT source,market_type,symbol,t AS open_time,t+INTERVAL '61 seconds' AS observed_at,
               t+INTERVAL '60500 milliseconds' AS published_at,TIMESTAMPTZ '2026-12-19 14:18:17+00' AS imported_at,
               'enaverse-ws-m1-v2' AS protocol, 'm1/2026-12-19/'||epoch_ms(t)::VARCHAR||'-fixture.json' AS object_key,
               '[100,102,99,101,12]' AS ohlcv
        FROM (VALUES ('binance'),('bybit')) s(source) CROSS JOIN (VALUES ('spot'),('linear')) m(market_type)
        CROSS JOIN (VALUES ('BTCUSDT'),('ETHUSDT'),('SOLUSDT'),('XRPUSDT'),('DOGEUSDT'),('HYPEUSDT')) p(symbol)
        CROSS JOIN generate_series(TIMESTAMPTZ '2026-12-19 00:22+00',TIMESTAMPTZ '2026-12-19 01:51+00',INTERVAL '1 minute') g(t)""")
    db.execute(f"""CREATE TABLE {CANONICAL} AS SELECT DISTINCT source,market_type,symbol,60 AS interval_seconds,
        TIMESTAMPTZ '2026-12-19 00:21+00' AS open_time,TIMESTAMPTZ '2026-12-19 00:22:01+00' AS observed_at,
        100.0::DOUBLE AS open,102.0::DOUBLE AS high,99.0::DOUBLE AS low,101.0::DOUBLE AS close,
        12.0::DOUBLE AS volume,true AS is_closed FROM {EVIDENCE}""")


def must_reject(db, message, expected_count):
    try:
        promote_local(db)
    except ValueError as exc:
        if message not in str(exc):
            raise
    else:
        raise AssertionError(f"guard did not reject {message}")
    if db.execute(f"SELECT count(*) FROM {CANONICAL}").fetchone()[0] != expected_count:
        raise AssertionError("failed guard unexpectedly altered the canonical count")


def main():
    import duckdb

    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("--evidence", type=Path)
    args.add_argument("--canonical", type=Path)
    opt = args.parse_args()
    if bool(opt.evidence) != bool(opt.canonical):
        args.error("provide both local Parquet snapshots or neither")
    with duckdb.connect(":memory:") as db:
        db.execute("CREATE SCHEMA enacore_research")
        if opt.evidence is None:
            fixture(db)
            db.execute(f"INSERT INTO {EVIDENCE} SELECT * REPLACE ('OTHERUSDT' AS symbol) FROM {EVIDENCE} LIMIT 1")
            must_reject(db, "unexpected=1", 24)
            db.execute(f"DELETE FROM {EVIDENCE} WHERE symbol='OTHERUSDT'")
        else:
            for table, source in ((EVIDENCE,opt.evidence),(CANONICAL,opt.canonical)):
                source = source.resolve(strict=True)
                if source.suffix.lower() != ".parquet" or not source.is_file():
                    args.error("inputs must be existing local .parquet files")
                db.execute(f"CREATE TABLE {table} AS SELECT * FROM read_parquet(?)", [str(source)])
        first = promote_local(db)
        again = promote_local(db)
        if again != {"inserted": 0, "canonical": first["canonical"]}:
            raise AssertionError(f"non-idempotent: {first} / {again}")
        if opt.evidence is None:
            if first != {"inserted": EXPECTED, "canonical": EXPECTED+24}:
                raise AssertionError(f"unexpected synthetic delta: {first}")
            db.execute(f"""UPDATE {CANONICAL} SET volume=volume+1
                WHERE source='binance' AND market_type='spot' AND symbol='BTCUSDT'
                AND open_time=TIMESTAMPTZ '2026-12-19 00:22+00'""")
            must_reject(db, "CANONICAL_CONFLICT", EXPECTED+24)
            if db.execute(f"SELECT count(*) FROM {RECEIPT}").fetchone()[0] != EXPECTED:
                raise AssertionError("rerun or failure corrupted the projection receipt")
        print(json.dumps({"mode": "synthetic fixture" if opt.evidence is None else "disposable local snapshot",
                          "first": first, "rerun": again, "remote_writes": 0}))


if __name__ == "__main__":
    main()
