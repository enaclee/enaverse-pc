"""Deterministic metadata for the actual verified APK; not a claim of reproducible APK bytes."""
import hashlib, json, re, sys, tempfile
from pathlib import Path

def manifest(apk, sha, version, cert):
    if not re.fullmatch(r"[a-f0-9]{40}", sha) or not re.fullmatch(r"[1-9][0-9]{4,8}", version) or not re.fullmatch(r"[a-f0-9]{64}", cert):
        raise ValueError("Invalid release identity")
    apk = Path(apk)
    if apk.name != "ENAVERSE-android.apk" or not apk.is_file() or not 0 < apk.stat().st_size <= 100 * 1024 * 1024:
        raise ValueError("Invalid APK")
    with apk.open("rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    return {"schema":"enaverse-release-metadata-v1","package":"com.enaclee.enaverse","source_sha":sha,"version_code":int(version),"signer_sha256":cert,"apk":{"name":apk.name,"bytes":apk.stat().st_size,"sha256":digest},"scope":"ANDROID_TECHNICAL_PREVIEW","toolchain":{"jdk_major":17,"gradle":"8.9","compile_sdk":35,"target_sdk":35,"ndk":"28.2.13676358","cmake":"3.22.1"},"evidence_limits":["debug APK emulator tests are separate from signed release","physical device upgrade and predictive quality not certified"],"product":"Android only"}
def self_test():
    with tempfile.TemporaryDirectory() as tmp:
        p=Path(tmp)/"ENAVERSE-android.apk"
        p.write_bytes(b"test")
        m=manifest(p,"a"*40,"70008","b"*64)
        assert m["apk"]["sha256"]==hashlib.sha256(b"test").hexdigest()
        assert m==manifest(p,"a"*40,"70008","b"*64)
        for s,v,c in [("UNKNOWN","70008","b"*64),("a"*40,"0","b"*64),("a"*40,"70008","bad")]:
            try: manifest(p,s,v,c)
            except ValueError: continue
            raise AssertionError("Invalid metadata accepted")
if __name__=="__main__":
    if sys.argv[1:]==["--self-test"]: self_test()
    else: print(json.dumps(manifest(*sys.argv[1:]),sort_keys=True,indent=2))
