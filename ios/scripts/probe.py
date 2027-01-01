#!/usr/bin/env python3
"""Probe the macOS Xcode/SDK/simulator environment before compiling or testing."""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import tempfile
import sys
from pathlib import Path

RETRYABLE_RE = re.compile(
    r"The runner has lost communication|lost communication with the server|"
    r"CoreSimulatorService|Unable to boot device|Failed to boot|"
    r"Unable to find a destination matching|No available simulator|No matching simulator|"
    r"Unable to locate|SDK .* (?:not found|cannot be located)|requires Xcode|"
    r"xcode-select: error|No Xcode|Xcode .* (?:not found|missing)|"
    r"runtime .* (?:not installed|not available|unavailable)|"
    r"iPhoneOS .* SDK|simctl.*(?:failed|error)|"
    r"Unable to (?:find|locate|load) (?:a )?(?:simulator|destination|SDK|runtime)",
    re.IGNORECASE,
)


def classify_probe_failure(text):
    if RETRYABLE_RE.search(text or ""):
        return "infra_retryable"
    return "hard"


def run(cmd, env=None):
    try:
        proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                              text=True, env=env, timeout=180)
        return proc.returncode, proc.stdout
    except (OSError, subprocess.TimeoutExpired) as exc:
        return 1, str(exc)


def parse_runtime_version(identifier):
    match = re.search(r"iOS-(\d+)-(\d+)$", identifier or "")
    if not match:
        return None
    return int(match.group(1)), int(match.group(2))


def simulator_for_runner(candidates, family, runner_name):
    # Matrix limits only apply within one run. Concurrent PRs share CoreSimulator
    # on PVE1, and each shard shuts down its own devices. Reserve the first pair
    # for workflows using the default destinations.
    match = re.fullmatch(r"pve1-macos-igng-([1-9][0-9]*)", runner_name)
    index = int(match.group(1)) if match else 0
    devices = [(version, device["udid"]) for version, _, device in candidates
               if family in device.get("name", "")]
    if not devices:
        return None, ""
    if index:
        devices = [entry for entry in devices if entry[0] == devices[0][0]]
    return devices[index] if index < len(devices) else (None, "")


def select_developer_dir():
    candidates = []
    if os.environ.get("DEVELOPER_DIR"):
        candidates.append(os.environ["DEVELOPER_DIR"])
    candidates.append("/Applications/Xcode.app/Contents/Developer")
    rc, out = run(["xcode-select", "-p"])
    if rc == 0 and out.strip():
        candidates.append(out.strip())
    seen = set()
    out = ""
    for candidate in candidates:
        if not candidate or candidate in seen or not Path(candidate).is_dir():
            continue
        seen.add(candidate)
        env = os.environ.copy()
        env["DEVELOPER_DIR"] = candidate
        rc, out = run(["xcodebuild", "-version"], env=env)
        if rc == 0 and "Xcode" in out:
            return candidate, out, env
    return None, out, None


def write_result(path, payload):
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    Path(path).write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n",
                          encoding="utf-8")


def fail(path, status, reason):
    write_result(path, {"status": status, "reason": reason})
    if status == "infra_retryable":
        print(f"IOS_INFRA_RETRYABLE: {reason}")
    else:
        print(f"IOS_PROBE_HARD_FAILURE: {reason}", file=sys.stderr)
    raise SystemExit(1)


def probe(out_path, families):
    developer_dir, version_output, env = select_developer_dir()
    if not developer_dir:
        status = classify_probe_failure(version_output)
        fail(out_path, status, f"Xcode unavailable: {version_output.strip()[:300]}")

    match = re.search(r"Xcode\s+(\d+(?:\.\d+)?)", version_output)
    if not match:
        fail(out_path, "hard", f"Unrecognized xcodebuild version output: {version_output.strip()[:300]}")
    toolchain = f"xcode-{match.group(1)}"

    rc, out = run(["xcrun", "--sdk", "iphoneos", "--show-sdk-version"], env=env)
    if rc != 0 or not re.fullmatch(r"\d+(?:\.\d+)*", out.strip()):
        status = classify_probe_failure(out) if rc != 0 else "infra_retryable"
        fail(out_path, status, f"iPhoneOS SDK unavailable: {out.strip()[:300]}")
    sdk = f"iphoneos-{out.strip()}"

    rc, out = run(["xcrun", "--sdk", "iphoneos", "--show-sdk-path"], env=env)
    if rc != 0 or not Path(out.strip()).is_dir():
        status = classify_probe_failure(out) if rc != 0 else "infra_retryable"
        fail(out_path, status, f"iPhoneOS SDK path unavailable: {out.strip()[:300]}")

    iphone_udid = ""
    ipad_udid = ""
    simulator_runtime = ""
    if families:
        rc, out = run(["xcrun", "simctl", "list", "devices", "available", "--json"], env=env)
        if rc != 0:
            fail(out_path, classify_probe_failure(out), f"simctl devices unavailable: {out.strip()[:300]}")
        try:
            data = json.loads(out)
        except ValueError:
            fail(out_path, "infra_retryable", "simctl devices returned invalid JSON")
        candidates = []
        for runtime_id, devices in (data.get("devices") or {}).items():
            version = parse_runtime_version(runtime_id)
            if version is None or version < (17, 4):
                continue
            for device in devices or []:
                if not device.get("isAvailable", True):
                    continue
                if not device.get("udid"):
                    continue
                candidates.append((version, runtime_id, device))
        candidates.sort(key=lambda item: item[0], reverse=True)
        runner_name = os.environ.get("RUNNER_NAME", "")
        phone_version, iphone_udid = simulator_for_runner(candidates, "iPhone", runner_name)
        pad_version, ipad_udid = simulator_for_runner(candidates, "iPad", runner_name)
        version = phone_version or pad_version
        if version:
            simulator_runtime = f"iOS-{version[0]}.{version[1]}"
        if "iPhone" in families and not iphone_udid:
            fail(out_path, "infra_retryable", "No available iPhone simulator runtime")
        if "iPad" in families and not ipad_udid:
            fail(out_path, "infra_retryable", "No available iPad simulator runtime")

    rc, out = run(["xcodebuild", "-project", "ios/IGNG.xcodeproj", "-scheme", "BBS",
                   "-showdestinations"], env=env)
    if rc != 0:
        fail(out_path, classify_probe_failure(out), f"Xcode destinations unavailable: {out.strip()[:300]}")
    if families:
        if "platform:iOS Simulator" not in out:
            fail(out_path, "infra_retryable", "No iOS Simulator destination available")
        wanted = [udid for family, udid in (("iPhone", iphone_udid), ("iPad", ipad_udid))
                  if family in families]
        if any(udid not in out for udid in wanted):
            fail(out_path, "infra_retryable", "Probed simulator UDID not in available destinations")

    rc, out = run(["xcodebuild", "-project", "ios/IGNG.xcodeproj", "-scheme", "BBS",
                   "-showBuildSettings", "-sdk", "iphoneos"], env=env)
    if rc != 0 or "SDKROOT = iphoneos" not in out:
        fail(out_path, classify_probe_failure(out), f"Xcode build settings probe failed: {out.strip()[:300]}")

    write_result(out_path, {
        "status": "ok",
        "developer_dir": developer_dir,
        "toolchain": toolchain,
        "sdk": sdk,
        "simulator_runtime": simulator_runtime,
        "iphone_udid": iphone_udid,
        "ipad_udid": ipad_udid,
        "families": families,
    })
    print(f"iOS probe ok: {toolchain} {sdk} {simulator_runtime or 'no simulator tests'}")


def prepare_ci(out_path, families):
    root = Path.home() / ".build" / "igng-app"
    root.mkdir(parents=True, exist_ok=True)
    if os.environ["LEG"] == "self-hosted" and shutil.disk_usage(root).free < 20 * 1024**3:
        raise SystemExit("Self-hosted macOS free disk below 20 GiB")
    scratch = Path(tempfile.mkdtemp(prefix=os.environ["GITHUB_RUN_ID"] + "-", dir=root))
    (scratch / "logs").mkdir()
    reports = scratch / "reports"
    reports.mkdir()
    Path(out_path).unlink(missing_ok=True)
    try:
        probe(out_path, families)
    except SystemExit:
        if not Path(out_path).is_file() or json.loads(Path(out_path).read_text())["status"] != "infra_retryable":
            raise
    data = json.loads(Path(out_path).read_text())
    shards = Path(os.environ["RUNNER_TEMP"]) / "ios-shards"
    retryable = data["status"] == "infra_retryable" or any(shards.glob("*/infra-retryable"))
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        print(f"dir={scratch}", file=out)
        print(f"ok={str(not retryable).lower()}", file=out)
        print(f"retryable={str(retryable).lower()}", file=out)
    if retryable:
        (reports / "infra-retryable").touch()
        return
    with open(os.environ["GITHUB_ENV"], "a") as env:
        print(f"IOS_SCRATCH={scratch}", file=env)
        print("DEVELOPER_DIR=" + data["developer_dir"], file=env)
        for key in ("sdk", "toolchain", "iphone_udid", "ipad_udid", "simulator_runtime"):
            print(f"IOS_{key.upper()}={data[key]}", file=env)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ci", action="store_true")
    parser.add_argument("--out", required=True)
    parser.add_argument("--families", default="")
    args = parser.parse_args()
    families_list = [item for item in re.split(r"[,\s]+", args.families.strip()) if item]
    if args.ci:
        prepare_ci(args.out, families_list)
    else:
        probe(args.out, families_list)
