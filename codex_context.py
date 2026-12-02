"""Bounded direct context. No shell is required to read project files."""
import json, os, re, tempfile
from pathlib import Path
MAX_CONTEXT=150000
MAX_FILE=30000
MAX_HISTORY=24000
MAX_DIAGNOSTICS=48000
SECRET_KEYS=re.compile(r"(?i)(password|passwd|secret|token|api[_-]?key|authorization|cookie|login|account_id)")
SECRET_TEXT=re.compile(r"(?i)(Bearer\s+)[A-Za-z0-9._~+/\-=]+|(?:sk-[A-Za-z0-9_-]{16,})")
def scrub(x):
    if isinstance(x,dict):return {k:scrub(v) for k,v in x.items() if not SECRET_KEYS.search(str(k))}
    if isinstance(x,list):return [scrub(v) for v in x]
    if isinstance(x,str):return SECRET_TEXT.sub("[REDACTED]",x)
    return x
def encode(x):return json.dumps(x,ensure_ascii=False,allow_nan=False,separators=(",",":"))
def trim_history(messages):
    result=[];size=0
    for m in reversed(messages[-24:]):
        if not isinstance(m,dict) or m.get("role") not in ("user","assistant") or not isinstance(m.get("content"),str):continue
        row={"role":m["role"],"content":scrub(m["content"][:12000])}
        n=len(encode(row))+1
        if size+n>MAX_HISTORY:break
        result.append(row);size+=n
    return list(reversed(result))
def load_history(path):
    try:
        if path.stat().st_size>MAX_HISTORY*8:return []
        data=json.loads(path.read_text("utf-8"))
        return trim_history(data) if isinstance(data,list) else []
    except (OSError,ValueError,TypeError):return []
def save_history(path,messages):
    path.parent.mkdir(parents=True,exist_ok=True)
    fd,tmp=tempfile.mkstemp(prefix=".assistant-",dir=path.parent)
    try:
        with os.fdopen(fd,"w",encoding="utf-8") as f:f.write(encode(trim_history(messages)))
        os.replace(tmp,path)
    finally:
        if os.path.exists(tmp):os.unlink(tmp)
def read_source(root,name):
    path=root.joinpath(*name.split("/"))
    if not path.resolve().is_relative_to(root.resolve()) or path.is_symlink() or not path.is_file():return None
    if path.stat().st_size>2*1024*1024:return None
    try:return path.read_text("utf-8")
    except (OSError,UnicodeError):return None
def build_context(root,app_files,core_dir,snapshot,prompt,history):
    root=Path(root);candidates=[(root,n,n) for n in app_files]
    if core_dir:
        core_dir=Path(core_dir)
        m=json.loads((core_dir/"manifest.json").read_text("utf-8"))
        for n in ("manifest.json",*m["files"]):
            if n=="manifest.json" or (n.startswith(("scripts/","docs/","research/","tests/")) and Path(n).suffix in (".py",".md",".json",".txt",".csv")):
                candidates.append((core_dir,n,"ENACORE/"+n))
    # Prefer named files; otherwise entrypoints, contract, architecture, and data adapters.
    q=prompt.casefold()
    priority={"analytics_app.py":0,"core_host.py":1,"codex_bridge.py":2,"codex_context.py":3,"PROJECT_MEMORY.md":4,"ENACORE/docs/API_CONTRACT.json":5,"ENACORE/scripts/enacore_desktop.py":6,"ENACORE/manifest.json":7}
    def rank(row):
        label=row[2];name=Path(label).name.casefold()
        return (0 if name in q or label.casefold() in q else 1,priority.get(label,30 if label.startswith("ENACORE/scripts/") else 50 if label.startswith("ENACORE/") else 20))
    candidates.sort(key=rank)
    diag=scrub(snapshot)
    # Keep a valid JSON object, not broken/truncated JSON. Prefer compact per-field subset.
    if len(encode(diag))>MAX_DIAGNOSTICS:
        reduced={"truncated":True}
        for key in ("markets","core","errors","status","mt5_configured","rows"):
            if key not in diag:continue
            val=diag[key]
            if key=="rows" and isinstance(val,list):
                val=[{k:v for k,v in row.items() if k in ("symbol","status","quote","quote_valid","quote_age_ms","quote_error","bar_error","source","quote_transport","bar_age_ms")} for row in val if isinstance(row,dict)]
            if len(encode({**reduced,key:val}))<=MAX_DIAGNOSTICS:reduced[key]=val
        diag=reduced
    files=[];omitted=[]
    data={"diagnostics":diag,"history":trim_history(history),"files":files,"omitted":omitted}
    # Reserve room for omitted-file inventory and serialization overhead.
    for source,name,label in candidates:
        try: raw=read_source(source,name)
        except (OSError,ValueError):raw=None
        if raw is None:omitted.append({"path":label,"reason":"unavailable"});continue
        raw=scrub(raw)
        max_len=min(len(raw),MAX_FILE)
        entry={"path":label,"content":raw[:max_len],"complete":max_len==len(raw)}
        if not entry["complete"]:
            entry["note"]="Only leading characters included"
        files.append(entry)
        if len(encode(data))>MAX_CONTEXT-12000:
            files.pop();omitted.append({"path":label,"reason":"context budget"})
    payload=encode(data)
    if len(payload)>MAX_CONTEXT:raise ValueError("Контекст проекта слишком большой; уточните конкретный файл")
    report={"files":len(files),"complete_files":sum(x["complete"] for x in files),"omitted":len(omitted),"history_messages":len(data["history"]),"diagnostics_truncated":bool(diag.get("truncated",False))}
    return payload,report
