#!/usr/bin/env python3
"""Verify delivered APK identity without installing, publishing or certifying predictions."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

PACKAGES = ("com.enaclee.enaverse", "com.enaclee.enaverse.studio")
DIGEST = re.compile(r"[0-9a-f]{64}")
PACKAGE = re.compile(r"package: name='([^']+)' versionCode='([0-9]+)'(?: .*)?")
SIGNER = re.compile(r"Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})")


def sha256(value):
    value = value.strip().lower()
    if not DIGEST.fullmatch(value):
        raise ValueError("expected a raw SHA-256 (64 hexadecimal digits)")
    return value


def read_artifact(apk):
    p = Path(apk).resolve(strict=True)
    if p.suffix.lower() != ".apk" or not p.is_file() or not 0 < p.stat().st_size <= 100 * 1024 * 1024:
        raise ValueError("expected a nonempty local APK within 100 MiB")
    with p.open("rb") as f:
        return p, hashlib.file_digest(f, "sha256").hexdigest()


def parse_package(output):
    lines = [x for x in output.splitlines() if x.startswith("package:")]
    m = PACKAGE.fullmatch(lines[0]) if len(lines) == 1 else None
    if not m or m[1] not in PACKAGES or int(m[2]) < 1:
        raise ValueError("unexpected or ambiguous aapt package/version")
    return m[1], int(m[2])


def parse_signer(output):
    digests = [m[1].lower() for line in output.splitlines() if (m := SIGNER.fullmatch(line))]
    if len(digests) != 1:
        raise ValueError("normal upgrade requires exactly one verified signer")
    return digests[0]


def run_sdk(tool, *args):
    return subprocess.run([str(tool), *map(str, args)], check=True, capture_output=True,
                          text=True, timeout=30).stdout


def inspect(sdk, apk, digest, execute):
    package, version = parse_package(execute(sdk / "aapt", "dump", "badging", apk))
    signer = parse_signer(execute(sdk / "apksigner", "verify", "--print-certs", apk))
    return {"package": package, "version_code": version, "signer_sha256": signer, "apk_sha256": digest}


def upgrade(candidate, previous):
    if previous is None:
        return "UNKNOWN_NO_INSTALLED_REFERENCE"
    if candidate["package"] != previous["package"]:
        return "BLOCKED_PACKAGE_MISMATCH"
    if candidate["signer_sha256"] != previous["signer_sha256"]:
        return "BLOCKED_SIGNER_MISMATCH"
    if candidate["version_code"] < previous["version_code"]:
        return "BLOCKED_DOWNGRADE"
    if candidate["version_code"] == previous["version_code"]:
        return "SAME_VERSION_REPLACEMENT_NOT_UPGRADE"
    return "ELIGIBLE_BY_APK_METADATA_ONLY"


def check(apk, sdk, package, version, tested_digest, signer, installed_reference=None, execute=run_sdk):
    p, digest = read_artifact(apk)
    if digest != sha256(tested_digest):
        raise ValueError("candidate bytes differ from the APK handed to both CI emulators")
    candidate = inspect(sdk, p, digest, execute)
    if (candidate["package"], candidate["version_code"], candidate["signer_sha256"]) != (package, version, sha256(signer)):
        raise ValueError("candidate package/version/signer does not match expected identity")
    previous = None
    if installed_reference:
        original, original_digest = read_artifact(installed_reference)
        previous = inspect(sdk, original, original_digest, execute)
    return {"scope": "exact APK byte and metadata check only", "candidate": candidate, "installed_reference": previous,
            "installed_reference_is_caller_supplied": previous is not None, "upgrade": upgrade(candidate, previous),
            "ci_pass_and_source_commit_checked_by_this_tool": False,
            "xiaomi_install_and_history_preservation_verified": False, "predictive_skill_verified": False}


def self_test():
    from unittest import TestCase
    from unittest.mock import patch
    t = TestCase()
    pkg, studio = PACKAGES
    signer, other = "a" * 64, "b" * 64
    meta = {"candidate.apk": (pkg, 70049, signer), "old.apk": (pkg, 70048, signer)}

    def mock(tool, *args):
        name, code, cert = meta[Path(args[-1]).name]
        if tool.name == "aapt":
            return f"package: name='{name}' versionCode='{code}' versionName='test'\n"
        return f"Signer #1 certificate SHA-256 digest: {cert.upper()}\n"

    base, p, old = Path("."), Path("candidate.apk"), Path("old.apk")
    digest = hashlib.sha256(b"synthetic APK input").hexdigest()
    with patch(__name__ + ".read_artifact", side_effect=lambda path: (path, digest)):
        def run(reference=old, tested_digest=digest, expected_signer=signer):
            return check(p, base, pkg, 70049, tested_digest, expected_signer, reference, mock)

        t.assertEqual(run()["upgrade"], "ELIGIBLE_BY_APK_METADATA_ONLY")
        t.assertFalse(run()["xiaomi_install_and_history_preservation_verified"])
        t.assertEqual(run(None)["upgrade"], "UNKNOWN_NO_INSTALLED_REFERENCE")
        for before, want in (((studio, 70048, signer), "BLOCKED_PACKAGE_MISMATCH"),
                             ((pkg, 70048, other), "BLOCKED_SIGNER_MISMATCH"),
                             ((pkg, 70049, signer), "SAME_VERSION_REPLACEMENT_NOT_UPGRADE"),
                             ((pkg, 70050, signer), "BLOCKED_DOWNGRADE")):
            meta["old.apk"] = before
            t.assertEqual(run()["upgrade"], want)
        with t.assertRaisesRegex(ValueError, "bytes differ"):
            run(tested_digest="0" * 64)
        with t.assertRaisesRegex(ValueError, "expected identity"):
            run(expected_signer=other)
        with t.assertRaises(ValueError):
            parse_package("package: name='com.enaclee.enaverse' versionCode='5'\n" * 2)
        with t.assertRaises(ValueError):
            parse_signer(f"Signer #1 certificate SHA-256 digest: {signer}\nSigner #2 certificate SHA-256 digest: {other}\n")
    print("PASS: synthetic artifact identity, upgrade cases, digest/package/version/signer rejection")


def main():
    if sys.argv[1:] == ["--self-test"]:
        self_test()
        return 0
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--sdk-build-tools", required=True, type=Path)
    parser.add_argument("--expected-package", required=True, choices=PACKAGES)
    parser.add_argument("--expected-version", required=True, type=int)
    parser.add_argument("--ci-tested-apk-sha256", required=True)
    parser.add_argument("--expected-signer-sha256", required=True)
    parser.add_argument("--installed-reference", type=Path)
    args = parser.parse_args()
    try:
        report = check(args.apk, args.sdk_build_tools.resolve(strict=True), args.expected_package,
                       args.expected_version, args.ci_tested_apk_sha256, args.expected_signer_sha256,
                       args.installed_reference)
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        print(f"Artifact identity check failed: {error}", file=sys.stderr)
        return 2
    print(json.dumps(report, indent=2, sort_keys=True))
    return int(report["upgrade"].startswith("BLOCKED"))


if __name__ == "__main__":
    sys.exit(main())
