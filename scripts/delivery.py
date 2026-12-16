#!/usr/bin/env python3
"""Low-noise local delivery commands. Run from the repository root."""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

import bundle
import ci
from release_utils import validate_release_tag, validate_unified_version

ROOT = Path(__file__).resolve().parents[1]
REPO = "igng-dev/igng-app"


def gh(*args):
    return subprocess.check_output(["gh", *args, "--repo", REPO], text=True).strip()


def base():
    return ci.git("merge-base", "origin/main", "HEAD")


def check():
    subprocess.run(["bash", "scripts/check-fast.sh"], check=True)


def branch():
    name = ci.git("branch", "--show-current")
    if name in ("", "main", "_anchor"):
        raise ValueError("A task branch is required")
    return name


def bump(current, target):
    name, code = ci.version(current)
    if target in ("major", "minor", "patch"):
        values = list(map(int, name.split("-")[0].split(".")))
        index = ("major", "minor", "patch").index(target)
        values[index] += 1
        values[index + 1:] = [0] * (2 - index)
        target = ".".join(map(str, values))
    if not re.fullmatch(r"\d+\.\d+\.\d+", target):
        raise ValueError("Expected major, minor, patch or a stable version")
    major, minor, patch = map(int, target.split("."))
    new_code = major * 10000 + minor * 100 + patch
    validate_unified_version(target, str(new_code))
    if new_code <= code:
        raise ValueError("Version must increase")
    return ci.VERSION.sub(lambda m: m[1] + "=" + (target if m[1].endswith("NAME") else str(new_code)), current)


def create_pr(args):
    name = branch()
    ci.git("fetch", "origin", "--prune")
    if ci.git("status", "--porcelain") or base() != ci.git("rev-parse", "origin/main"):
        raise ValueError("Commit changes and integrate origin/main before creating a PR")
    files = ci.git("diff", "--name-only", "origin/main...HEAD").splitlines()
    if not files:
        raise ValueError("No changes to submit")
    subprocess.run(["bash", "scripts/check-fast.sh", "--all"], check=True)
    scopes = sorted({"/".join(f.split("/")[:2]) for f in files})
    title = args.title or ci.git("log", "-1", "--format=%s")
    body = (f"## 变更与原因\n{args.summary}\n\n## 影响范围\n{', '.join(scopes)}\n\n"
            "## 验证\n- 通过 bash scripts/check-fast.sh --all\n- Android 检查见本 PR 的 CI\n\n"
            f"## 风险和未完成项\n{args.risk}")
    ci.git("push", "-u", "origin", f"HEAD:refs/heads/{name}")
    url = gh("pr", "create", "--draft", "--base", "main", "--head", name, "--title", title, "--body", body)
    return {"pr": url}


def failure_kind(log):
    if re.search(r"AssertionError|FAILURES!!!|[1-9]\d* tests? failed|Process crashed|certificate|签名|fingerprint", log, re.I):
        return "test-or-verification"
    if re.search(r"Received status code (?:429|50[0234])|Temporary failure in name resolution|"
                 r"Error reading Zip content from a SeekableByteChannel|Could not GET .+Read timed out|"
                 r"The runner has lost communication", log, re.I):
        return "infrastructure"
    return "inspect"


def watch(run_id, retry):
    # gh handles polling in this process. Do not send live progress or raw logs to the caller.
    subprocess.run(["gh", "run", "watch", str(run_id), "-R", REPO, "--interval", "20", "--compact"],
                   stdout=subprocess.DEVNULL, check=True)
    run = ci.api(f"actions/runs/{run_id}")
    jobs = ci.api(f"actions/runs/{run_id}/jobs?filter=latest&per_page=100")["jobs"]
    failures = []
    seconds = 0
    for job in jobs:
        if job["started_at"] and job["completed_at"] and job["conclusion"] != "skipped":
            start, end = [dt.datetime.fromisoformat(job[k].replace("Z", "+00:00"))
                          for k in ("started_at", "completed_at")]
            seconds += int((end-start).total_seconds())
        if job["conclusion"] != "failure":
            continue
        steps = [s["name"] for s in job["steps"] if s["conclusion"] == "failure"]
        if job["name"].startswith("verified "):
            continue  # dependent summary, not the underlying cause
        log = subprocess.run(["gh", "run", "view", str(run_id), "--job", str(job["id"]),
                              "--log-failed", "-R", REPO], stdout=subprocess.PIPE,
                             text=True, errors="replace").stdout
        failures.append({"job": job["name"], "steps": steps, "category": failure_kind(log),
                         "url": job["html_url"]})
    if (retry and run["conclusion"] == "failure" and run["run_attempt"] == 1
            and run["name"] == "CI" and failures
            and all(f["category"] == "infrastructure" for f in failures)):
        gh("run", "rerun", str(run_id), "--failed")
        return watch(run_id, False)
    return {"status": run["conclusion"], "attempt": run["run_attempt"], "url": run["html_url"],
            "sha": run["head_sha"], "created": run["created_at"], "updated": run["updated_at"],
            "latest_job_seconds": seconds, "failures": failures}


def release(args):
    ci.git("fetch", "origin", "--prune")
    sha = ci.git("rev-parse", "origin/main")
    name, code = ci.version(ci.git("show", "origin/main:gradle.properties"))
    validate_release_tag(args.tag, name)
    if args.tag != f"v{name}":
        raise ValueError(f"Expected v{name} on origin/main")
    if not args.dry_run:
        ci.check_published(code)
    return {"tag": args.tag, "sha": sha, "dry_run": args.dry_run,
            "result": gh("workflow", "run", "release.yml", "--ref", "main",
                         "-f", f"tag={args.tag}", "-f", f"expected_sha={sha}",
                         "-f", f"dry_run={str(args.dry_run).lower()}")}


def verify(tag):
    if not re.fullmatch(r"v\d+\.\d+\.\d+(?:-[\w.-]+)?", tag):
        raise ValueError("Expected vX.Y.Z")
    ci.git("fetch", "origin", f"refs/tags/{tag}:refs/tags/{tag}")
    sha = ci.git("rev-parse", f"refs/tags/{tag}^{{commit}}")
    name, code = ci.version(ci.git("show", f"{sha}:gradle.properties"))
    validate_release_tag(tag, name)
    scratch = Path(os.environ.get("BUILD_SCRATCH_ROOT", Path.home() / ".build"))
    scratch.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=scratch) as dest:
        gh("release", "download", tag, "--dir", dest)
        bundle.validate(Path(dest), name, code, sha, tag)
    return {"verified": tag, "sha": sha, "apps": list(bundle.PACKAGES)}


def finish(number, cleanup):
    name = branch()
    pr = ci.api(f"pulls/{number}")
    ci.git("fetch", "origin", "--prune")
    if (not pr["merged_at"] or pr["head"]["sha"] != ci.git("rev-parse", "HEAD")
            or pr["head"]["ref"] != name or pr["base"]["ref"] != "main"):
        raise ValueError("Current task does not match the merged PR")
    ci.git("merge-base", "--is-ancestor", pr["merge_commit_sha"], "origin/main")
    if cleanup:
        slug = name.split("/", 1)[-1]
        wt = Path.home() / "dev" / ".wt" / "IGNG应用" / slug
        if not wt.is_dir() or wt.resolve() != ROOT or ci.git("status", "--porcelain"):
            raise ValueError("Cleanup requires the matching clean wt checkout")
        subprocess.run(["wt", "done", "IGNG应用", slug], cwd=Path.home(), check=True)
    return {"merged": pr["html_url"], "cleanup_requested": cleanup}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    subs = parser.add_subparsers(dest="command", required=True)
    subs.add_parser("plan", help="Preview CI for local changes against origin/main")
    subs.add_parser("check", help="Run local guards and script tests")
    subs.add_parser("version", help="Update the two stable version fields").add_argument("target")
    pr = subs.add_parser("pr", help="Push committed changes and create a draft")
    pr.add_argument("--title")
    pr.add_argument("--summary", required=True)
    pr.add_argument("--risk", required=True)
    wait = subs.add_parser("watch", help="Wait for a run and emit one summary")
    wait.add_argument("id", type=int)
    wait.add_argument("--retry-infra", action="store_true", help="Retry only failed CI jobs once")
    dispatch = subs.add_parser("release", help="Dispatch an explicitly authorized release of main")
    dispatch.add_argument("tag")
    dispatch.add_argument("--dry-run", action="store_true")
    subs.add_parser("verify", help="Download and check published assets").add_argument("tag")
    done = subs.add_parser("finish", help="Check a merged PR before optional wt cleanup")
    done.add_argument("number", type=int)
    done.add_argument("--cleanup", action="store_true")
    args = parser.parse_args()
    if Path.cwd().resolve() != ROOT:
        parser.error("Run from the checkout root")
    if args.command == "plan":
        result = ci.changes(base(), worktree=True)
    elif args.command == "check":
        check()
        return 0
    elif args.command == "version":
        branch()
        path = Path("gradle.properties")
        new = bump(path.read_text(), args.target)
        path.write_text(new)
        result = {"version": ci.version(new)}
    elif args.command == "pr":
        result = create_pr(args)
    elif args.command == "watch":
        result = watch(args.id, args.retry_infra)
    elif args.command == "release":
        result = release(args)
    elif args.command == "verify":
        result = verify(args.tag)
    else:
        result = finish(args.number, args.cleanup)
    print(json.dumps(result, ensure_ascii=False))
    return int(args.command == "watch" and result["status"] != "success")


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as exc:
        sys.exit(str(exc))
