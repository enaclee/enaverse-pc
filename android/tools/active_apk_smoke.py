#!/usr/bin/env python3
"""Active-session smoke on exact accepted debug APK, no test-data injection."""
import hashlib,json,pathlib,re,subprocess,sys,time,xml.etree.ElementTree as ET
P="com.enaclee.enaverse"
SHA="076195989b7db0d0874b666b58cc573c0592e610"
APK_SHA="82be84f55e4733ed8261e6dfb6fca6ea5605eab411367c563eaf9b3f3d9d7779"
apk=pathlib.Path(sys.argv[1]);out=pathlib.Path(sys.argv[2]);out.mkdir(parents=True,exist_ok=True)
report={"apk_sha256":APK_SHA,"source_sha":SHA,"scope":"real public exchange network; fresh emulator install; no trades submitted","result":"INCOMPLETE","samples":[]}
def adb(*args,timeout=30):
    r=subprocess.run(["adb",*args],capture_output=True,timeout=timeout)
    if r.returncode: raise RuntimeError("adb "+str(args[:3])+": "+r.stderr.decode(errors="replace")[-500:])
    return r.stdout
def save(name,data): (out/name).write_bytes(data)
def snap(name):
    save(name+".png",adb("exec-out","screencap","-p"))
def dump(name):
    last=None
    for _ in range(4):
        try:
            adb("shell","uiautomator","dump","/sdcard/enaverse-smoke.xml",timeout=20)
            raw=adb("exec-out","cat","/sdcard/enaverse-smoke.xml");save(name+".xml",raw)
            return ET.fromstring(raw)
        except Exception as e: last=e;time.sleep(2)
    raise RuntimeError("UI dump failed: "+str(last))
def tap(label,name):
    tree=dump(name)
    for n in tree.iter("node"):
        if (n.get("text","").strip().casefold()==label.casefold() or n.get("content-desc","").strip().casefold()==label.casefold()) and n.get("enabled")=="true":
            xy=list(map(int,re.findall(r"\d+",n.get("bounds",""))))
            if len(xy)==4 and xy[2]>xy[0] and xy[3]>xy[1]:
                adb("shell","input","tap",str((xy[0]+xy[2])//2),str((xy[1]+xy[3])//2));return
    raise RuntimeError("Enabled control not found: "+label)
def quality():
    raw=adb("exec-out","run-as",P,"cat","files/market-quality-last.json")
    q=json.loads(raw)
    if q.get("source_sha")!=SHA: raise RuntimeError("Quality source identity mismatch")
    return q
def summarize(q):
    rows=q.get("markets",[])
    return {"captured_ms":q["captured_ms"],"status":q["status"],"fresh_quotes":sum(r.get("fresh_quote") is True for r in rows),"markets":len(rows),"applied_public_messages":sum(t.get("applied",0) for r in rows for t in r.get("topic_telemetry",{}).values()),"trade_rows":sum(r.get("accepted_trade_rows",0) for r in rows),"bars_60m":sum(r.get("bars_60m",0) for r in rows),"resource":q.get("resource_sample"),"chart_cpu":q.get("chart_cpu_sample")}
try:
    assert hashlib.sha256(apk.read_bytes()).hexdigest()==APK_SHA,"APK digest mismatch"
    adb("wait-for-device")
    try: adb("logcat","-c")
    except Exception: pass
    assert b"Success" in adb("install","-t",str(apk),timeout=90),"Install unsuccessful"
    try: adb("shell","pm","grant",P,"android.permission.POST_NOTIFICATIONS")
    except Exception: pass # API26 has no notification runtime permission.
    adb("shell","am","start","-W","-n",P+"/.MainActivity")
    time.sleep(8);snap("01-offline")
    tap("Запустить анализ","01-offline")
    start=time.monotonic();last_capture=-1
    while time.monotonic()-start<155:
        time.sleep(10)
        try:
            q=quality()
            if q["captured_ms"]!=last_capture:
                last_capture=q["captured_ms"];s=summarize(q);report["samples"].append(s)
                save("quality-"+str(len(report["samples"]))+".json",json.dumps(q,ensure_ascii=False,indent=2).encode())
                print(json.dumps(s,ensure_ascii=False),flush=True)
        except (RuntimeError,FileNotFoundError,json.JSONDecodeError) as e:
            print("Checkpoint unavailable:",e,flush=True)
        if not adb("shell","pidof",P).strip(): raise RuntimeError("Application process disappeared")
    snap("02-active")
    tap("Остановить анализ","02-active")
    final=None
    for _ in range(18):
        time.sleep(3)
        try:
            q=quality()
            if q.get("status")=="STOPPED_SNAPSHOT": final=q;break
        except Exception: pass
    if final is None: raise RuntimeError("No stopped-session diagnostic")
    save("quality-stopped.json",json.dumps(final,ensure_ascii=False,indent=2).encode())
    snap("03-stopped")
    report["final"]=summarize(final)
    assert final.get("termination_reason")=="USER_STOP","Unexpected termination reason"
    assert isinstance(final.get("network_performance"),dict),"Final network diagnostics missing"
    families=final.get("evaluation_session",{}).get("families",{})
    assert set(families)=={"FORECAST","CSCALP"} and all(x.get("balanced") for x in families.values()),"Evaluation accounting incomplete"
    active=[x for x in report["samples"] if x["status"]=="RUNNING_CHECKPOINT"]
    report["active_checkpoints"]=len(active)
    if len(active)<2:
        report["result"]="INSUFFICIENT_ACTIVE_CHECKPOINTS";raise RuntimeError("Need two actual running checkpoints")
    if not any(x["fresh_quotes"]>0 for x in active) or report["final"]["applied_public_messages"]<=0 or report["final"]["trade_rows"]<=0:
        report["result"]="NETWORK_OR_MARKET_DATA_UNCONFIRMED";raise RuntimeError("No proof of real quote/trade ingress; possible exchange/runner restriction")
    if report["final"]["bars_60m"]<=0: raise RuntimeError("No observed closed bars")
    report["result"]="PASS_ACTIVE_SMOKE"
except Exception as e:
    if report["result"]=="INCOMPLETE":report["result"]="FAIL"
    report["error"]=str(e);raise
finally:
    try:save("logcat.txt",adb("logcat","-d","-t","3000"))
    except Exception:pass
    try:save("meminfo.txt",adb("shell","dumpsys","meminfo",P))
    except Exception:pass
    save("summary.json",json.dumps(report,ensure_ascii=False,indent=2).encode())
