"""Deterministic source inventory and lexical dependency map; not a call graph or runtime proof."""
import argparse
import collections
import hashlib
import json
import re
import subprocess
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[2]
BASE=ROOT/"android/app/src/main/java"
NAMESPACE="com.enaclee.enaverse"
def run():
    tracked=subprocess.check_output(["git","ls-files","-z"],cwd=ROOT).decode().split("\0")
    tracked=[p for p in tracked if p]
    files=sorted(BASE.rglob("*.java"))
    classes={}
    bodies={}
    for path in files:
        source=path.read_text(encoding="utf-8")
        package=re.search(r"(?m)^\s*package\s+([\w.]+)\s*;",source)
        assert package and package[1]== ".".join(path.relative_to(BASE).parts[:-1]),path
        name=path.stem
        assert name not in classes,"Duplicate simple class name: "+name
        # Comments and literals are excluded from approximate symbol relations.
        body=re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\''," ",source)
        assert re.search(r"\b(class|interface|enum|record)\s+"+re.escape(name)+r"\b",body),path
        classes[name]={"path":str(path.relative_to(ROOT)),"package":package[1],"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),"lines":len(source.splitlines()),"bytes":path.stat().st_size}
        bodies[name]=body
    for name,body in bodies.items():
        edges=sorted((set(re.findall(r"\b[A-Z][A-Za-z0-9_]*\b",body))&classes.keys())-{name})
        classes[name]["lexical_dependencies"]=edges
        for match in re.finditer(r"\bimport\s+(?:static\s+)?("+re.escape(NAMESPACE)+r"\.[\w.*]+)\s*;",body):
            imp=match[1]
            if imp.endswith(".*") or imp in (NAMESPACE+".BuildConfig",NAMESPACE+".R"):
                continue
            assert any(imp==v["package"]+"."+k or imp.startswith(v["package"]+"."+k+".") for k,v in classes.items()),"Missing local import "+imp
    manifest=ET.parse(ROOT/"android/app/src/main/AndroidManifest.xml").getroot()
    ns="{http://schemas.android.com/apk/res/android}"
    components=[]
    for node in manifest.iter():
        if node.tag not in ("activity","service","receiver","provider"):
            continue
        name=node.attrib.get(ns+"name","")
        if name.startswith("."):
            assert any(NAMESPACE+name==v["package"]+"."+k for k,v in classes.items()),"Missing manifest class "+name
        components.append({"kind":node.tag,"name":name,"exported":node.attrib.get(ns+"exported")})
    packages=collections.Counter(v["package"] for v in classes.values())
    inbound=collections.Counter(k for v in classes.values() for k in v["lexical_dependencies"])
    categories=collections.Counter(Path(p).suffix or "(none)" for p in tracked)
    inventory=[{"path":p,"bytes":(ROOT/p).stat().st_size,"sha256":hashlib.sha256((ROOT/p).read_bytes()).hexdigest()} for p in tracked if (ROOT/p).is_file()]
    return {"schema":"source-inventory-v1","tracked_files":len(tracked),"tracked_extensions":dict(categories),"tracked_inventory":inventory,"java_main_count":len(classes),"java_main_lines":sum(v["lines"] for v in classes.values()),"packages":dict(packages),"manifest_components":components,"classes":classes,"most_referenced":inbound.most_common(20),"limits":"Lexical references are not proven call edges, lock-order analysis, native linkage or dead-code detection. Compilation, runtime and profiling remain separate gates."}
if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    report=run()
    a.output.parent.mkdir(parents=True,exist_ok=True)
    a.output.write_text(json.dumps(report,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    print("Source inventory:",report["tracked_files"],"tracked files;",report["java_main_count"],"main Java sources;",report["java_main_lines"],"lines")
