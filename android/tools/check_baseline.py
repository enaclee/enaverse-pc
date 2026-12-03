"""Guard audited paths against silent deletion. Baseline blob IDs are independently checked in full history."""
import json
import subprocess
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
def tree(ref):
    raw = subprocess.check_output(["git","ls-tree","-r","-z",ref],cwd=ROOT)
    result = {}
    for entry in raw.split(b"\0"):
        if not entry:
            continue
        meta, path = entry.split(b"\t",1)
        mode, kind, sha = meta.decode().split()
        if kind == "blob":
            result[path.decode()] = (mode, sha)
    return result
def compare(base, current):
    return {"missing":sorted(set(base)-set(current)),
            "changed":sorted(k for k in base.keys() & current.keys() if base[k]!=current[k]),
            "added":sorted(set(current)-set(base))}
def main():
    data=json.loads((ROOT/"android/docs/baseline-inventory.json").read_text())
    assert data["commit"]=="45151aac99a76c56fc44e2788592510cdec88d21"
    base={row["path"]:(row["mode"],row["sha"]) for row in data["files"]}
    assert len(base)==len(data["files"])==111
    assert compare({"x":("100644","a")},{"y":("100644","b")})["missing"]==["x"]
    assert compare({"x":("100644","a")},{"x":("100644","b")})["changed"]==["x"]
    # Full CI checkout includes the audited baseline; fail instead of silently accepting a modified inventory.
    assert tree(data["commit"])==base, "Baseline inventory does not match audited commit"
    current=tree("HEAD")
    result=compare(base,current)
    print(json.dumps({"baseline":len(base),"current":len(current),**result},indent=2))
    if result["missing"]:
        raise SystemExit("Audited files removed; explicit migration/approval required.")
if __name__=="__main__":
    main()
