#!/usr/bin/env python3
"""Stage verified unsigned IPAs and write machine-readable provenance evidence."""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import shutil
import sys
from pathlib import Path

IOS_SCHEMES = {"bbs": "BBS", "mc": "MC", "ink": "Ink"}
BUNDLES = {"bbs": "net.igng.bbs", "mc": "net.igng.mcstatus", "ink": "net.igng.ink"}


def canonical_schemes(text):
    parts = [part for part in re.split(r"[,\s]+", text.strip()) if part]
    unknown = [part for part in parts if part not in set(IOS_SCHEMES.values())]
    if unknown or not parts:
        raise ValueError(f"Invalid iOS schemes: {text!r}")
    return [scheme for scheme in IOS_SCHEMES.values() if scheme in set(parts)]


def build_evidence(*, ipa_dir, out_dir, source_sha, tree, version, build, mode,
                   schemes_text, tests, sdk, toolchain, policy, reports_dir=None):
    if not re.fullmatch(r"[0-9a-f]{40}", source_sha or ""):
        raise ValueError(f"Invalid source SHA {source_sha!r}")
    if not re.fullmatch(r"[0-9a-f]{40}", tree or ""):
        raise ValueError(f"Invalid source tree {tree!r}")
    if mode not in ("verify", "regression", "package"):
        raise ValueError(f"Invalid iOS mode {mode!r}")
    version_match = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)", version or "")
    build_match = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)", build or "")
    if not version_match or not build_match:
        raise ValueError(f"Invalid planned version/build {version!r}/{build!r}")
    major, minor, patch = (int(value) for value in version_match.groups())
    expected_build = f"{major * 100 + minor}.{patch}.1"
    if build != expected_build:
        raise ValueError(f"Build {build!r} does not match version {version!r} ({expected_build})")
    if not re.fullmatch(r"[0-9a-f]{64}", policy or ""):
        raise ValueError("Invalid iOS check policy digest")
    for field, value in (("sdk", sdk), ("toolchain", toolchain)):
        if not re.fullmatch(r"[A-Za-z0-9._:+/-]+", value or ""):
            raise ValueError(f"Invalid iOS {field} {value!r}")
    if not (tests or "").strip():
        raise ValueError("Missing iOS test coverage evidence")
    schemes = canonical_schemes(schemes_text)
    keys = [key for key, scheme in IOS_SCHEMES.items() if scheme in schemes]
    expected = {key: f"{key}-ios-v{version}.ipa" for key in keys}
    ipa_path = Path(ipa_dir)
    actual = {path.name for path in ipa_path.glob("*.ipa")}
    if actual != set(expected.values()):
        raise ValueError(
            f"IPA set mismatch: expected {sorted(expected.values())}, found {sorted(actual)}"
        )
    output = Path(out_dir)
    if output.exists():
        shutil.rmtree(output)
    output.mkdir(parents=True)
    apps = {}
    for key, filename in expected.items():
        source = ipa_path / filename
        destination = output / filename
        shutil.copy2(source, destination)
        data = destination.read_bytes()
        digest = hashlib.sha256(data).hexdigest()
        apps[key] = {
            "scheme": IOS_SCHEMES[key],
            "bundle_id": BUNDLES[key],
            "asset_name": filename,
            "version": version,
            "build": build,
            "size_bytes": len(data),
            "sha256": digest,
            "unsigned": True,
        }
    evidence = {
        "schema_version": 1,
        "source_sha": source_sha,
        "tree": tree,
        "version_name": version,
        "build": build,
        "mode": mode,
        "tests": tests.strip(),
        "sdk": sdk,
        "toolchain": toolchain,
        "policy": policy,
        "schemes": schemes,
        "apps": apps,
    }
    (output / "ios-evidence.json").write_text(
        json.dumps(evidence, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    if reports_dir and Path(reports_dir).is_dir():
        shutil.copytree(reports_dir, output / "reports", dirs_exist_ok=True)
    return evidence


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ipa-dir", required=True)
    parser.add_argument("--out-dir", required=True)
    parser.add_argument("--source-sha", required=True)
    parser.add_argument("--tree", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--build", required=True)
    parser.add_argument("--mode", required=True)
    parser.add_argument("--schemes", required=True)
    parser.add_argument("--tests", required=True)
    parser.add_argument("--sdk", required=True)
    parser.add_argument("--toolchain", required=True)
    parser.add_argument("--policy", required=True)
    parser.add_argument("--reports-dir", default="")
    args = parser.parse_args(argv)
    evidence = build_evidence(
        ipa_dir=args.ipa_dir,
        out_dir=args.out_dir,
        source_sha=args.source_sha,
        tree=args.tree,
        version=args.version,
        build=args.build,
        mode=args.mode,
        schemes_text=args.schemes,
        tests=args.tests,
        sdk=args.sdk,
        toolchain=args.toolchain,
        policy=args.policy,
        reports_dir=args.reports_dir or None,
    )
    print(json.dumps(evidence, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError) as exc:
        print(f"write-evidence FAILED: {exc}", file=sys.stderr)
        raise SystemExit(1)
