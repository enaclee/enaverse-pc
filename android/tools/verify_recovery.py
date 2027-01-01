"""Verify a diagnostic ZIP and trial-open SQLite copies. Never import into a live app."""
import argparse
import base64
import gzip
import hashlib
import io
import json
import re
import sqlite3
import tempfile
import zipfile
from pathlib import Path
from evaluate_autoscalp import verify, LIMIT, AUTO_VERSION, POLICY, LABEL_POLICY

DATABASES = {
    "02_market/enacore7.db",
    "02_market/market-observations.db",
    "03_forecasts/model-attempts.db",
    "03_forecasts/scenario-events.db",
    "03_forecasts/prospective-validation.db",
    "03_forecasts/actual-model-cohort.db",
    "04_research/research-evidence.db",
    "04_research/hypothesis-research.db",
    "04_research/holdout-registry.db",
    "04_research/model-lifecycle.db",
    "04_research/background-research.db",
    "04_research/regime-observed.db",
    "12_long_term/long-term-evidence.db",
}
MEMORY = re.compile(r"10_learning/autoscalp-memory(?:-v[45])?/(spot|linear)-([A-Z0-9-]{2,45})[.]json")
COLD = "12_long_term/long-term-evidence.db"
MAX_COLD_ROW = 1024 * 1024

def copy_entry(z, name, target):
    # target is constructed from our fixed allowlist, not an archive-supplied path.
    with z.open(name) as src, target.open("xb") as dst:
        for chunk in iter(lambda: src.read(65536), b""):
            dst.write(chunk)

def check_cold(db):
    n = 0
    for identity, kind, size, digest, payload in db.execute(
        "SELECT id,kind,raw_bytes,sha256,gzip FROM evidence ORDER BY id"
    ):
        if (kind not in ("pressure", "quality", "feature")
            or not isinstance(identity, str)
            or not re.fullmatch(re.escape(kind)+r"/[A-Za-z0-9-]+[.](json|jsonl)", identity)
            or not isinstance(size, int) or not 0 < size <= MAX_COLD_ROW
            or not isinstance(digest, bytes) or len(digest) != 32
            or not isinstance(payload, bytes) or len(payload) > MAX_COLD_ROW+65536):
            raise ValueError("Invalid cold segment metadata")
        with gzip.GzipFile(fileobj=io.BytesIO(payload)) as stream:
            raw = stream.read(size+1)
        if len(raw) != size or hashlib.sha256(raw).digest() != digest:
            raise ValueError("Cold segment checksum: "+identity)
        n += 1
    return n

def check_memory(z, name, match):
    if z.getinfo(name).file_size > 512*1024:
        raise ValueError("Oversized learning checkpoint")
    row = json.loads(z.read(name))
    market = match[1]+":"+match[2]
    if name.startswith(("10_learning/autoscalp-memory-v4/", "10_learning/autoscalp-memory-v5/")) and row.get("label_policy") != LABEL_POLICY:
        raise ValueError("Wrong target policy: "+name)
    if name.startswith("10_learning/autoscalp-memory-v5/") and (
            row.get("model") != AUTO_VERSION or row.get("policy") != POLICY):
        raise ValueError("Wrong learning policy: "+name)
    raw = base64.b64decode(row["payload"], validate=True)
    if (row["schema"] != 1 or row["market"] != market
        or not isinstance(row["through"], int) or row["through"] <= 0
        or not raw or len(raw)>512*1024
        or hashlib.sha256(raw).hexdigest() != row["sha256"]):
        raise ValueError("Learning checkpoint identity/checksum: "+name)
    return {"market":market, "through":row["through"], "payload_bytes":len(raw)}

def trial(z, max_bytes=LIMIT, full=False):
    manifest = verify(z, max_bytes)
    names = set(z.namelist())
    for name in names:
        if name.endswith((".db", ".db-wal")):
            parent = name[:-4] if name.endswith("-wal") else name
            if parent not in DATABASES or parent not in names:
                raise ValueError("Unknown database or orphan WAL: "+name)
    checked = []
    memories = []
    for name in sorted(names):
        if name.startswith("10_learning/autoscalp-memory"):
            match = MEMORY.fullmatch(name)
            if not match:
                raise ValueError("Unknown learning checkpoint name: "+name)
            memories.append(check_memory(z, name, match))
    # Work with one database and its WAL at a time: disk bounded by largest pair.
    for name in sorted(DATABASES & names):
        with tempfile.TemporaryDirectory(prefix="ena-recovery-") as directory:
            target = Path(directory)/"trial.db"
            copy_entry(z, name, target)
            if name+"-wal" in names:
                copy_entry(z, name+"-wal", target.with_name("trial.db-wal"))
            # SQLite may construct SHM in this scratch directory; originals never opened.
            with sqlite3.connect(target.as_uri()+"?mode=ro", uri=True) as db:
                db.execute("PRAGMA trusted_schema=OFF")
                db.execute("PRAGMA query_only=ON")
                pragma = "integrity_check" if full else "quick_check"
                result = [r[0] for r in db.execute("PRAGMA "+pragma)]
                if result != ["ok"]:
                    raise ValueError("SQLite integrity failure: "+name)
                version = db.execute("PRAGMA user_version").fetchone()[0]
                tables = [r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name")]
                item = {"path":name,"wal_present":name+"-wal" in names,"user_version":version,"tables":tables,"integrity":"ok"}
                if name == COLD:
                    item["cold_segments_verified"] = check_cold(db)
                checked.append(item)
    return {"source_sha":manifest.get("source_sha"),"manifest_entries_verified":len(manifest["entries"]),
            "databases":checked,"missing_database_paths":sorted(DATABASES-names),"learning_checkpoints":memories,
            "missing_or_excluded":manifest.get("missing_or_excluded",[]),
            "status":"ISOLATED_COPY_CHECKED",
            "limits":"Not app import/restore, schema migration certification or predictive qualification. Missing sources remain missing. Learning binary payload is checksum-checked, not interpreted."}

def self_test():
    with tempfile.TemporaryDirectory() as directory:
        p = Path(directory)/"fixture.db"
        db=sqlite3.connect(p)
        try:
            db.execute("PRAGMA journal_mode=WAL")
            db.execute("PRAGMA wal_autocheckpoint=0")
            db.execute("CREATE TABLE sample(id INTEGER PRIMARY KEY)")
            db.execute("INSERT INTO sample VALUES(42)")
            db.commit()
            name="02_market/enacore7.db"
            raw=b"checkpoint fixture"
            memory="10_learning/autoscalp-memory/linear-BTCUSDT.json"
            files={name:p.read_bytes(), name+"-wal":p.with_name("fixture.db-wal").read_bytes(),
                   memory:json.dumps({"schema":1,"market":"linear:BTCUSDT","through":1,"payload":base64.b64encode(raw).decode(),"sha256":hashlib.sha256(raw).hexdigest()}).encode()}
            def bundle(items):
                buf=io.BytesIO()
                with zipfile.ZipFile(buf,"w") as z:
                    for key,data in items.items():
                        z.writestr(key,data)
                    z.writestr("manifest.json",json.dumps({"entries":[{"path":key,"bytes":len(data),"sha256":hashlib.sha256(data).hexdigest()} for key,data in items.items()]}))
                return buf
            with zipfile.ZipFile(bundle(files)) as z:
                r=trial(z)
                assert r["databases"][0]["tables"]==["sample"]
                assert r["databases"][0]["wal_present"] and len(r["learning_checkpoints"])==1
            current=memory.replace("autoscalp-memory/","autoscalp-memory-v4/")
            control="04_research/background-research.db"
            dual=dict(files)
            dual[control]=files[name]
            dual[control+"-wal"]=files[name+"-wal"]
            dual[current]=json.dumps({**json.loads(files[memory]),"label_policy":"first-eligible-quote-v1"}).encode()
            with zipfile.ZipFile(bundle(dual)) as z:
                r=trial(z)
                assert len(r["learning_checkpoints"])==2 and len(r["databases"])==2
            live=current.replace("-v4/", "-v5/")
            dual[live]=json.dumps({**json.loads(dual[current]), "model":AUTO_VERSION, "policy":POLICY}).encode()
            with zipfile.ZipFile(bundle(dual)) as z:
                assert len(trial(z)["learning_checkpoints"])==3
            dual[live]=dual[current]
            with zipfile.ZipFile(bundle(dual)) as z:
                try:
                    trial(z)
                except ValueError as exc:
                    assert "learning policy" in str(exc)
                else:
                    raise AssertionError("Previous model accepted as live")
            del dual[live]
            dual[current]=files[memory]
            with zipfile.ZipFile(bundle(dual)) as z:
                try:
                    trial(z)
                except ValueError as exc:
                    assert "target policy" in str(exc)
                else:
                    raise AssertionError("Mislabeled legacy memory accepted")
            invalid={name+"-wal":files[name+"-wal"]}
            with zipfile.ZipFile(bundle(invalid)) as z:
                try:
                    trial(z)
                except ValueError:
                    pass
                else:
                    raise AssertionError("Orphan WAL accepted")
            damaged=dict(files)
            damaged[memory]=files[memory].replace(b"linear:BTCUSDT",b"linear:ETHUSDT")
            with zipfile.ZipFile(bundle(damaged)) as z:
                try:
                    trial(z)
                except ValueError:
                    pass
                else:
                    raise AssertionError("Wrong checkpoint identity accepted")
        finally:
            db.close()
    print("Isolated recovery trial fixture passed")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("zip",nargs="?")
    p.add_argument("--max-gib",type=float,default=.5)
    p.add_argument("--full",action="store_true",help="Use SQLite integrity_check instead of quick_check")
    p.add_argument("--self-test",action="store_true")
    args=p.parse_args()
    if args.self_test:
        self_test()
    elif args.zip and args.max_gib>0:
        with zipfile.ZipFile(args.zip) as z:
            print(json.dumps(trial(z,int(args.max_gib*1024**3),args.full),ensure_ascii=False,indent=2))
    else:
        p.error("Supply ZIP and a positive size budget, or --self-test")
