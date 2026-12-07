"""Lossless file-level incremental backup of verified ENAVERSE full diagnostic ZIPs.

No live Android import, no deletion, no path extraction, no SQLite/WAL partial-file diffs.
A changed database is copied in full. Keep the exact verified base until reconstruction passes.
"""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import tempfile
import zipfile
from evaluate_autoscalp import verify, LIMIT, MANIFEST_LIMIT, MAX_ENTRIES, PATH, HASH

SCHEMA = "enaverse-incremental-v1"

def digest(data):
    return hashlib.sha256(data).hexdigest()

def small(z, name):
    if z.getinfo(name).file_size > MANIFEST_LIMIT:
        raise ValueError("Manifest exceeds bounded metadata size")
    return z.read(name)

def inventory(raw, budget):
    m = json.loads(raw)
    if m.get("schema") != "enaverse-research-export-v1":
        raise ValueError("Not a full ENAVERSE export manifest")
    entries = m["entries"]
    if not isinstance(entries,list) or len(entries)>MAX_ENTRIES:
        raise ValueError("Manifest entry limit")
    out = {}
    total = 0
    for e in entries:
        name, size, sha = e["path"], e["bytes"], e["sha256"]
        if (not isinstance(name,str) or not PATH.fullmatch(name)
            or name == "manifest.json" or any(p in ("",".","..") for p in name.split("/"))
            or name in out or not isinstance(size,int) or isinstance(size,bool) or size<0
            or not isinstance(sha,str) or not HASH.fullmatch(sha)):
            raise ValueError("Invalid manifest entry")
        out[name]=(size,sha)
        total+=size
        if total>budget:
            raise ValueError("Target exceeds explicit local byte budget")
    return out

def full(z,budget):
    raw=small(z,"manifest.json")
    entries=inventory(raw,budget)
    verify(z,budget)
    return raw,entries

def transfer(src,name,dst,target,expected):
    size,sha=expected
    if src.getinfo(name).file_size!=size:
        raise ValueError("Entry length: "+name)
    n=0
    h=hashlib.sha256()
    with src.open(name) as a,dst.open(target,"w",force_zip64=True) as b:
        for chunk in iter(lambda:a.read(65536),b""):
            n+=len(chunk)
            if n>size:
                raise ValueError("Entry grew: "+name)
            h.update(chunk)
            b.write(chunk)
    if n!=size or h.hexdigest()!=sha:
        raise ValueError("Entry hash: "+name)

def atomic_output(destination, writer):
    destination=Path(destination)
    if destination.exists():
        raise FileExistsError(destination)
    fd,tmp=tempfile.mkstemp(prefix=".ena-backup-",suffix=".zip",dir=destination.parent)
    os.close(fd)
    try:
        result=writer(Path(tmp))
        with open(tmp,"rb") as f:
            os.fsync(f.fileno())
        # Atomic no-overwrite publication; fail safely on filesystems without hard links.
        os.link(tmp,destination)
        return result
    finally:
        os.unlink(tmp)

def create(base_path,target_path,destination,budget=LIMIT):
    with zipfile.ZipFile(base_path) as base,zipfile.ZipFile(target_path) as target:
        braw,old=full(base,budget)
        traw,new=full(target,budget)
        changed={n:v for n,v in new.items() if old.get(n)!=v}
        removed=sorted(set(old)-set(new))
        descriptor={"schema":SCHEMA,"base_manifest_sha256":digest(braw),
                    "target_manifest_sha256":digest(traw),"removed":removed}
        def write(path):
            with zipfile.ZipFile(path,"w",compression=zipfile.ZIP_DEFLATED) as out:
                out.writestr("delta.json",json.dumps(descriptor,sort_keys=True))
                out.writestr("target-manifest.json",traw)
                for name,expected in sorted(changed.items()):
                    transfer(target,name,out,"changed/"+name,expected)
            # Reopen and verify every changed entry before publishing the delta.
            with zipfile.ZipFile(path) as check:
                meta,raw,expected=delta_metadata(check,braw,old,budget)
                if raw!=traw or expected!=changed:
                    raise ValueError("Delta readback mismatch")
                for name,(size,sha) in expected.items():
                    h=hashlib.sha256()
                    n=0
                    with check.open("changed/"+name) as stream:
                        for chunk in iter(lambda:stream.read(65536),b""):
                            n+=len(chunk)
                            if n>size:
                                raise ValueError("Delta entry grew")
                            h.update(chunk)
                    if n!=size or h.hexdigest()!=sha:
                        raise ValueError("Delta readback hash")
            return {"status":"DELTA_VERIFIED","changed_files":len(changed),
                    "reused_files":len(new)-len(changed),"removed_paths":removed,
                    "changed_raw_bytes":sum(v[0] for v in changed.values()),
                    "base_manifest_sha256":digest(braw),"target_manifest_sha256":digest(traw)}
        return atomic_output(destination,write)

def delta_metadata(delta,braw,old,budget):
    names=delta.namelist()
    if len(names)!=len(set(names)) or len(names)>MAX_ENTRIES+2:
        raise ValueError("Invalid delta inventory")
    meta=json.loads(small(delta,"delta.json"))
    traw=small(delta,"target-manifest.json")
    if (meta["schema"]!=SCHEMA or meta["base_manifest_sha256"]!=digest(braw)
        or meta["target_manifest_sha256"]!=digest(traw)):
        raise ValueError("Wrong base or target manifest")
    new=inventory(traw,budget)
    changed={n:v for n,v in new.items() if old.get(n)!=v}
    if (meta["removed"]!=sorted(set(old)-set(new))
        or set(names)!={"delta.json","target-manifest.json"}|{"changed/"+n for n in changed}):
        raise ValueError("Delta inventory mismatch")
    for n,(size,sha) in changed.items():
        if delta.getinfo("changed/"+n).file_size!=size:
            raise ValueError("Delta size mismatch: "+n)
    return meta,traw,changed

def rebuild(base_path,delta_path,destination,budget=LIMIT):
    with zipfile.ZipFile(base_path) as base,zipfile.ZipFile(delta_path) as delta:
        braw,old=full(base,budget)
        meta,traw,changed=delta_metadata(delta,braw,old,budget)
        new=inventory(traw,budget)
        def write(path):
            with zipfile.ZipFile(path,"w",compression=zipfile.ZIP_DEFLATED) as out:
                for name,expected in sorted(new.items()):
                    if name in changed:
                        transfer(delta,"changed/"+name,out,name,expected)
                    else:
                        transfer(base,name,out,name,expected)
                out.writestr("manifest.json",traw)
            with zipfile.ZipFile(path) as check:
                actual,entries=full(check,budget)
                if actual!=traw or entries!=new:
                    raise ValueError("Reconstructed archive differs")
            return {"status":"REBUILT_VERIFIED","entries":len(new),
                    "target_manifest_sha256":digest(traw),
                    "scope":"Exact file contents and manifest; ZIP container bytes may differ."}
        return atomic_output(destination,write)

def self_test():
    with tempfile.TemporaryDirectory() as d:
        root=Path(d)
        def bundle(name,files):
            path=root/name
            m={"schema":"enaverse-research-export-v1","entries":[
                {"path":n,"bytes":len(v),"sha256":digest(v)} for n,v in files.items()]}
            with zipfile.ZipFile(path,"w") as z:
                for n,v in files.items():
                    z.writestr(n,v)
                z.writestr("manifest.json",json.dumps(m))
            return path
        base=bundle("base.zip",{"a.json":b"same","b.db":b"old","b.db-wal":b"old wal","gone.json":b"old"})
        target=bundle("target.zip",{"a.json":b"same","b.db":b"new","c.json":b"new file"})
        delta=root/"delta.zip"
        result=create(base,target,delta)
        assert result["changed_files"]==2 and result["reused_files"]==1
        assert result["removed_paths"]==["b.db-wal","gone.json"]
        restored=root/"restored.zip"
        rebuild(base,delta,restored)
        with zipfile.ZipFile(target) as a,zipfile.ZipFile(restored) as b:
            assert set(a.namelist())==set(b.namelist())
            assert all(a.read(n)==b.read(n) for n in a.namelist())
        wrong=bundle("wrong.zip",{"a.json":b"wrong"})
        for b,dd,label in [(wrong,delta,"wrong-base")]:
            try:
                rebuild(b,dd,root/(label+".zip"))
            except ValueError:
                assert not (root/(label+".zip")).exists()
            else:
                raise AssertionError("Wrong base accepted")
        damaged=root/"damaged.zip"
        with zipfile.ZipFile(delta) as a,zipfile.ZipFile(damaged,"w") as b:
            for n in a.namelist():
                b.writestr(n,b"bad" if n=="changed/b.db" else a.read(n))
        try:
            rebuild(base,damaged,root/"bad.zip")
        except ValueError:
            assert not (root/"bad.zip").exists()
        else:
            raise AssertionError("Corruption accepted")
        try:
            rebuild(base,delta,restored)
        except FileExistsError:
            pass
        else:
            raise AssertionError("Existing output overwritten")
        # Old and new full archives remain reconstructable above the legacy ceiling.
        many={f"06_reports/fixture-{i}.json":b"x" for i in range(1025)}
        large_base=bundle("large-base.zip",many)
        large_new=dict(many)
        large_new["06_reports/fixture-0.json"]=b"changed"
        large_new["06_reports/fixture-1025.json"]=b"added"
        large_target=bundle("large-target.zip",large_new)
        large_delta=root/"large-delta.zip"
        stats=create(large_base,large_target,large_delta)
        assert stats["changed_files"]==2 and stats["reused_files"]==1024
        large_restored=root/"large-restored.zip"
        rebuild(large_base,large_delta,large_restored)
        with zipfile.ZipFile(large_target) as a,zipfile.ZipFile(large_restored) as b:
            assert set(a.namelist())==set(b.namelist())
            assert all(a.read(n)==b.read(n) for n in a.namelist())
    print("Incremental backup roundtrip, wrong-base, corruption and no-overwrite fixtures passed")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--self-test",action="store_true")
    p.add_argument("--max-gib",type=float,default=.5)
    p.add_argument("mode",choices=("create","rebuild"),nargs="?")
    p.add_argument("base",nargs="?")
    p.add_argument("second",nargs="?")
    p.add_argument("output",nargs="?")
    a=p.parse_args()
    if a.self_test:
        self_test()
    elif a.mode and a.base and a.second and a.output and a.max_gib>0:
        fn=create if a.mode=="create" else rebuild
        print(json.dumps(fn(a.base,a.second,a.output,int(a.max_gib*1024**3)),ensure_ascii=False,indent=2))
    else:
        p.error("Supply create BASE NEW DELTA or rebuild BASE DELTA FULL, or --self-test")
