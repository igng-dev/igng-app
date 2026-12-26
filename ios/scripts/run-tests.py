#!/usr/bin/env python3
"""Run iOS test groups with bounded lifetimes and validate their combined evidence."""
from __future__ import annotations

import json
import os
import runpy
import signal
import subprocess
import sys
import time
from pathlib import Path

summary = runpy.run_path(str(Path(__file__).with_name("test-summary.py")))


def stop_group(process):
    # The driver may exit before its compiler or test children.
    try:
        os.killpg(process.pid, signal.SIGTERM)
        end = time.monotonic() + 3
        while time.monotonic() < end:
            time.sleep(0.1)
            process.poll()
            try:
                os.killpg(process.pid, 0)
            except PermissionError:
                # Darwin can return EPERM for a group of exiting zombies.
                continue
        os.killpg(process.pid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    process.wait()


def run_group(command, cwd, token, scratch, deadline):
    log = scratch / "logs" / f"{token}.log"
    reports = scratch / "reports"
    start = time.monotonic()
    print(time.strftime("%FT%TZ", time.gmtime()), "start", token, flush=True)
    with log.open("w") as stream:
        process = subprocess.Popen(command, cwd=cwd, start_new_session=True,
                                   stdout=stream, stderr=subprocess.STDOUT)
        try:
            status = process.wait(timeout=max(1, deadline - start))
        except subprocess.TimeoutExpired:
            print(f"::error::{token} exceeded the test budget")
            status = 124
        finally:
            stop_group(process)
    result = summary["main"](["--log", str(log), "--token", token, "--output-dir", str(reports),
                              "--exit-code", str(status)])
    print(time.strftime("%FT%TZ", time.gmtime()), "end", token, f"{time.monotonic()-start:.1f}s")
    lines = (reports / log.name).read_text().splitlines()
    if status or result:
        print("\n".join(lines[-100:]), file=sys.stderr)
        raise SystemExit(status or result)
    for line in lines:
        if "Build complete!" in line or "Test run with " in line or "Testing took " in line:
            print(line)


def run_tests(tokens, scratch, budget):
    deadline = time.monotonic() + budget
    devices = set()
    try:
        for token in tokens:
            scheme, _, kind = token.partition("-")
            if token == "core" or kind == "package":
                package = "Core" if token == "core" else scheme
                command = ["swift", "test", "--package-path", f"ios/Packages/{package}",
                           "--scratch-path", str(scratch / package), "-j", "4"]
                run_group(command, ".", token, scratch, deadline)
                continue
            family = "IPAD" if kind == "iPad" else "IPHONE"
            udid = os.environ[f"IOS_{family}_UDID"]
            if not udid:
                raise ValueError(f"No simulator for {token}")
            devices.add(udid)
            package_test = kind == "UIKit"
            cwd = f"ios/Packages/{scheme}" if package_test else "."
            target = ["-scheme", f"IGNG{scheme}"] if package_test else [
                "-project", "ios/IGNG.xcodeproj", "-scheme", scheme]
            command = ["xcodebuild", *target, "-configuration", "Debug", "-derivedDataPath",
                       str(scratch / "Sim"), "-destination", f"platform=iOS Simulator,id={udid}",
                       "-jobs", "4", "-parallel-testing-enabled", "NO", "-showBuildTimingSummary",
                       "-resultBundlePath", str(scratch / f"{token}.xcresult"), "test"]
            run_group(command, cwd, token, scratch, deadline)
    finally:
        if os.environ.get("LEG") == "official":
            for udid in devices:
                subprocess.run(["xcrun", "simctl", "shutdown", udid], timeout=30, check=False)


def provenance():
    return {key: os.environ[key] for key in ("SOURCE_SHA", "TREE", "IOS_SDK", "IOS_TOOLCHAIN")}


def collect(paths, reports, tokens):
    combined = {}
    for path in paths:
        if json.loads((path.parent / "source.json").read_text()) != provenance():
            raise ValueError(f"Different source or toolchain in {path.parent.name}")
        for token, entry in json.loads(path.read_text()).items():
            if token not in tokens or token in combined:
                raise ValueError(f"Unexpected or duplicate group {token!r}")
            if entry["status"] != "passed" or entry["tests"] <= 0 or entry["failures"] != 0:
                raise ValueError(f"Invalid test result for {token}")
            combined[token] = entry
    if set(combined) != set(tokens):
        raise ValueError(f"Missing test groups: {sorted(set(tokens) - set(combined))}")
    for token, entry in combined.items():
        summary["update_summary"](reports, token, entry["tests"], entry["failures"])
    (reports / "tests.txt").write_text(",".join(tokens) + "\n")
    print((reports / "test-summary.md").read_text())


def interrupt(signum, frame):
    raise SystemExit(128 + signum)


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, interrupt)
    signal.signal(signal.SIGINT, interrupt)
    scratch = Path(os.environ["IOS_SCRATCH"])
    reports = scratch / "reports"
    tokens = os.environ["TESTS"].split(",")
    if sys.argv[1] == "collect":
        collect(Path(sys.argv[2]).glob("*/test-summary.json"), reports, tokens)
    else:
        run_tests(tokens, scratch, int(sys.argv[1]) * 60)
        (reports / "source.json").write_text(json.dumps(provenance()))
        if os.environ["LEG"] == "self-hosted":
            collect([reports / "test-summary.json"], reports, tokens)
