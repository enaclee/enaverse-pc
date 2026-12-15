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
    # 70045 retires the in-app installer with Settings. Keep the offline release
    # parser tests, and prevent either privileged runtime path from reappearing.
    installer = {
        "android/app/src/main/java/com/enaclee/enaverse/data/AppUpdater.java",
        "android/app/src/main/res/xml/update_paths.xml",
    }
    assert "android/app/src/test/java/com/enaclee/enaverse/data/AppUpdater.java" in current
    assert "android/app/src/androidTest/java/com/enaclee/enaverse/core/BuildIdentityDeviceTest.java" in current
    # All other paths from the field audit remain mandatory.
    field_base=tree("a659d3116f618f27d5e5607a674fa1d3d3898757")
    field_missing=sorted(set(field_base)-set(current))
    assert set(field_missing)==installer, "Unexpected change to field inventory: "+repr(field_missing)
    retired_pc = {"ai_provider.py","analytics_app.py","app.py","codex_bridge.py","codex_context.py","core_host.py","paper.py","start.cmd"}
    if retired_pc & set(current) or any(p.startswith("web/") or p.startswith("tests/") for p in current):
        raise SystemExit("Retired PC application sources/UI/tests reintroduced into Android-only branch.")
    result=compare(base,current)
    print(json.dumps({"baseline":len(base),"current":len(current),**result},indent=2))
    # Owner explicitly retired the Android chat on 2026-12-04; exact paths only.
    approved_retired = installer | {
        "android/app/src/androidTest/java/com/enaclee/enaverse/core/AssistantLayoutDeviceTest.java",
        "android/app/src/androidTest/java/com/enaclee/enaverse/core/AssistantMemoryDeviceTest.java",
        "android/app/src/androidTest/java/com/enaclee/enaverse/core/AssistantRuntimeDeviceTest.java",
        "android/app/src/main/java/com/enaclee/enaverse/AssistantActivity.java",
        "android/app/src/main/java/com/enaclee/enaverse/core/AssistantContext.java",
        "android/app/src/main/java/com/enaclee/enaverse/core/AssistantEvents.java",
        "android/app/src/main/java/com/enaclee/enaverse/core/AssistantLoop.java",
        "android/app/src/main/java/com/enaclee/enaverse/core/AssistantMarkdown.java",
        "android/app/src/main/java/com/enaclee/enaverse/core/AssistantPrompt.java",
        "android/app/src/main/java/com/enaclee/enaverse/core/AssistantRuntime.java",
        "android/app/src/main/java/com/enaclee/enaverse/core/ChatExport.java",
        "android/app/src/main/java/com/enaclee/enaverse/core/ReasoningSettings.java",
        "android/app/src/main/java/com/enaclee/enaverse/core/SourcePatch.java",
        "android/app/src/main/java/com/enaclee/enaverse/data/AssistantGitHub.java",
        "android/app/src/main/java/com/enaclee/enaverse/data/AssistantMemory.java",
        "android/app/src/main/java/com/enaclee/enaverse/data/AssistantOAuthProtocol.java",
        "android/app/src/main/java/com/enaclee/enaverse/data/AssistantOpenAI.java",
        "android/app/src/main/java/com/enaclee/enaverse/data/AssistantVault.java",
        "android/app/src/test/java/com/enaclee/enaverse/core/AssistantLoopTest.java",
        "android/app/src/test/java/com/enaclee/enaverse/core/AssistantOAuthTest.java",
        "android/app/src/test/java/com/enaclee/enaverse/core/AssistantPromptTest.java",
        "android/app/src/test/java/com/enaclee/enaverse/core/ChatExportTest.java",
        "android/app/src/test/java/com/enaclee/enaverse/core/ReasoningSettingsTest.java",
        "android/app/src/test/java/com/enaclee/enaverse/core/SourcePatchTest.java",
        "android/docs/ASSISTANT.md",
        # Owner-approved retirement of the legacy PC product from the Android-only branch.
        ".github/workflows/windows.yml",
        "ai_provider.py",
        "analytics_app.py",
        "app.py",
        "codex_bridge.py",
        "codex_context.py",
        "core_host.py",
        "paper.py",
        "start.cmd",
        "tests/test_app.py",
        "tests/test_codex_context.py",
        "tests/test_packaged.py",
        "tests/test_v2.py",
        "web/app.js",
        "web/index.html",
        "web/style.css",
    }
    assert approved_retired <= set(base), "Retirement allowlist not in baseline"
    if set(result["missing"]) - approved_retired:
        raise SystemExit("Unapproved audited files removed; explicit migration/approval required.")
    if approved_retired & set(current):
        raise SystemExit("Retired assistant baseline paths reintroduced without scope revision.")
if __name__=="__main__":
    main()
