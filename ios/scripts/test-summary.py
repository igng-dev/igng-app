#!/usr/bin/env python3
"""Summarize and sanitize XCTest/Swift Testing logs for iOS CI evidence."""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

CASE_PASSED = re.compile(r"Test Case '.*?' passed")
CASE_FAILED = re.compile(r"Test Case '.*?' failed")
EXECUTED = re.compile(r"Executed (\d+) tests?, with (\d+) failures?")
SWIFT_RUN = re.compile(r"Test run with (\d+) tests? (?:in \d+ suites? )?(passed|failed)")
SWIFT_PASSED = re.compile(r"✔ Test (?!run with ).+? passed(?: after|$)", re.MULTILINE)
SWIFT_FAILED = re.compile(r"✘ Test (?!run with ).+? failed(?: after|$)", re.MULTILINE)
HOME_USER = re.compile(r"(/(?:Users|home)/)[^/\s]+/")


def parse_counts(text):
    case_passed = len(CASE_PASSED.findall(text))
    case_failed = len(CASE_FAILED.findall(text))
    executed_total = 0
    failures = max(case_failed, len(SWIFT_FAILED.findall(text)))
    for total, failed in EXECUTED.findall(text):
        executed_total = max(executed_total, int(total))
        failures = max(failures, int(failed))
    swift_total = 0
    for total, status in SWIFT_RUN.findall(text):
        swift_total = max(swift_total, int(total))
        if status == "failed":
            failures = max(failures, 1)
    swift_checks = len(SWIFT_PASSED.findall(text))
    # XCTest also prints a zero-test preamble for Swift Testing suites.
    # A final Swift total (including zero) overrides per-case output, which
    # can include multiple argument variants of one parameterized test.
    if not SWIFT_RUN.search(text):
        swift_total = swift_checks + len(SWIFT_FAILED.findall(text))
    tests = max(case_passed + case_failed, executed_total) + swift_total
    return tests, failures


def sanitize(text):
    home = str(Path.home())
    root = str(Path.cwd())
    text = text.replace(root, "$REPO")
    if home and home != "/":
        text = text.replace(home, "$HOME")
    text = HOME_USER.sub(r"\1<user>/", text)
    return text


def tail_sanitized(log_path, limit=400):
    lines = Path(log_path).read_text(encoding="utf-8", errors="replace").splitlines()
    return sanitize("\n".join(lines[-limit:])) + "\n"


def update_summary(output_dir, token, tests, failures):
    output_dir = Path(output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)
    summary_path = output_dir / "test-summary.json"
    summary = {}
    if summary_path.is_file():
        summary = json.loads(summary_path.read_text(encoding="utf-8"))
    summary[token] = {
        "tests": tests,
        "failures": failures,
        "status": "passed" if tests > 0 and failures == 0 else "failed",
    }
    summary_path.write_text(json.dumps(summary, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
                            encoding="utf-8")
    lines = [
        "# iOS Test Summary",
        "",
        "| Test group | Tests | Failures | Status |",
        "|---|---:|---:|---|",
    ]
    for name in sorted(summary):
        item = summary[name]
        lines.append(f"| `{name}` | {item['tests']} | {item['failures']} | {item['status']} |")
    (output_dir / "test-summary.md").write_text("\n".join(lines) + "\n", encoding="utf-8")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--log", required=True)
    parser.add_argument("--token", required=True)
    parser.add_argument("--output-dir", required=True)
    parser.add_argument("--exit-code", type=int, default=0)
    args = parser.parse_args(argv)
    text = Path(args.log).read_text(encoding="utf-8", errors="replace")
    tests, failures = parse_counts(text)
    if args.exit_code:
        failures = max(1, failures)
        print(f"{args.token}: process exited {args.exit_code}", file=sys.stderr)
    output_dir = Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)
    safe = re.sub(r"[^A-Za-z0-9._-]+", "_", args.token)
    (output_dir / f"{safe}.log").write_text(tail_sanitized(args.log), encoding="utf-8")
    update_summary(output_dir, args.token, tests, failures)
    if tests == 0:
        print(f"{args.token}: no tests executed", file=sys.stderr)
        return 1
    if failures:
        print(f"{args.token}: {failures} failure(s) across {tests} test(s)", file=sys.stderr)
        return 1
    print(f"{args.token}: {tests} test(s) passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
