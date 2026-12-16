"""Shared CI plan, Gradle task selection and proof of completed PR checks."""
from __future__ import annotations

import json
import os
import re
import subprocess
import sys
from pathlib import Path

from release_utils import APP_ORDER, validate_unified_version

SCOPES = ("core", *APP_ORDER)
VERSION = re.compile(r"^(IGNG_APP_VERSION_(?:NAME|CODE))=([^\s]+)$", re.M)
RISK = re.compile(r"@(?:Serializable|SerialName|Keep|JsonClass)|kotlinx\.serialization|"
                  r"Class\.forName|::class\.java|java\.lang\.reflect|kotlin\.reflect|"
                  r"getDeclared(?:Field|Method|Constructor)|loadLibrary|@JavascriptInterface|"
                  r"ServiceLoader|BuildConfig\.DEBUG|external fun|Parcelable|@Parcelize")
DEVICE = ("reader", "creator")


def git(*args):
    return subprocess.check_output(["git", *args], text=True).rstrip("\n")


def api(path):
    repo = os.environ.get("GITHUB_REPOSITORY", "igng-dev/igng-app")
    return json.loads(subprocess.check_output(
        ["gh", "api", f"repos/{repo}/{path}"], text=True, timeout=20))


def version(text):
    pairs = VERSION.findall(text)
    if len(pairs) != 2 or len(dict(pairs)) != 2:
        raise ValueError("Expected exactly one canonical NAME and CODE in gradle.properties")
    props = dict(pairs)
    return validate_unified_version(props["IGNG_APP_VERSION_NAME"], props["IGNG_APP_VERSION_CODE"])


def check_published(code):
    tag = api("releases/latest")["tag_name"]
    if not re.fullmatch(r"v\d+\.\d+\.\d+", tag):
        raise ValueError(f"Unexpected stable tag {tag}")
    major, minor, patch = map(int, tag[1:].split("."))
    if code <= major * 10000 + minor * 100 + patch:
        raise ValueError(f"versionCode {code} must exceed latest stable {tag}")


def version_only(old, new, published=False):
    before, after = version(old), version(new)
    if before != after:
        if after[1] <= before[1]:
            raise ValueError("versionCode must increase")
        if published:
            check_published(after[1])
    return before != after and VERSION.sub(r"\1=", old) == VERSION.sub(r"\1=", new)


def modules():
    settings = Path("settings.gradle.kts").read_text()
    return sorted(set(re.findall(r'"(:(?:apps|core|features):[\w:-]+)"', settings)))


def module_path(module):
    return Path(module[1:].replace(":", "/"))


def unit_tasks(scopes):
    tasks = []
    for module in modules():
        parts = module.split(":")
        scope = "core" if parts[1] == "core" else parts[2]
        if scope in scopes and any((module_path(module) / "src" / source).is_dir()
                                   for source in ("test", "testDebug")):
            tasks.append(module + ":testDebugUnitTest")
    if scopes and not tasks:
        raise ValueError(f"No unit tests found in {scopes}")
    return tasks


def check_boundaries():
    for module in modules():
        root = module_path(module)
        source = (root / "build.gradle.kts").read_text()
        for other in re.findall(r'project\(\s*":(?:features|apps):(\w+)', source):
            if module.startswith(":core:") or other != module.split(":")[2]:
                raise ValueError(f"Cross-domain dependency in {module}: {other}")
        if module.startswith(":core:"):
            for path in [root / "build.gradle.kts", *(root / "src").rglob("*.kt")]:
                if re.search(r"net\.igng\.(bbs|mcstatus|ink)\b", path.read_text()):
                    raise ValueError(f"Domain reference in {path}")


def device_dependencies(feature):
    # Feature convention plugins also add :core:model and :core:designsystem.
    todo = [f":features:ink:{feature}", ":core:designsystem", ":core:model"]
    seen = set()
    while todo:
        module = todo.pop()
        if module in seen:
            continue
        seen.add(module)
        source = (module_path(module) / "build.gradle.kts").read_text()
        todo.extend(re.findall(r'project\(\s*"(:[\w:-]+)"', source))
    return {str(module_path(m)) for m in seen}


def plan(scopes=(), r8=(), reader="off", creator=False, apk=False, reason="selective"):
    jobs = [{"scope": s, "r8": s in r8 and s != "core",
             "apk": apk and s != "core"} for s in SCOPES if s in scopes]
    return dict(jobs=jobs, reader=reader, creator=creator, reason=reason)


def full(reason="full", apk=False):
    return plan(SCOPES, APP_ORDER, "full", True, apk, reason)


def classify(files, risky_sources=(), apk=False):
    scopes, release = set(), set()
    reader, creator = "off", False
    deps = {d: device_dependencies(d) for d in DEVICE}
    for path in files:
        if path.endswith(".md"):
            continue
        if path.startswith(("scripts/", ".github/workflows/", ".githooks/")):
            return full("delivery changes", apk)
        match = re.match(r"^(core/[^/]+|features/(bbs|mc|ink)/[^/]+|apps/(bbs|mc|ink))/", path)
        if not match:
            return full("build or unknown input", apk)
        module, feature, app = match.groups()
        affected = {app or feature} if app or feature else set(SCOPES)
        scopes.update(affected)
        if "/src/test/" in path or "/src/testDebug/" in path:
            continue
        risk = (path in risky_sources or path.endswith((".pro", ".gradle.kts", "AndroidManifest.xml"))
                or "/src/release/" in path or "/src/debug/" in path
                or module.endswith(("/model", "/data", "/network", "/auth", "/updater"))
                or re.search(r"dto|serializ|reflect|proguard|obfuscat|jni|webview", path, re.I)
                or not path.endswith((".kt", ".java", ".xml", ".png", ".webp", ".jpg")))
        if risk:
            release.update(affected)
        if module in deps["creator"]:
            creator = True
        if module in deps["reader"]:
            if ("/src/androidTest/" in path or path.endswith(".gradle.kts")
                    or re.search(r"gesture|curl|pagination|predictiveback|chapter|flip|navigation", path, re.I)
                    or (module == "features/ink/reader" and risk)):
                reader = "full"
            elif reader == "off":
                reader = "smoke"
    return plan(scopes, release, reader, creator, apk, "selective" if scopes else "metadata only")


def changes(base, *, worktree=False, published=False, apk=False):
    if not re.fullmatch("[a-f0-9]{40}", base or "") or set(base) == {"0"}:
        return full("unknown base", apk)
    try:
        refs = [base] if worktree else [base, "HEAD"]
        paths = set(git("diff", "--no-renames", "--name-only", "-z", *refs).split("\0")) - {""}
        if worktree:
            paths |= set(git("ls-files", "-o", "--exclude-standard", "-z").split("\0")) - {""}
        if "gradle.properties" in paths:
            old = git("show", base + ":gradle.properties")
            new = Path("gradle.properties").read_text().rstrip("\n")
            if version_only(old, new, published):
                paths.remove("gradle.properties")
        risky = set()
        if any(p.startswith(("scripts/", ".github/workflows/", ".githooks/")) and not p.endswith(".md")
               for p in paths):
            return full("delivery changes", apk)
        for path in paths:
            if path.endswith((".kt", ".java")):
                diff = git("diff", "--no-renames", "-U0", *refs, "--", path)
                if RISK.search(diff) or not diff:
                    risky.add(path)
        return classify(paths, risky, apk)
    except subprocess.CalledProcessError as error:
        if error.cmd[0] != "git":
            raise
        return full("unavailable git history", apk)


def proof(base, tree, scopes):
    return f"verified {base} {tree} {','.join(s for s in SCOPES if s in scopes) or 'none'}"


def verified_scopes(sha, base, tree):
    """Use only the successful CI for this merged PR head, original base and tested merge tree."""
    try:
        prs = api(f"commits/{sha}/pulls")
        pr, = [p for p in prs if p["merged_at"] and p["merge_commit_sha"] == sha
               and p["base"]["ref"] == "main" and p["base"]["sha"] == base]
        head = pr["head"]["sha"]
        runs = api(f"actions/workflows/ci.yml/runs?event=pull_request&head_sha={head}&per_page=10")
        for run in runs["workflow_runs"]:
            if run["head_sha"] != head or run["conclusion"] != "success":
                continue
            jobs = api(f"actions/runs/{run['id']}/jobs?filter=latest&per_page=100")["jobs"]
            for job in jobs:
                scopes = job["name"].split()[-1].split(",")
                if job["conclusion"] == "success" and job["name"] == proof(base, tree, scopes):
                    print(f"Matched {run['html_url']}", file=sys.stderr)
                    return set(scopes) & set(SCOPES)
    except (ValueError, KeyError, TypeError, IndexError, subprocess.SubprocessError) as error:
        print(f"Cannot confirm previous CI ({type(error).__name__}), running checks", file=sys.stderr)
    return None


def evidence():
    parents = git("show", "-s", "--format=%P", "HEAD").split()
    if len(parents) == 1:
        return verified_scopes(git("rev-parse", "HEAD"), parents[0], git("rev-parse", "HEAD^{tree}"))
    return None


def event_plan(event, payload):
    if event == "push":
        if git("show", "-s", "--format=%P", "HEAD") == payload.get("before") and evidence() is not None:
            return plan(reason="same tested merge tree")
        return full("unverified merge")
    if event == "pull_request":
        pr = payload["pull_request"]
        labels = {label["name"] for label in pr["labels"]}
        apk = "build-apk" in labels
        result = changes(pr["base"]["sha"], published=True, apk=apk)
        if "full-ci" in labels or (apk and not result["jobs"]):
            return full("requested", apk)
        return result
    if event == "schedule" or payload.get("inputs", {}).get("mode") == "devices":
        return plan(reader="full", creator=True, reason="device regression")
    return full("manual", payload.get("inputs", {}).get("apk") == "true")


def outputs(**values):
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        for key, value in values.items():
            text = value if isinstance(value, str) else json.dumps(value, separators=(",", ":"))
            print(f"{key}={text}", file=out)
            print(f"{key}={text}")


def main(command, *args):
    if command == "plan":
        payload = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
        result = event_plan(os.environ["GITHUB_EVENT_NAME"], payload)
        jobs = result["jobs"]
        base = payload.get("pull_request", {}).get("base", {}).get("sha", "")
        marker = proof(base, git("rev-parse", "HEAD^{tree}"), [j["scope"] for j in jobs])
        outputs(matrix={"include": jobs}, android=bool(jobs), marker=marker, reader=result["reader"],
                creator=result["creator"], devices=result["reader"] != "off" or result["creator"])
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as out:
            print("### CI plan\n\n    " + json.dumps(result, indent=2).replace("\n", "\n    "), file=out)
    elif command == "published":
        check_published(int(args[0]))
    elif command == "release-tests":
        covered = evidence() or set()
        tasks = unit_tasks(set(SCOPES) - covered)
        outputs(tests=" ".join(tasks) or "covered")
    elif command == "check":
        check_boundaries()
        version(Path("gradle.properties").read_text())
    elif command == "tasks":
        scope, r8, apk = args
        if scope not in SCOPES:
            raise ValueError(scope)
        tasks = unit_tasks([scope])
        if scope != "core":
            tasks.append(f":apps:{scope}:" + ("assembleDebug" if apk == "true" else "compileDebugKotlin"))
            if r8 == "true":
                tasks.append(f":apps:{scope}:assembleRelease")
        print(" ".join(tasks))
    else:
        raise ValueError(command)


if __name__ == "__main__":
    main(*sys.argv[1:])
