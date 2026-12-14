"""Read-only audit of a user-exported ZIP. No network, no extraction, no model promotion."""
import argparse
import collections
import hashlib
import gzip
import sqlite3
import tempfile
import io
import json
import math
import re
import zipfile

LIMIT = 512 * 1024 * 1024
TRACKS = {"NONOVERLAP_TRAIN", "ROLLING_DISPLAY"}

def finite(v):
    return isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v)

# Shared with incremental_backup: payload budget is separate from metadata.
MAX_ENTRIES = 4096
MANIFEST_LIMIT = 4 * 1024 * 1024
PATH = re.compile(r"[A-Za-z0-9_./-]{1,240}")
HASH = re.compile(r"[0-9a-f]{64}")

def verify(z, max_bytes=LIMIT):
    infos = z.infolist()
    names = [x.filename for x in infos]
    if len(names) != len(set(names)) or len(names) > MAX_ENTRIES + 1 or "manifest.json" not in names:
        raise ValueError("Duplicate, missing manifest or too many ZIP entries")
    if z.getinfo("manifest.json").file_size > MANIFEST_LIMIT:
        raise ValueError("Manifest exceeds bounded metadata size")
    if sum(x.file_size for x in infos if x.filename != "manifest.json") > max_bytes:
        raise ValueError("Archive exceeds bounded payload size")
    manifest = json.loads(z.read("manifest.json"))
    entries = manifest.get("entries") if isinstance(manifest, dict) else None
    if not isinstance(entries, list) or len(entries) != len(names)-1:
        raise ValueError("Manifest inventory mismatch")
    seen = set()
    name_set = set(names)
    for e in entries:
        if not isinstance(e, dict):
            raise ValueError("Invalid manifest entry")
        name, size, sha = e.get("path"), e.get("bytes"), e.get("sha256")
        if (not isinstance(name, str) or not PATH.fullmatch(name)
            or name == "manifest.json" or any(p in ("", ".", "..") for p in name.split("/"))
            or name in seen or name not in name_set or not isinstance(size, int)
            or isinstance(size, bool) or size < 0 or not isinstance(sha, str)
            or not HASH.fullmatch(sha) or z.getinfo(name).file_size != size):
            raise ValueError("Invalid manifest entry")
        seen.add(name)
    if name_set != {"manifest.json"} | seen:
        raise ValueError("Manifest inventory mismatch")
    for e in entries:
        h = hashlib.sha256()
        n = 0
        with z.open(e["path"]) as stream:
            for chunk in iter(lambda: stream.read(65536), b""):
                n += len(chunk)
                if n > e["bytes"]:
                    raise ValueError("Entry exceeds declared size")
                h.update(chunk)
        if n != e["bytes"] or h.hexdigest() != e["sha256"]:
            raise ValueError("Checksum or size mismatch: "+e["path"])
    return manifest

def key(row, f):
    h = f["horizon_s"]
    at = f["at"]
    track = f.get("track", "NONOVERLAP_TRAIN")
    if (type(h) is not int or h not in (15,30,60) or type(at) is not int or at <= 0
            or f["target"] != at+h*1000 or track not in TRACKS
            or not isinstance(row["market"],str) or not row["market"]):
        raise ValueError("Invalid forecast identity")
    return (row["session"], row["market"], h, at, track)

def pressure_lines(z):
    # Read hot JSONL and verified compressed segments. Never use user filenames for extraction.
    for path in z.namelist():
        if path.startswith("09_live_pressure/") and path.endswith(".jsonl"):
            with z.open(path) as stream:
                yield from stream
    path = "12_long_term/long-term-evidence.db"
    if path not in z.namelist():
        return
    if path+"-wal" in z.namelist():
        raise ValueError("Cold store contains WAL; offline recovery required")
    with tempfile.TemporaryDirectory(prefix="ena-cold-") as directory:
        from pathlib import Path
        db = Path(directory)/"cold.db"
        with z.open(path) as source, db.open("wb") as target:
            for chunk in iter(lambda:source.read(65536),b""):
                target.write(chunk)
        with sqlite3.connect(db.as_uri()+"?mode=ro",uri=True) as conn:
            conn.execute("PRAGMA query_only=ON")
            for identity,size,digest,payload in conn.execute("SELECT id,raw_bytes,sha256,gzip FROM evidence WHERE kind='pressure' ORDER BY id"):
                if not identity.startswith("pressure/") or not 0<size<=1024*1024 or len(payload)>1088*1024:
                    raise ValueError("Cold segment bounds")
                with gzip.GzipFile(fileobj=io.BytesIO(payload)) as stream:
                    raw=stream.read(size+1)
                if len(raw)!=size or hashlib.sha256(raw).digest()!=digest:
                    raise ValueError("Cold segment checksum: "+identity)
                yield from io.BytesIO(raw)

def drawn_snapshot(z, manifest):
    """Only join CPU draw origins from the same stopped session and build."""
    path = "01_snapshot/session-review.json"
    if path not in z.namelist():
        return {"status":"NO_REVIEW"}, {}
    if z.getinfo(path).file_size > MANIFEST_LIMIT:
        return {"status":"REVIEW_TOO_LARGE"}, {}
    try:
        review = json.loads(z.read(path))
        if (review.get("schema") != "session-review-v1" or review.get("scope") != "CURRENT_STOPPED"
                or review.get("verified_stop") is not True or manifest.get("session_scope") != "CURRENT_STOPPED"
                or review.get("source_sha") != manifest.get("source_sha")
                or not all(isinstance(review.get(k),str) and review[k] for k in ("session","source_sha","policy"))):
            return {"status":"UNVERIFIED_SESSION"}, {}
        meta = {k:review[k] for k in ("session","source_sha","policy")}
        markets = {}
        for item in review["markets"]:
            learning = item.get("learning") or {}
            row = learning.get("drawn_60s") or {}
            if "recent_origins_ms" not in row:
                continue  # Older exports have aggregate counts only.
            market = item["market"]
            times, truncated = row["recent_origins_ms"], row["truncated_origins"]
            if (not isinstance(market,str) or not market or market in markets or learning["market"] != market
                    or not isinstance(times,list) or len(times)>512 or any(type(t) is not int or t<=0 for t in times)
                    or len(set(times))!=len(times) or type(truncated) is not int or truncated<0
                    or type(row["unique_draws"]) is not int or len(times)+truncated != row["unique_draws"]):
                raise ValueError("Invalid visible origins")
            markets[market] = row
        meta["status"] = "ORIGINS_RECORDED" if markets else "NO_ORIGINS_RECORDED"
        return meta, markets
    except (ValueError,TypeError,KeyError,AttributeError,RecursionError):
        return {"status":"INVALID_REVIEW"}, {}

def drawn_scores(snapshot, records):
    """Recompute over validated eligible outcomes. Never compare a tail to full-session means."""
    result = []
    for market,row in sorted(snapshot.items()):
        values = [records.get((market,t)) for t in row["recent_origins_ms"]]
        pairs = [v for v in values if isinstance(v,tuple)]
        n = len(pairs)
        out = {"market":market, "retained_origins":len(values), "truncated_origins":row["truncated_origins"],
               "unmatched":values.count(None), "pending":values.count("pending"), "missing":values.count("missing"),
               "eligible":n, "mae_bps":sum(p[0] for p in pairs)/n if n else None,
               "flat_mae_bps":sum(p[1] for p in pairs)/n if n else None}
        if out["unmatched"]:
            out["status"] = "INCOMPLETE_EVIDENCE"
        elif out["truncated_origins"]:
            out["status"] = "RETAINED_TAIL_ONLY"
        else:
            same = all(row.get(k)==out[k] for k in ("eligible","pending","missing"))
            for k in ("mae_bps","flat_mae_bps"):
                same &= (finite(row.get(k)) and math.isclose(row[k],out[k],abs_tol=1e-8)) if n else row.get(k) is None
            out["status"] = "MATCH" if same else "SUMMARY_MISMATCH"
        result.append(out)
    return result

def score_outlook(stats, forecast, actual, error):
    """Keep the original estimate-sign statistic separate from confirmed directions."""
    outlook = forecast.get("flow_outlook")
    if not isinstance(outlook,dict) or outlook.get("version")!="flow-mirror-v1":
        return
    spread = outlook.get("spread_bps")
    if not finite(spread) or spread<0:
        stats["invalid_outlook"] += 1
        return
    def side(value):
        return 1 if value>spread else -1 if value < -spread else 0
    direction = side(forecast["estimate_bps"]) if forecast.get("prior_supported") is True else 0
    if type(forecast.get("direction")) is not int or forecast["direction"]!=direction:
        stats["direction_mismatch"] += 1
    stats[{1:"direction_up", -1:"direction_down", 0:"no_direction"}[direction]] += 1
    stats["direction_correct_beyond_origin_spread"] += int(direction!=0 and side(actual)==direction)
    median = outlook.get("shadow_median_bps")
    if finite(median):
        stats["median_shadow_n"] += 1
        stats["median_shadow_sum"] += abs(median-actual)
        stats["median_matched_current_sum"] += error
        stats["median_matched_flat_sum"] += abs(actual)

def evaluate(z, max_bytes=LIMIT):
    manifest = verify(z, max_bytes)
    drawn, snapshot = drawn_snapshot(z, manifest)
    origins = {(market,t) for market,row in snapshot.items() for t in row["recent_origins_ms"]}
    exposed = {}
    session_rows = collections.Counter()
    decisions, outcomes = {}, {}
    duplicates = conflicts = malformed = raw_rows = 0
    bad_keys = set()
    for line in pressure_lines(z):
        raw_rows += 1
        try:
            row = json.loads(line)
            if not isinstance(row["session"],str) or not row["session"] or type(row["at"]) is not int:
                raise ValueError("Invalid pressure row")
            session_rows[row["session"]] += 1
            auto = row.get("auto_scalp")
            if not auto:
                continue
            context = (str(auto["version"]),str(auto.get("policy","legacy")),str(row.get("build","unknown")))
            for f in auto["decisions"]:
                k = key(row,f)
                if f["at"] != row["at"] or not finite(f["anchor"]) or f["anchor"] <= 0 or not finite(f["estimate_bps"]):
                    raise ValueError("Decision invalid")
                value = (f,*context)
                if k in decisions:
                    duplicates += 1
                    if decisions[k] != value:
                        conflicts += 1
                        bad_keys.add(k)
                else:
                    decisions[k] = value
            for o in auto["outcomes"]:
                k = key(row,o["forecast"])
                value = (o,row.get("label_mid"),row["at"],row.get("generation"),context)
                if k in outcomes:
                    duplicates += 1
                    if outcomes[k] != value:
                        conflicts += 1
                        bad_keys.add(k)
                else:
                    outcomes[k] = value
        except (ValueError,TypeError,KeyError,AttributeError,OverflowError):
            malformed += 1
    stats = collections.defaultdict(collections.Counter)
    previous = {}
    overlaps = 0
    for k,(f,version,policy,build) in sorted(decisions.items()):
        session,market,h,at,track = k
        # A ZIP may retain several runs of exactly the same APK, including cold segments.
        group = (market, h, track, version, policy, build, session)
        s = stats[group]
        s["decisions"] += 1
        if k in outcomes and outcomes[k][-1]!=(version,policy,build):
            bad_keys.add(k)
            conflicts += 1
        if k in bad_keys:
            s["identity_conflict"] += 1
            continue
        visible = (h==60 and track=="ROLLING_DISPLAY" and f.get("ready") is True
                   and (market,at) in origins and session==drawn["session"]
                   and build==drawn["source_sha"] and policy==drawn["policy"])
        if track == "NONOVERLAP_TRAIN":
            lane = session,market,h
            if at < previous.get(lane,0):
                overlaps += 1
                s["overlap_excluded"] += 1
                continue
            # A missing label ends its lane immediately. The learner can start a
            # new prediction after a gap, before the abandoned target time.
            # Only a matching, timestamped cancellation can shorten this window.
            end_at = f["target"]
            if k in outcomes:
                event, _, observed_at, _, _ = outcomes[k]
                if (event.get("status") == "GAP_OR_INVALID" and event.get("forecast") == f
                        and event.get("observed_at") == observed_at and type(observed_at) is int
                        and at < observed_at < end_at and event.get("actual_bps") is None):
                    end_at = observed_at
            previous[lane] = end_at
        if k not in outcomes:
            s["unresolved"] += 1
            if visible:
                exposed[market,at] = "pending"
            continue
        o,label_mid,observed_at,generation,_ = outcomes[k]
        if o["forecast"] != f or o["observed_at"] != observed_at:
            s["identity_conflict"] += 1
            continue
        if o["status"] != "MATURED":
            s["missing"] += 1
            if visible:
                exposed[market,at] = "missing"
            continue
        y = o.get("actual_bps")
        if not finite(y) or observed_at < f["target"] or observed_at-f["target"]>6500:
            s["invalid_outcome"] += 1
            continue
        if finite(label_mid) and label_mid > 0:
            if abs(math.log(label_mid/f["anchor"])*10000-y)>1e-6:
                s["invalid_outcome"] += 1
                continue
        else:
            s["legacy_unverified_label"] += 1
        err = abs(y-f["estimate_bps"])
        s["matured"] += 1
        s["mae_sum"] += err
        s["zero_sum"] += abs(y)
        s["direction_matches"] += int((y>0 and f["estimate_bps"]>0) or (y<0 and f["estimate_bps"]<0))
        if finite(f.get("radius_bps")) and f["radius_bps"]>=0 and f.get("quality_state")!="DEGRADED_PAUSE":
            if f.get("ready") is True and finite(label_mid) and label_mid > 0:
                if visible:
                    exposed[market,at] = (err,abs(y))
                score_outlook(s,f,y,err)
                s["eligible"] += 1
                s["eligible_error_sum"] += err
                s["eligible_zero_sum"] += abs(y)
                s["eligible_bias_sum"] += f["estimate_bps"]-y
                if finite(f.get("raw_estimate_bps")) and finite(f.get("weight")):
                    s["guard_n"] += 1
                    s["guard_raw_sum"] += abs(y-f["raw_estimate_bps"])
                    s["guard_reduced"] += int(f["weight"] < 1)
                    s["guard_mismatch"] += int(abs(f["weight"]*f["raw_estimate_bps"]-f["estimate_bps"]) > 1e-6)
            s["interval_n"] += 1
            s["interval_hits"] += int(err <= f["radius_bps"])
        if finite(f.get("ridge_bps")) and finite(f.get("category_bps")):
            s["matched_n"] += 1
            s["ridge_sum"] += abs(y-f["ridge_bps"])
            s["category_sum"] += abs(y-f["category_bps"])
            s["matched_zero_sum"] += abs(y)
    result=[]
    for group,s in sorted(stats.items()):
        n=s["matured"]; m=s["matched_n"]
        result.append(dict(zip(("market","horizon_s","track","version","policy","build","session"),group)) | {
            "counts": {k:v for k,v in s.items() if not k.endswith("_sum")},
            "eligible_raw_mae_bps": s["guard_raw_sum"]/s["guard_n"] if s["guard_n"] else None,
            "eligible_mae_bps": s["eligible_error_sum"]/s["eligible"] if s["eligible"] else None,
            "eligible_flat_mae_bps": s["eligible_zero_sum"]/s["eligible"] if s["eligible"] else None,
            "eligible_bias_bps": s["eligible_bias_sum"]/s["eligible"] if s["eligible"] else None,
            "mae_bps": s["mae_sum"]/n if n else None,
            "zero_mae_bps": s["zero_sum"]/n if n else None,
            "interval_coverage": s["interval_hits"]/s["interval_n"] if s["interval_n"] else None,
            "matched_ridge_mae": s["ridge_sum"]/m if m else None,
            "matched_category_mae": s["category_sum"]/m if m else None,
            "matched_zero_mae": s["matched_zero_sum"]/m if m else None,
        })
        if s["median_shadow_n"]:
            for name in ("median_shadow","median_matched_current","median_matched_flat"):
                result[-1][name+"_mae_bps"] = s[name+"_sum"]/s["median_shadow_n"]
    drawn["markets"] = drawn_scores(snapshot,exposed)
    return {"source_sha":manifest.get("source_sha"),"verified_entries":len(manifest["entries"]),
            "session_rows":dict(sorted(session_rows.items())), "drawn_60s":drawn,
            "raw_rows":raw_rows,"malformed_rows":malformed,"duplicate_records":duplicates,
            "identity_conflicts":conflicts,"nonoverlap_conflicts":overlaps,
            "orphan_outcomes":len(set(outcomes)-set(decisions)),"groups":result,
            "missing_or_excluded":manifest.get("missing_or_excluded",[]),
            "qualification":"UNVALIDATED_RETAINED_SAMPLE_ONLY",
            "limits":"Rolling forecasts overlap; archive retention, missing inputs and unresolved decisions affect denominators. No trading cost or skill certification."}

def self_test():
    f={"ready":True,"weight":0.25,"raw_estimate_bps":4,"horizon_s":60,"at":100000,"target":160000,"track":"NONOVERLAP_TRAIN","anchor":100,"estimate_bps":1,"ridge_bps":1,"category_bps":2,"radius_bps":3}
    row={"session":"fixture","market":"linear:BTCUSDT","at":100000,"auto_scalp":{"version":"fixture","decisions":[f],"outcomes":[]}}
    end={"session":"fixture","market":"linear:BTCUSDT","at":160000,"label_mid":100,"auto_scalp":{"version":"fixture","decisions":[],"outcomes":[{"forecast":f,"observed_at":160000,"status":"MATURED","actual_bps":0}]}}
    raw=("\n".join(map(json.dumps,(row,end)))+"\n").encode()
    path="09_live_pressure/live-pressure/fixture.jsonl"
    buf=io.BytesIO()
    with zipfile.ZipFile(buf,"w") as z:
        z.writestr(path,raw)
        z.writestr("manifest.json",json.dumps({"entries":[{"path":path,"bytes":len(raw),"sha256":hashlib.sha256(raw).hexdigest()}]}))
    with zipfile.ZipFile(buf) as z:
        r=evaluate(z)
        assert r["groups"][0]["eligible_raw_mae_bps"]==4 and not r["groups"][0]["counts"]["guard_mismatch"]
        assert r["groups"][0]["eligible_mae_bps"]==1 and r["groups"][0]["eligible_bias_bps"]==1
        assert r["groups"][0]["mae_bps"]==1 and r["groups"][0]["zero_mae_bps"]==0 and r["groups"][0]["counts"]["matured"]==1
        assert r["drawn_60s"]["status"]=="NO_REVIEW"
    # One APK, two sessions, identical market and origin. Only the second was on screen.
    def session_fixture(draws, *, verified=True, end_build="build"):
        rows = []
        for session, estimate in (("older",2),("newer",1)):
            forecast = dict(f, track="ROLLING_DISPLAY", estimate_bps=estimate, raw_estimate_bps=4*estimate,
                            direction=0, prior_supported=False, flow_outlook=dict(
                                version="flow-mirror-v1",spread_bps=.2,shadow_median_bps=-.3))
            auto = dict(version="fixture", policy="matched-live-v4")
            rows.append(dict(row, session=session, build="build", auto_scalp=dict(auto, decisions=[forecast], outcomes=[])))
            label = dict(end["auto_scalp"]["outcomes"][0], forecast=forecast)
            rows.append(dict(end, session=session, build=end_build, auto_scalp=dict(auto, decisions=[], outcomes=[label])))
        review = dict(schema="session-review-v1", scope="CURRENT_STOPPED", verified_stop=verified,
                      source_sha="build", session="newer", policy="matched-live-v4",
                      markets=[dict(market=row["market"], learning=dict(market=row["market"],drawn_60s=draws))])
        files = {path:("\n".join(map(json.dumps,rows))+"\n").encode(),
                 "01_snapshot/session-review.json":json.dumps(review).encode()}
        buf = io.BytesIO()
        with zipfile.ZipFile(buf,"w") as archive:
            for name,data in files.items():
                archive.writestr(name,data)
            entries = [dict(path=n,bytes=len(b),sha256=hashlib.sha256(b).hexdigest()) for n,b in files.items()]
            archive.writestr("manifest.json",json.dumps(dict(entries=entries,source_sha="build",session_scope="CURRENT_STOPPED")))
        with zipfile.ZipFile(buf) as archive:
            return evaluate(archive)
    draws = dict(eligible=1, unique_draws=1, pending=0, missing=0, mae_bps=1, flat_mae_bps=0,
                 recent_origins_ms=[100000], truncated_origins=0)
    check = session_fixture(draws)
    assert check["session_rows"]=={"older":2,"newer":2}
    assert {g["session"]:g["eligible_mae_bps"] for g in check["groups"]}=={"older":2,"newer":1}
    for g in check["groups"]:
        assert g["counts"]["no_direction"]==1 and g["counts"]["direction_correct_beyond_origin_spread"]==0
        assert g["median_shadow_mae_bps"]==.3 and g["median_matched_current_mae_bps"]==g["eligible_mae_bps"]
        assert g["median_matched_flat_mae_bps"]==0
    matched = check["drawn_60s"]["markets"][0]
    assert matched["status"]=="MATCH" and matched["mae_bps"]==1
    assert session_fixture({})["drawn_60s"]["status"]=="NO_ORIGINS_RECORDED"
    assert session_fixture(draws,verified=False)["drawn_60s"]["status"]=="UNVERIFIED_SESSION"
    assert session_fixture(draws,end_build="other")["drawn_60s"]["markets"][0]["status"]=="INCOMPLETE_EVIDENCE"
    assert session_fixture(dict(draws,mae_bps=2))["drawn_60s"]["markets"][0]["status"]=="SUMMARY_MISMATCH"
    tail = dict(draws,unique_draws=2,truncated_origins=1,mae_bps=2)
    assert session_fixture(tail)["drawn_60s"]["markets"][0]["status"]=="RETAINED_TAIL_ONLY"
    dup = dict(draws,unique_draws=2,recent_origins_ms=[100000,100000])
    assert session_fixture(dup)["drawn_60s"]["status"]=="INVALID_REVIEW"
    # Early abandonment releases its lane, an unconfirmed overlap does not.
    next_f = dict(f, at=120000, target=180000)
    for abandoned in (True, False):
        middle = dict(row, at=120000, auto_scalp=dict(row["auto_scalp"],decisions=[next_f],outcomes=[
            {"forecast":f,"observed_at":120000,"status":"GAP_OR_INVALID","actual_bps":None}
        ] if abandoned else []))
        last = dict(end, at=180000, auto_scalp=dict(end["auto_scalp"],outcomes=[
            {"forecast":next_f,"observed_at":180000,"status":"MATURED","actual_bps":0}
        ]))
        payload=("\n".join(map(json.dumps,(row,middle,last)))+"\n").encode()
        buffer=io.BytesIO()
        with zipfile.ZipFile(buffer,"w") as z:
            z.writestr(path,payload)
            z.writestr("manifest.json",json.dumps({"entries":[{"path":path,"bytes":len(payload),"sha256":hashlib.sha256(payload).hexdigest()}]}))
        with zipfile.ZipFile(buffer) as z:
            check=evaluate(z)
            assert check["nonoverlap_conflicts"] == int(not abandoned)
            assert check["groups"][0]["counts"].get("matured",0) == int(abandoned)
    # Same frozen decision in hot tier and outcome in cold tier.
    with tempfile.TemporaryDirectory() as d:
        from pathlib import Path
        db=Path(d)/"fixture.db"
        outcome=(json.dumps(end)+"\n").encode()
        with sqlite3.connect(db) as conn:
            conn.execute("CREATE TABLE evidence(id TEXT,kind TEXT,raw_bytes INTEGER,sha256 BLOB,gzip BLOB)")
            conn.execute("INSERT INTO evidence VALUES(?,?,?,?,?)",("pressure/fixture.jsonl","pressure",len(outcome),hashlib.sha256(outcome).digest(),gzip.compress(outcome)))
        hot=(json.dumps(row)+"\n").encode()
        cold=db.read_bytes()
        files={path:hot,"12_long_term/long-term-evidence.db":cold}
        buf=io.BytesIO()
        with zipfile.ZipFile(buf,"w") as z:
            for name,data in files.items():
                z.writestr(name,data)
            z.writestr("manifest.json",json.dumps({"entries":[{"path":name,"bytes":len(data),"sha256":hashlib.sha256(data).hexdigest()} for name,data in files.items()]}))
        with zipfile.ZipFile(buf) as z:
            result=evaluate(z)
            assert result["groups"][0]["counts"]["matured"]==1 and result["raw_rows"]==2
    # Reject malformed metadata before decompressing any payload.
    good={"path":"a.json","bytes":1,"sha256":hashlib.sha256(b"a").hexdigest()}
    cases=[(dict(good,bytes=True), "a.json", LIMIT),
           (dict(good,path="../a.json"), "../a.json", LIMIT),
           (dict(good,sha256="invalid"), "a.json", LIMIT),
           (dict(good,bytes=2), "a.json", LIMIT),
           (good, "a.json", 0)]
    for entry,name,budget in cases:
        bad=io.BytesIO()
        with zipfile.ZipFile(bad,"w") as z:
            z.writestr(name,b"a")
            z.writestr("manifest.json",json.dumps({"entries":[entry]}))
        with zipfile.ZipFile(bad) as z:
            try:
                verify(z,budget)
            except ValueError:
                pass
            else:
                raise AssertionError("Invalid archive accepted")
    bad=io.BytesIO()
    with zipfile.ZipFile(bad,"w",compression=zipfile.ZIP_DEFLATED) as z:
        z.writestr("manifest.json",b" "*(MANIFEST_LIMIT+1))
    with zipfile.ZipFile(bad) as z:
        try:
            verify(z)
        except ValueError:
            pass
        else:
            raise AssertionError("Oversized metadata accepted")
    # A full R28 archive beyond the previous 1024-file ceiling.
    for count in (1025, MAX_ENTRIES, MAX_ENTRIES+1):
        buf=io.BytesIO()
        data=b"x"
        entries=[{"path":f"06_reports/fixture-{i}.json","bytes":1,
                  "sha256":hashlib.sha256(data).hexdigest()} for i in range(count)]
        with zipfile.ZipFile(buf,"w") as z:
            for e in entries:
                z.writestr(e["path"],data)
            z.writestr("manifest.json",json.dumps({"entries":entries}))
        with zipfile.ZipFile(buf) as z:
            if count<=MAX_ENTRIES:
                assert len(verify(z,count)["entries"])==count
            else:
                try:
                    verify(z,count)
                except ValueError:
                    pass
                else:
                    raise AssertionError("Entry ceiling not enforced")
    print("AutoScalp ZIP evaluator self-test passed")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("zip",nargs="?")
    p.add_argument("--self-test",action="store_true")
    p.add_argument("--max-gib",type=float,default=.5,help="Explicit local offline verifier input budget; raise for a large ZIP")
    args=p.parse_args()
    if args.self_test:
        self_test()
    elif args.zip:
        with zipfile.ZipFile(args.zip) as z:
            print(json.dumps(evaluate(z,int(args.max_gib*1024**3)),ensure_ascii=False,indent=2,allow_nan=False))
    else:
        p.error("Supply ZIP or --self-test")
