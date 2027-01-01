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
import statistics
import zipfile

LIMIT = 512 * 1024 * 1024
AUTO_VERSION = "autoscalp-minute-memory-v5"
POLICY = "matched-live-v6"
LABEL_POLICY = "first-eligible-quote-v1"
TRACKS = {"NONOVERLAP_TRAIN", "ROLLING_DISPLAY"}
INPUT_GAPS = {"INSTRUMENT_UNCONFIRMED","INGRESS_GAP","UNCERTAIN_TRADES","NO_FRESH_QUOTE",
              "L1_UNAVAILABLE_OR_SKEWED","TOO_FEW_TRADES","INCOMPLETE_WINDOW","INVALID_FEATURES","UNKNOWN"}
REGIMES = {"IMPULSE","DRIFT","RANGE","REVERSAL","UNKNOWN"}

def finite(v):
    try:
        return type(v) in (int,float) and math.isfinite(v)
    except OverflowError:
        return False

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
            or type(f["target"]) is not int or f["target"] != at+h*1000 or track not in TRACKS
            or not isinstance(row["market"],str) or not row["market"]):
        raise ValueError("Invalid forecast identity")
    return (row["session"], row["market"], h, at, track)

def verified_target_mid(outcome, target, observed_at):
    """Check receipt, publication and price independently of the polling snapshot.
    A sampled export cannot prove that no earlier eligible tick reached the feed."""
    q = outcome.get("target_quote")
    if not isinstance(q, dict):
        return None
    published, received = q.get("published"), q.get("received")
    bid, ask = q.get("bid"), q.get("ask")
    if (type(published) is not int or type(received) is not int
            or not target <= published <= received <= observed_at
            or received-target > 6500 or received-published > 2000
            or type(outcome.get("target_delay_ms")) is not int or outcome["target_delay_ms"] != received-target
            or type(q.get("depth")) is not int or q["depth"] not in (1, 50)
            or not finite(bid) or not finite(ask) or not 0 < bid < ask
            or not finite(q.get("imbalance")) or abs(q["imbalance"]) > 1
            or any(type(q.get(k)) is not int or q[k]<0 for k in ("matching","sequence","update_id","sequence_reset_at"))
            or q["matching"] > published + 2000 or q["sequence_reset_at"] > published):
        return None
    return bid + (ask-bid)/2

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

def stopped_session(z, manifest):
    """Only join the current stopped session, exact policy and source build."""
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
        if "session_started_ms" in review or "captured_ms" in review:
            start,end = review["session_started_ms"],review["captured_ms"]
            if type(start) is not int or type(end) is not int or not 0 < start <= end:
                raise ValueError("Invalid session bounds")
            meta.update(session_started_ms=start,captured_ms=end)
        summary = {}
        for item in review["markets"]:
            market = item["market"]
            learning = item.get("learning") or {}
            if (not isinstance(market,str) or not market or market in summary
                    or not isinstance(learning,dict) or learning and learning["market"] != market):
                raise ValueError("Invalid market identity")
            summary[market] = learning
        return meta,summary
    except (ValueError,TypeError,KeyError,AttributeError,RecursionError):
        return {"status":"INVALID_REVIEW"}, {}

def draw_origins(meta,summary):
    try:
        if "status" in meta:
            return meta.copy(), {}
        markets = {}
        for market,learning in summary.items():
            row = learning.get("drawn_60s") or {}
            if "recent_origins_ms" not in row:
                continue  # Older exports have aggregate counts only.
            times, truncated = row["recent_origins_ms"], row["truncated_origins"]
            if (not isinstance(times,list) or len(times)>512 or any(type(t) is not int or t<=0 for t in times)
                    or len(set(times))!=len(times) or type(truncated) is not int or truncated<0
                    or type(row["unique_draws"]) is not int or len(times)+truncated != row["unique_draws"]):
                raise ValueError("Invalid visible origins")
            markets[market] = row
        return dict(meta,status="ORIGINS_RECORDED" if markets else "NO_ORIGINS_RECORDED"), markets
    except (ValueError,TypeError,KeyError,AttributeError,RecursionError):
        return {"status":"INVALID_REVIEW"}, {}

def drawn_snapshot(z,manifest):
    return draw_origins(*stopped_session(z,manifest))

class InputAudit:
    """Check first blocking reasons independently of forecast outcomes. A row can
    have no valid input while still resolving one or more previous predictions."""
    def __init__(self,meta):
        self.meta = meta
        self.seen = collections.defaultdict(set)
        self.counts = collections.defaultdict(collections.Counter)
        self.reasons = collections.defaultdict(collections.Counter)

    def observe(self,row,auto):
        meta = self.meta
        if row["session"] != meta.get("session"):
            return
        market,t = row["market"],row["at"]
        counts = self.counts[market]
        if (row.get("build")!=meta["source_sha"] or not isinstance(auto,dict) or auto.get("policy")!=meta["policy"]
                or "session_started_ms" in meta and not meta["session_started_ms"]<=t<=meta["captured_ms"]):
            counts["excluded_identity"] += 1
            return
        if t in self.seen[market]:
            counts["duplicate_rows"] += 1
            return
        self.seen[market].add(t)
        counts["samples"] += 1
        if "kind" not in auto or (auto["kind"] is not None and (not isinstance(auto["kind"],str) or not auto["kind"])):
            counts["invalid_rows"] += 1
            return
        missing = auto["kind"] is None
        counts["no_input"] += int(missing)
        gap = row.get("input_gap")
        if "input_gap" not in row:
            counts["unrecorded_rows"] += 1
        elif missing and isinstance(gap,str) and gap in INPUT_GAPS:
            self.reasons[market][gap] += 1
        elif missing or gap is not None:
            counts["invalid_rows"] += 1

    def report(self,summary):
        markets = []
        for market in sorted(set(summary) | set(self.counts)):
            expected,s = summary.get(market,{}),self.counts[market]
            row = dict(s,market=market,samples=s["samples"],no_input=s["no_input"],
                       no_input_reasons=dict(self.reasons[market]))
            reasons = expected.get("no_input_reasons")
            row["reported_samples"],row["reported_no_input"] = expected.get("samples"),expected.get("no_input")
            row["reported_no_input_reasons"] = reasons
            if type(expected.get("samples")) is not int or type(expected.get("no_input")) is not int:
                status = "NO_SUMMARY"
            elif (not 0<=expected["no_input"]<=expected["samples"] or reasons is not None and (
                    not isinstance(reasons,dict) or any(type(n) is not int or n<0 for n in reasons.values())
                    or sum(reasons.values())!=expected["no_input"])):
                status = "INVALID_SUMMARY"
            elif s["invalid_rows"] or s["duplicate_rows"] or s["excluded_identity"]:
                status = "INVALID_EVIDENCE"
            elif s["samples"] < expected["samples"]:
                status = "INCOMPLETE_EVIDENCE"
            elif s["samples"]!=expected["samples"] or s["no_input"]!=expected["no_input"]:
                status = "SUMMARY_MISMATCH"
            elif not s["samples"]:
                status = "NO_SAMPLES"
            elif s["unrecorded_rows"] or reasons is None:
                status = "NO_ROW_REASONS" if s["unrecorded_rows"]==s["samples"] else "INCOMPLETE_EVIDENCE"
            else:
                status = "MATCH" if row["no_input_reasons"]==reasons else "SUMMARY_MISMATCH"
            markets.append(dict(row,status=status))
        statuses = collections.Counter(r["status"] for r in markets)
        active = set(statuses)-{"NO_SAMPLES"}
        status = (next(iter(active)) if len(active)==1 else "PARTIAL" if active
                  else "NO_SAMPLES" if markets else "NO_MARKETS")
        return dict(self.meta, status=self.meta.get("status",status), markets=markets, status_counts=dict(statuses))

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

def check_median(f, history):
    """Reconstruct FlowOutlook from signed, completed non-overlapping labels.
    Never import another session's checkpoint as known evidence. When some
    inputs predate this archive, only the *error* of a saved value is testable."""
    data = f.get("flow_outlook")
    if not isinstance(data,dict) or data.get("version")!="flow-mirror-v1":
        return None
    n,sign,value = data.get("n"),f.get("sign"),data.get("shadow_median_bps")
    if (not isinstance(f.get("kind"),str) or not f["kind"]
            or type(n) is not int or not 0<=n<=96 or type(f.get("category_n")) is not int
            or n!=min(96,f["category_n"]) or type(sign) is not int or abs(sign)!=1
            or "shadow_median_bps" not in data or (value is not None if n<12 else not finite(value))):
        return "median_invalid"
    if n<12:
        return "median_warmup"
    prior = [x for t,x in history if t<=f["at"]][-96:]
    if len(prior)!=n:
        return "median_history_incomplete"
    center = statistics.median(prior)*sign*n/(n+20)
    return "median_verified" if math.isclose(value,center,abs_tol=1e-8) else "median_mismatch"

def score_outlook(stats, forecast, actual, error, median_ok):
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
    if median_ok and finite(median):
        stats["median_shadow_n"] += 1
        stats["median_shadow_sum"] += abs(median-actual)
        stats["median_matched_current_sum"] += error
        stats["median_matched_flat_sum"] += abs(actual)

def checked_adaptive(f,median_ok):
    """Check that the frozen selection uses the advertised value. This does
    not certify selection policy or reconstruct a pre-session correction."""
    candidate = f["adaptive"]
    if (not isinstance(candidate,dict) or candidate.get("version")!="regime-mae-v1"
            or f["horizon_s"]!=60 or f.get("track")!="NONOVERLAP_TRAIN"
            or not isinstance(candidate.get("regime"),str) or candidate["regime"] not in REGIMES
            or not isinstance(candidate.get("selected"),str) or not finite(candidate.get("estimate_bps"))):
        return False
    values = {"CURRENT":f["estimate_bps"],"FLAT":0.0,"CORRECTION":candidate.get("correction_bps")}
    if median_ok:
        values["MEDIAN"] = f["flow_outlook"]["shadow_median_bps"]
    selected = values.get(candidate["selected"])
    return finite(selected) and math.isclose(selected,candidate["estimate_bps"],abs_tol=1e-8)

def score_adaptive(s, candidate, actual, current_error):
    s["adaptive_n"] += 1
    s["adaptive_sum"] += abs(candidate["estimate_bps"]-actual)
    s["adaptive_matched_current_sum"] += current_error
    s["adaptive_matched_flat_sum"] += abs(actual)
    s["selected_"+candidate["selected"]] += 1

def adaptive_metrics(s):
    n = s["adaptive_n"]
    return {"adaptive_n":n,
            "adaptive_selected":{k[9:]:v for k,v in s.items() if k.startswith("selected_")},
            **{name+"_mae_bps":s[name+"_sum"]/n if n else None
               for name in ("adaptive","adaptive_matched_current","adaptive_matched_flat")}}

def compare_candidates(summary, group, counts, candidate):
    """Compare only matched denominators. A truncated group cannot verify a full-session MAE."""
    expected = summary.get("nonoverlap_60s")
    nkey = "adaptive_n" if candidate=="adaptive" else "median_shadow_n"
    if not isinstance(expected,dict) or nkey not in expected:
        return "NO_SUMMARY"
    n = counts[nkey]
    if (counts["identity_conflict"] or counts["overlap_excluded"] or counts["invalid_outcome"]
            or counts["invalid_adaptive"] and candidate=="adaptive"
            or candidate=="median" and (counts["median_mismatch"] or counts["median_invalid"])):
        return "INVALID_EVIDENCE"
    if expected.get("eligible")!=counts["eligible"] or expected.get("matured")!=counts["matured"]:
        return "INCOMPLETE_EVIDENCE"
    if type(expected[nkey]) is not int or expected[nkey]!=n:
        return "SUMMARY_MISMATCH"
    if candidate=="adaptive":
        choices = expected.get("adaptive_selected")
        if (not isinstance(choices,dict) or any(type(v) is not int or v<0 for v in choices.values())
                or {k:v for k,v in choices.items() if v}!=group.get("adaptive_selected",{})):
            return "SUMMARY_MISMATCH"
    for model in (candidate if candidate=="adaptive" else "median_shadow",
                  candidate+"_matched_current",candidate+"_matched_flat"):
        key = model+"_mae_bps"
        if (key not in expected or not n and expected[key] is not None
                or n and (not finite(expected[key]) or not math.isclose(group[key],expected[key],abs_tol=1e-8))):
            return "SUMMARY_MISMATCH"
    return "MATCH" if n else "NO_ELIGIBLE_PAIRS"

def evaluate(z, max_bytes=LIMIT):
    manifest = verify(z, max_bytes)
    meta,summary = stopped_session(z,manifest)
    inputs = InputAudit(meta)
    drawn,snapshot = draw_origins(meta,summary)
    origins = {(market,t) for market,row in snapshot.items() for t in row["recent_origins_ms"]}
    exposed = {}
    session_rows = collections.Counter()
    decisions, outcomes = {}, {}
    duplicates = conflicts = malformed = raw_rows = incompatible = 0
    bad_keys = set()
    for line in pressure_lines(z):
        raw_rows += 1
        try:
            row = json.loads(line)
            if (not isinstance(row["session"],str) or not row["session"] or type(row["at"]) is not int
                    or row["at"]<=0 or not isinstance(row["market"],str) or not row["market"]):
                raise ValueError("Invalid pressure row")
            session_rows[row["session"]] += 1
            auto = row.get("auto_scalp")
            inputs.observe(row,auto)
            if not auto:
                continue
            if (auto.get("version")!=AUTO_VERSION or auto.get("policy")!=POLICY
                    or auto.get("label_policy")!=LABEL_POLICY):
                incompatible += 1
                continue
            if type(row.get("generation")) is not int or row["generation"] < 0:
                raise ValueError("Invalid feed generation")
            context = (auto["version"],auto["policy"],str(row.get("build","unknown")))
            for f in auto["decisions"]:
                k = key(row,f)
                if f["at"] != row["at"] or not finite(f["anchor"]) or f["anchor"] <= 0 or not finite(f["estimate_bps"]):
                    raise ValueError("Decision invalid")
                value = (f,*context,row.get("generation"))
                if k in decisions:
                    duplicates += 1
                    if decisions[k] != value:
                        conflicts += 1
                        bad_keys.add(k)
                else:
                    decisions[k] = value
            for o in auto["outcomes"]:
                k = key(row,o["forecast"])
                value = (o,row["at"],row["generation"],context)
                if k in outcomes:
                    duplicates += 1
                    if outcomes[k] != value:
                        conflicts += 1
                        bad_keys.add(k)
                else:
                    outcomes[k] = value
        except (ValueError,TypeError,KeyError,AttributeError,OverflowError,RecursionError):
            malformed += 1
    stats = collections.defaultdict(collections.Counter)
    regimes = collections.defaultdict(lambda: collections.defaultdict(collections.Counter))
    # One future label can be queued while the rolling forecast at the exact
    # same origin is processed. Keep it separate from the 96 historical rows.
    histories = collections.defaultdict(lambda:collections.deque(maxlen=97))
    previous = {}
    overlaps = 0
    for k,(f,version,policy,build,origin_generation) in sorted(decisions.items()):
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
                event, observed_at, _, _ = outcomes[k]
                if (event.get("status") == "GAP_OR_INVALID" and event.get("forecast") == f
                        and event.get("observed_at") == observed_at and type(observed_at) is int
                        and at < observed_at < end_at and event.get("actual_bps") is None):
                    end_at = observed_at
            previous[lane] = end_at
        kind = f.get("kind")
        history = histories[session,market,h,version,policy,build,kind] if isinstance(kind,str) and kind else ()
        median = check_median(f,history)
        if median:
            s[median] += 1
        median_ok = median in ("median_verified","median_history_incomplete")
        adaptive = "adaptive" in f and checked_adaptive(f,median_ok)
        if "adaptive" in f and not adaptive:
            s["invalid_adaptive"] += 1
        if k not in outcomes:
            s["unresolved"] += 1
            if visible:
                exposed[market,at] = "pending"
            continue
        o,observed_at,generation,_ = outcomes[k]
        if (o["forecast"] != f or type(o.get("observed_at")) is not int
                or o["observed_at"] != observed_at or not isinstance(o.get("status"),str)):
            s["identity_conflict"] += 1
            continue
        if o["status"] != "MATURED":
            s["missing"] += 1
            if visible:
                exposed[market,at] = "missing"
            continue
        y = o.get("actual_bps")
        mid = verified_target_mid(o,f["target"],observed_at)
        if not finite(y) or mid is None or generation != origin_generation:
            s["invalid_outcome"] += 1
            continue
        ratio = mid/f["anchor"]
        if not finite(ratio) or not ratio>0 or abs(math.log(ratio)*10000-y)>1e-6:
            s["invalid_outcome"] += 1
            continue
        if (track=="NONOVERLAP_TRAIN" and isinstance(history,collections.deque)
                and type(f.get("sign")) is int and abs(f["sign"])==1):
            history.append((observed_at,math.log(ratio)*10000*f["sign"]))
        err = abs(y-f["estimate_bps"])
        s["matured"] += 1
        s["mae_sum"] += err
        s["zero_sum"] += abs(y)
        s["direction_matches"] += int((y>0 and f["estimate_bps"]>0) or (y<0 and f["estimate_bps"]<0))
        if finite(f.get("radius_bps")) and f["radius_bps"]>=0 and f.get("quality_state")!="DEGRADED_PAUSE":
            if f.get("ready") is True:
                if visible:
                    exposed[market,at] = (err,abs(y))
                score_outlook(s,f,y,err,median_ok)
                if adaptive:
                    score_adaptive(s,f["adaptive"],y,err)
                    score_adaptive(regimes[group][f["adaptive"]["regime"]],f["adaptive"],y,err)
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
            "counts": {k:v for k,v in s.items() if not k.endswith("_sum") and not k.startswith("selected_")},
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
        if s["adaptive_n"]:
            result[-1].update(adaptive_metrics(s),by_regime={r:adaptive_metrics(v) for r,v in regimes[group].items()})
        market,h,track,version,policy,build,session = group
        if (h==60 and track=="NONOVERLAP_TRAIN" and session==meta.get("session")
                and build==meta["source_sha"] and policy==meta["policy"]):
            for name in ("adaptive","median"):
                result[-1][name+"_error_check"] = compare_candidates(summary.get(market,{}),result[-1],s,name)
    drawn["markets"] = drawn_scores(snapshot,exposed)
    return {"source_sha":manifest.get("source_sha"),"verified_entries":len(manifest["entries"]),
            "session_rows":dict(sorted(session_rows.items())), "drawn_60s":drawn,
            "input_audit":inputs.report(summary),
            "label_policy":LABEL_POLICY,"excluded_incompatible_rows":incompatible,
            "raw_rows":raw_rows,"malformed_rows":malformed,"duplicate_records":duplicates,
            "identity_conflicts":conflicts,"nonoverlap_conflicts":overlaps,
            "orphan_outcomes":len(set(outcomes)-set(decisions)),"groups":result,
            "missing_or_excluded":manifest.get("missing_or_excluded",[]),
            "qualification":"UNVALIDATED_RETAINED_SAMPLE_ONLY",
            "limits":"The sampled archive cannot verify arrival order of every tick. Rolling forecasts overlap. Missing rows and unresolved decisions affect denominators. Median recomputation uses prior signed labels only within a session. Error checks can include archived predictions with incomplete prior history. Adaptive checks validate recorded choices and errors, not promotion policy, costs or skill."}

def self_test():
    f={"ready":True,"weight":0.25,"raw_estimate_bps":4,"horizon_s":60,"at":100000,"target":160000,"track":"NONOVERLAP_TRAIN","anchor":100,"estimate_bps":1,"ridge_bps":1,"category_bps":2,"radius_bps":3}
    current=dict(version=AUTO_VERSION,policy=POLICY,label_policy=LABEL_POLICY)
    def resolved(forecast,actual):
        at=forecast["target"]
        mid=forecast["anchor"]*math.exp(actual/10000)
        q=dict(bid=mid-.01,ask=mid+.01,depth=1,published=at,received=at,
               sequence=1,update_id=1,sequence_reset_at=0,matching=0,imbalance=0)
        return dict(forecast=forecast,status="MATURED",actual_bps=actual,observed_at=at,
                    target_quote=q,target_delay_ms=0)
    row={"session":"fixture","market":"linear:BTCUSDT","at":100000,"generation":1,
         "auto_scalp":dict(current,decisions=[f],outcomes=[])}
    # The poll price is intentionally different from the first eligible quote.
    end=dict(row,at=160000,label_mid=112,auto_scalp=dict(current,decisions=[],outcomes=[resolved(f,0)]))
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
    for bad in ("legacy", "early", "late", "future", "missing", "wrong_mid"):
        broken=json.loads(json.dumps(end))
        event=broken["auto_scalp"]["outcomes"][0]
        q=event["target_quote"]
        if bad=="legacy":
            del broken["auto_scalp"]["label_policy"]
        elif bad=="early":
            broken["at"]=event["observed_at"]=160100
            q["published"]=158500
        elif bad=="late":
            broken["at"]=event["observed_at"]=q["published"]=q["received"]=166501
            event["target_delay_ms"]=6501
        elif bad=="future":
            q["received"]=160001
            event["target_delay_ms"]=1
        elif bad=="missing":
            del event["target_quote"]
        else:
            q["ask"]+=1
        payload=("\n".join(map(json.dumps,(row,broken)))+"\n").encode()
        archive=io.BytesIO()
        with zipfile.ZipFile(archive,"w") as z:
            z.writestr(path,payload)
            z.writestr("manifest.json",json.dumps({"entries":[{"path":path,"bytes":len(payload),"sha256":hashlib.sha256(payload).hexdigest()}]}))
        with zipfile.ZipFile(archive) as z:
            result=evaluate(z)
            counts=result["groups"][0]["counts"]
            assert not counts.get("matured") and result["groups"][0]["mae_bps"] is None
            if bad=="legacy":
                assert result["excluded_incompatible_rows"]==1 and counts["unresolved"]==1
            else:
                assert counts["invalid_outcome"]==1
    # One APK, two sessions, identical market and origin. Only the second was on screen.
    def session_fixture(draws, *, verified=True, end_build="build"):
        rows = []
        for session, estimate in (("older",2),("newer",1)):
            forecast = dict(f, track="ROLLING_DISPLAY", estimate_bps=estimate, raw_estimate_bps=4*estimate,
                            direction=0, prior_supported=False, sign=1, category_n=12, kind="ALIGNED",
                            flow_outlook=dict(version="flow-mirror-v1",n=12,spread_bps=.2,shadow_median_bps=-.3))
            auto = current
            rows.append(dict(row, session=session, build="build", auto_scalp=dict(auto, decisions=[forecast], outcomes=[])))
            label = dict(end["auto_scalp"]["outcomes"][0], forecast=forecast)
            rows.append(dict(end, session=session, build=end_build, auto_scalp=dict(auto, decisions=[], outcomes=[label])))
        review = dict(schema="session-review-v1", scope="CURRENT_STOPPED", verified_stop=verified,
                      source_sha="build", session="newer", policy=POLICY,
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
        assert g["counts"]["median_history_incomplete"]==1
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
    # Twelve earlier signed moves of +2 bps. The thirteenth prediction faces
    # the opposite flow and must use -2 * 12/32, never its own outcome.
    def candidate_fixture(*,median=-.75, choice="MEDIAN", estimate=-.75, reported=.75,
                          reason="TOO_FEW_TRADES", drop=False, duplicate=False, verified=True,
                          previous_run=False, end_generation=1):
        forecasts,rows = [],[]
        for i in range(14):
            at = 100000+i*60000
            actual = 0 if i==13 else 2 if i%2 else -2
            auto = dict(current,kind=None if i==13 else "ALIGNED",
                        decisions=[],outcomes=[])
            if i:
                auto["outcomes"].append(resolved(forecasts[-1],actual))
            if i<13:
                forecast = dict(f, at=at,target=at+60000,sign=-1 if i%2 or i==12 else 1,kind="ALIGNED",
                                ready=i==12,category_n=i,prior_supported=False,direction=0,
                                flow_outlook=dict(version="flow-mirror-v1",n=i,spread_bps=.2,
                                                  shadow_median_bps=median if i==12 else None),
                                adaptive=dict(version="regime-mae-v1",regime="RANGE",correction_bps=-.5 if i==12 else None,
                                              selected=choice if i==12 else "CURRENT",estimate_bps=estimate if i==12 else 1))
                forecasts.append(forecast)
                auto["decisions"].append(forecast)
            rows.append(dict(row,session="live",at=at,build="build",generation=end_generation if i==13 else 1,
                             auto_scalp=auto,input_gap=reason if i==13 else None,label_mid=100*math.exp(actual/10000)))
        if drop:
            rows.pop()
        if duplicate:
            rows.append(rows[0])
        if previous_run:
            rows += [dict(r,session="earlier") for r in rows[:-1]]
        lane = dict(eligible=1,matured=13,median_shadow_n=1,median_shadow_mae_bps=.75,
                    median_matched_flat_mae_bps=0,median_matched_current_mae_bps=1,
                    adaptive_n=1,adaptive_mae_bps=reported,adaptive_selected={choice:1},
                    adaptive_matched_flat_mae_bps=0,adaptive_matched_current_mae_bps=1)
        learning = dict(market=row["market"],samples=14,no_input=1,no_input_reasons={"TOO_FEW_TRADES":1},
                        nonoverlap_60s=lane)
        review = dict(schema="session-review-v1",scope="CURRENT_STOPPED",verified_stop=verified,
                      source_sha="build",session="live",policy=POLICY,
                      session_started_ms=90000,captured_ms=900000,markets=[dict(market=row["market"],learning=learning)])
        files = {path:("\n".join(map(json.dumps,rows))+"\n").encode(),
                 "01_snapshot/session-review.json":json.dumps(review).encode()}
        buf=io.BytesIO()
        with zipfile.ZipFile(buf,"w") as archive:
            for name,data in files.items():
                archive.writestr(name,data)
            entries = [dict(path=n,bytes=len(b),sha256=hashlib.sha256(b).hexdigest()) for n,b in files.items()]
            archive.writestr("manifest.json",json.dumps(dict(entries=entries,source_sha="build",session_scope="CURRENT_STOPPED")))
        with zipfile.ZipFile(buf) as archive:
            trial = evaluate(archive)
        return trial["input_audit"],next(g for g in trial["groups"] if g["session"]=="live")
    for selection,estimate in (("MEDIAN",-.75),("CURRENT",1),("FLAT",0),("CORRECTION",-.5)):
        audit,group = candidate_fixture(choice=selection,estimate=estimate,reported=abs(estimate),previous_run=True)
        assert audit["status"]=="MATCH" and audit["markets"][0]["samples"]==14
        assert group["median_error_check"]==group["adaptive_error_check"]=="MATCH"
        assert group["counts"]["median_verified"]==1 and group["counts"]["median_warmup"]==12
        assert group["by_regime"]["RANGE"]["adaptive_selected"]=={selection:1}
        assert group["adaptive_n"]==1 and group["adaptive_mae_bps"]==abs(estimate)
    assert candidate_fixture(reason="INCOMPLETE_WINDOW")[0]["status"]=="SUMMARY_MISMATCH"
    assert candidate_fixture(reason=None)[0]["status"]=="INVALID_EVIDENCE"
    assert candidate_fixture(duplicate=True)[0]["status"]=="INVALID_EVIDENCE"
    assert candidate_fixture(drop=True)[0]["status"]=="INCOMPLETE_EVIDENCE"
    assert candidate_fixture(verified=False)[0]["status"]=="UNVERIFIED_SESSION"
    assert candidate_fixture(reported=0)[1]["adaptive_error_check"]=="SUMMARY_MISMATCH"
    assert candidate_fixture(median=-1)[1]["counts"]["median_mismatch"]==1
    assert candidate_fixture(estimate=-1)[1]["adaptive_error_check"]=="INVALID_EVIDENCE"
    assert candidate_fixture(end_generation=2)[1]["counts"]["invalid_outcome"]==1
    # Early abandonment releases its lane, an unconfirmed overlap does not.
    next_f = dict(f, at=120000, target=180000)
    for abandoned in (True, False):
        middle = dict(row, at=120000, auto_scalp=dict(row["auto_scalp"],decisions=[next_f],outcomes=[
            {"forecast":f,"observed_at":120000,"status":"GAP_OR_INVALID","actual_bps":None}
        ] if abandoned else []))
        last = dict(end, at=180000, auto_scalp=dict(end["auto_scalp"],outcomes=[
            resolved(next_f,0)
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
           (dict(good,sha256=hashlib.sha256(b"b").hexdigest()), "a.json", LIMIT),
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
