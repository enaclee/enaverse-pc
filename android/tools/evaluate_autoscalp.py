"""Read-only audit of a user-exported ZIP. No network, no extraction, no model promotion."""
import argparse
import collections
import hashlib
import io
import json
import math
import zipfile

LIMIT = 512 * 1024 * 1024
TRACKS = {"NONOVERLAP_TRAIN", "ROLLING_DISPLAY"}

def finite(v):
    return isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v)

def verify(z):
    names = z.namelist()
    if len(names) != len(set(names)) or len(names) > 1025:
        raise ValueError("Duplicate or too many ZIP entries")
    if sum(x.file_size for x in z.infolist()) > LIMIT + 2 * 1024 * 1024:
        raise ValueError("Archive exceeds bounded export size")
    manifest = json.loads(z.read("manifest.json"))
    entries = manifest["entries"]
    if len(entries) != len(names)-1 or set(names) != {"manifest.json"} | {e["path"] for e in entries}:
        raise ValueError("Manifest inventory mismatch")
    for e in entries:
        h = hashlib.sha256()
        n = 0
        with z.open(e["path"]) as stream:
            for chunk in iter(lambda: stream.read(65536), b""):
                h.update(chunk)
                n += len(chunk)
        if n != e["bytes"] or h.hexdigest() != e["sha256"]:
            raise ValueError("Checksum or size mismatch: "+e["path"])
    return manifest

def key(row, f):
    h = f["horizon_s"]
    at = f["at"]
    track = f.get("track", "NONOVERLAP_TRAIN")
    if not isinstance(h,int) or h not in (15,30,60) or not isinstance(at,int) or at <= 0 or f["target"] != at+h*1000 or track not in TRACKS:
        raise ValueError("Invalid forecast identity")
    return (row["session"], row["market"], h, at, track)

def evaluate(z):
    manifest = verify(z)
    decisions, outcomes = {}, {}
    duplicates = conflicts = malformed = raw_rows = 0
    bad_keys = set()
    for path in z.namelist():
        if not path.startswith("09_live_pressure/") or not path.endswith(".jsonl"):
            continue
        with z.open(path) as stream:
            for line in stream:
                raw_rows += 1
                try:
                    row = json.loads(line)
                    auto = row.get("auto_scalp")
                    if not auto:
                        continue
                    for f in auto["decisions"]:
                        k = key(row,f)
                        if f["at"] != row["at"] or not finite(f["anchor"]) or f["anchor"] <= 0 or not finite(f["estimate_bps"]):
                            raise ValueError("Decision invalid")
                        value = (f,auto["version"])
                        if k in decisions:
                            duplicates += 1
                            if decisions[k] != value:
                                conflicts += 1
                                bad_keys.add(k)
                        else:
                            decisions[k] = value
                    for o in auto["outcomes"]:
                        k = key(row,o["forecast"])
                        value = (o,row.get("label_mid"),row["at"],row.get("generation"))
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
    for k,(f,version) in sorted(decisions.items()):
        session,market,h,at,track = k
        group = (market, h, track, version)
        s = stats[group]
        s["decisions"] += 1
        if k in bad_keys:
            s["identity_conflict"] += 1
            continue
        if track == "NONOVERLAP_TRAIN":
            lane = session,market,h
            if at < previous.get(lane,0):
                overlaps += 1
                s["overlap_excluded"] += 1
                continue
            previous[lane] = f["target"]
        if k not in outcomes:
            s["unresolved"] += 1
            continue
        o,label_mid,observed_at,generation = outcomes[k]
        if o["forecast"] != f or o["observed_at"] != observed_at:
            s["identity_conflict"] += 1
            continue
        if o["status"] != "MATURED":
            s["missing"] += 1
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
        result.append(dict(zip(("market","horizon_s","track","version"),group)) | {
            "counts": {k:v for k,v in s.items() if not k.endswith("_sum")},
            "mae_bps": s["mae_sum"]/n if n else None,
            "zero_mae_bps": s["zero_sum"]/n if n else None,
            "interval_coverage": s["interval_hits"]/s["interval_n"] if s["interval_n"] else None,
            "matched_ridge_mae": s["ridge_sum"]/m if m else None,
            "matched_category_mae": s["category_sum"]/m if m else None,
            "matched_zero_mae": s["matched_zero_sum"]/m if m else None,
        })
    return {"source_sha":manifest.get("source_sha"),"verified_entries":len(manifest["entries"]),
            "raw_rows":raw_rows,"malformed_rows":malformed,"duplicate_records":duplicates,
            "identity_conflicts":conflicts,"nonoverlap_conflicts":overlaps,
            "orphan_outcomes":len(set(outcomes)-set(decisions)),"groups":result,
            "missing_or_excluded":manifest.get("missing_or_excluded",[]),
            "qualification":"UNVALIDATED_RETAINED_SAMPLE_ONLY",
            "limits":"Rolling forecasts overlap; archive retention, missing inputs and unresolved decisions affect denominators. No trading cost or skill certification."}

def self_test():
    f={"horizon_s":60,"at":100000,"target":160000,"track":"NONOVERLAP_TRAIN","anchor":100,"estimate_bps":1,"ridge_bps":1,"category_bps":2,"radius_bps":3}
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
        assert r["groups"][0]["mae_bps"]==1 and r["groups"][0]["zero_mae_bps"]==0 and r["groups"][0]["counts"]["matured"]==1
    print("AutoScalp ZIP evaluator self-test passed")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("zip",nargs="?")
    p.add_argument("--self-test",action="store_true")
    args=p.parse_args()
    if args.self_test:
        self_test()
    elif args.zip:
        with zipfile.ZipFile(args.zip) as z:
            print(json.dumps(evaluate(z),ensure_ascii=False,indent=2,allow_nan=False))
    else:
        p.error("Supply ZIP or --self-test")
