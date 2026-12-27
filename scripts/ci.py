"""Shared CI plan, Gradle task selection and proof of completed PR checks."""
from __future__ import annotations

import datetime as dt
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

from release_utils import APP_ORDER, ios_version_build, validate_unified_version

SCOPES = ("core", *APP_ORDER)
IOS_SCHEMES = ("BBS", "MC", "Ink")
IOS_MODES = ("verify", "regression", "package")
VERSION = re.compile(r"^(IGNG_APP_VERSION_(?:NAME|CODE))=([^\s]+)$", re.M)
RISK = re.compile(r"@(?:Serializable|SerialName|Keep|JsonClass)|kotlinx\.serialization|"
                  r"Class\.forName|::class\.java|java\.lang\.reflect|kotlin\.reflect|"
                  r"getDeclared(?:Field|Method|Constructor)|loadLibrary|@JavascriptInterface|"
                  r"ServiceLoader|BuildConfig\.DEBUG|external fun|Parcelable|@Parcelize")
DEVICE = ("reader", "creator")

IOS_ONLY_WORKFLOWS = {".github/workflows/ios.yml"}
CROSS_PLATFORM_FILES = {
    "gradle.properties",
    "core/designsystem/src/main/java/net/igng/core/designsystem/IgngTheme.kt",
    "core/designsystem/src/main/java/net/igng/core/designsystem/IgngMotion.kt",
}
ANDROID_BUILD_PREFIXES = ("build-logic/", "gradle/")
ANDROID_BUILD_FILES = {"build.gradle.kts", "settings.gradle.kts", "gradlew", "gradlew.bat"}
IOS_POLICY_PATHS = (
    ".github/workflows/ios.yml",
    "ios/scripts/build-unsigned-ipa.sh",
    "ios/scripts/check-boundaries.py",
    "ios/scripts/probe.py",
    "ios/scripts/run-tests.py",
    "ios/scripts/sync-design.py",
    "ios/scripts/test-summary.py",
    "ios/scripts/verify-ipa.py",
    "ios/scripts/write-evidence.py",
)
IOS_PROOF_VERSION = 1
IOS_PROOF_KEYS = ("tree", "schemes", "tests", "sdk", "toolchain", "policy")
IOS_LABELS = ("full-ci", "build-apk")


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


def normalise_schemes(schemes):
    if isinstance(schemes, str):
        parts = [part for part in re.split(r"[,\s]+", schemes.strip()) if part]
    else:
        parts = [str(part) for part in schemes]
    unknown = [part for part in parts if part not in IOS_SCHEMES]
    if unknown:
        raise ValueError(f"Invalid iOS scheme(s): {', '.join(unknown)}")
    return [scheme for scheme in IOS_SCHEMES if scheme in set(parts)]


def ios_schemes_for_path(path):
    if path in IOS_ONLY_WORKFLOWS:
        return set(IOS_SCHEMES)
    if not path.startswith("ios/"):
        return set()
    match = re.match(r"^ios/(?:Apps|Packages)/(BBS|MC|Ink)(?:/|$)", path)
    if match:
        return {match.group(1)}
    return set(IOS_SCHEMES)


def ios_schemes_for_paths(paths):
    schemes = set()
    for path in paths:
        if path.endswith(".md"):
            continue
        schemes.update(ios_schemes_for_path(path))
    return schemes


def requires_sync_design(paths):
    """Whether the raw change set needs the generated iOS design/version check."""
    for path in paths:
        if path in CROSS_PLATFORM_FILES or path in IOS_ONLY_WORKFLOWS:
            return True
        if path.startswith("ios/"):
            return True
        if path.endswith(("/IgngTheme.kt", "/IgngMotion.kt")):
            return True
    return False


def plan(scopes=(), r8=(), reader="off", creator=False, apk=False, reason="selective",
         schemes=(), ios_mode="verify"):
    jobs = [{"scope": s, "r8": s in r8 and s != "core",
             "apk": apk and s != "core"} for s in SCOPES if s in scopes]
    return dict(jobs=jobs, schemes=normalise_schemes(schemes), ios_mode=ios_mode,
                reader=reader, creator=creator, reason=reason)


def full(reason="full", apk=False):
    return plan(SCOPES, APP_ORDER, "full", True, apk, reason, IOS_SCHEMES, "regression")


def classify(files, risky_sources=(), apk=False):
    paths = [path for path in files if not path.endswith(".md")]
    if not paths:
        return plan(reason="metadata only")

    schemes = set()
    android_paths = []
    for path in paths:
        if path in IOS_ONLY_WORKFLOWS:
            schemes.update(IOS_SCHEMES)
            continue
        if path.startswith("ios/"):
            schemes.update(ios_schemes_for_path(path))
            continue
        if path in CROSS_PLATFORM_FILES:
            schemes.update(IOS_SCHEMES)
            android_paths.append(path)
            continue
        android_paths.append(path)

    if any(path.startswith(("scripts/", ".github/workflows/", ".githooks/"))
           for path in android_paths):
        return full("delivery changes", apk)

    # Known Gradle/Android-only build inputs stay on Android unless mixed with
    # iOS or cross-platform changes. Unknown shared inputs select both.
    if any(path in ANDROID_BUILD_FILES or path.startswith(ANDROID_BUILD_PREFIXES)
           for path in android_paths):
        ios_mode = "regression" if set(schemes) == set(IOS_SCHEMES) else "verify"
        return plan(SCOPES, APP_ORDER, "full", True, apk, "build or unknown input",
                    schemes, ios_mode)

    scopes, release = set(), set()
    reader, creator = "off", False
    deps = {d: device_dependencies(d) for d in DEVICE}
    for path in android_paths:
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
    reason = "selective" if (scopes or schemes) else "metadata only"
    return plan(scopes, release, reader, creator, apk, reason, schemes, "verify")


def changed_paths(base, *, worktree=False):
    """Return raw changed paths (before version-only stripping), or None on missing history."""
    if not re.fullmatch("[a-f0-9]{40}", base or "") or set(base) == {"0"}:
        return None
    try:
        refs = [base] if worktree else [base, "HEAD"]
        paths = set(git("diff", "--no-renames", "--name-only", "-z", *refs).split("\0")) - {""}
        if worktree:
            paths |= set(git("ls-files", "-o", "--exclude-standard", "-z").split("\0")) - {""}
        return paths
    except subprocess.CalledProcessError as error:
        if error.cmd[0] != "git":
            raise
        return None


def changes(base, *, worktree=False, published=False, apk=False):
    paths = changed_paths(base, worktree=worktree)
    if paths is None:
        reason = ("unknown base" if not re.fullmatch("[a-f0-9]{40}", base or "")
                  or set(base or "") == {"0"} else "unavailable git history")
        return full(reason, apk)
    try:
        if "gradle.properties" in paths:
            old = git("show", base + ":gradle.properties")
            new = Path("gradle.properties").read_text().rstrip("\n")
            if version_only(old, new, published):
                paths.remove("gradle.properties")
        risky = set()
        if any(p.startswith(("scripts/", ".github/workflows/", ".githooks/")) and not p.endswith(".md")
               and p not in IOS_ONLY_WORKFLOWS for p in paths):
            return full("delivery changes", apk)
        refs = [base] if worktree else [base, "HEAD"]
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


def is_ignored_label_event(event, payload):
    if event != "pull_request":
        return False
    action = payload.get("action")
    if action not in ("labeled", "unlabeled"):
        return False
    label = (payload.get("label") or {}).get("name")
    return label not in IOS_LABELS


# ---------------------------------------------------------------------------
# iOS proof helpers
# ---------------------------------------------------------------------------


def ios_check_policy_digest(root="."):
    base = Path(root)
    digest = hashlib.sha256()
    for rel in IOS_POLICY_PATHS:
        path = base / rel
        data = path.read_bytes() if path.is_file() else b"<missing>"
        digest.update(rel.encode("utf-8") + b"\0" + hashlib.sha256(data).digest())
    return digest.hexdigest()


def _token(value, field):
    value = str(value or "").strip()
    if not re.fullmatch(r"[A-Za-z0-9._:+/-]+", value):
        raise ValueError(f"Invalid iOS proof {field}: {value!r}")
    return value


def _canonical_token_list(values, field):
    if isinstance(values, str):
        parts = [part for part in re.split(r"[,\s]+", values.strip()) if part]
    else:
        parts = [str(part) for part in values]
    parts = sorted(set(parts))
    if not parts:
        return "none"
    for part in parts:
        if not re.fullmatch(r"[A-Za-z0-9._:+/-]+", part):
            raise ValueError(f"Invalid iOS proof {field}: {part!r}")
    return ",".join(parts)


def ios_proof(tree, schemes, tests, sdk, toolchain, policy=None):
    if not re.fullmatch(r"[0-9a-f]{40}", tree or ""):
        raise ValueError(f"Invalid iOS proof tree: {tree!r}")
    scheme_list = normalise_schemes(schemes)
    scheme_text = ",".join(scheme_list) if scheme_list else "none"
    tests_text = _canonical_token_list(tests, "tests")
    if tests_text == "none":
        raise ValueError("iOS proof requires test coverage")
    sdk_text = _token(sdk, "sdk")
    toolchain_text = _token(toolchain, "toolchain")
    policy_digest = policy or ios_check_policy_digest()
    if not re.fullmatch(r"[0-9a-f]{64}", str(policy_digest)):
        raise ValueError("Invalid iOS check policy digest")
    return (
        f"ios-verified v{IOS_PROOF_VERSION} tree={tree} schemes={scheme_text} "
        f"tests={tests_text} sdk={sdk_text} toolchain={toolchain_text} policy={policy_digest}"
    )


def parse_ios_proof(text):
    if not isinstance(text, str):
        return None
    parts = text.strip().split()
    if len(parts) != 2 + len(IOS_PROOF_KEYS) or parts[0] != "ios-verified":
        return None
    match = re.fullmatch(r"v(\d+)", parts[1])
    if not match or int(match.group(1)) != IOS_PROOF_VERSION:
        return None
    fields = {}
    for part in parts[2:]:
        if "=" not in part:
            return None
        key, value = part.split("=", 1)
        if key not in IOS_PROOF_KEYS or key in fields:
            return None
        fields[key] = value
    if set(fields) != set(IOS_PROOF_KEYS):
        return None
    if not re.fullmatch(r"[0-9a-f]{40}", fields["tree"]):
        return None
    if not re.fullmatch(r"[0-9a-f]{64}", fields["policy"]):
        return None
    try:
        sdk = _token(fields["sdk"], "sdk")
        toolchain = _token(fields["toolchain"], "toolchain")
    except ValueError:
        return None
    if fields["schemes"] == "none":
        schemes = []
    else:
        try:
            schemes = normalise_schemes(fields["schemes"])
        except ValueError:
            return None
        if ",".join(schemes) != fields["schemes"]:
            return None
    if fields["tests"] == "none":
        return None
    tests = _canonical_token_list(fields["tests"], "tests")
    if tests != fields["tests"]:
        return None
    return {
        "version": IOS_PROOF_VERSION,
        "tree": fields["tree"],
        "schemes": schemes,
        "tests": tests,
        "sdk": sdk,
        "toolchain": toolchain,
        "policy": fields["policy"],
        "raw": text.strip(),
    }


def ios_proof_satisfies(proof, tree, schemes=(), tests=None, policy=None,
                        sdk=None, toolchain=None):
    if not proof or proof.get("tree") != tree:
        return False
    required_schemes = set(normalise_schemes(schemes))
    if not required_schemes <= set(proof.get("schemes", [])):
        return False
    if tests is not None:
        if isinstance(tests, str):
            required_tests = set(_canonical_token_list(tests, "tests").split(","))
        else:
            required_tests = set(tests)
        if not required_tests <= set((proof.get("tests") or "").split(",")):
            return False
    if policy is not None and proof.get("policy") != policy:
        return False
    if sdk is not None and proof.get("sdk") != sdk:
        return False
    if toolchain is not None and proof.get("toolchain") != toolchain:
        return False
    return True


def verified_ios_proof(sha, base, tree, schemes=IOS_SCHEMES, tests=None, policy=None):
    """Find a successful PR CI job carrying a matching versioned iOS proof."""
    expected_policy = policy if policy is not None else ios_check_policy_digest()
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
                if job["conclusion"] != "success":
                    continue
                proof_value = parse_ios_proof(job.get("name", ""))
                if proof_value and ios_proof_satisfies(
                        proof_value, tree, schemes, tests, expected_policy):
                    print(f"Matched iOS proof {run['html_url']}", file=sys.stderr)
                    return proof_value
    except (ValueError, KeyError, TypeError, IndexError, subprocess.SubprocessError) as error:
        print(f"Cannot confirm previous iOS proof ({type(error).__name__}), running tests",
              file=sys.stderr)
    return None


# ---------------------------------------------------------------------------
# Gate, iOS preflight/gate and release helpers
# ---------------------------------------------------------------------------


def ios_test_tokens(mode, schemes):
    if mode not in IOS_MODES:
        raise ValueError(f"Invalid iOS mode {mode!r}")
    scheme_list = normalise_schemes(schemes)
    if not scheme_list:
        raise ValueError("At least one iOS scheme is required")
    if mode == "package":
        return ["package"]
    if mode == "regression":
        families = ("iPhone", "iPad")
    else:
        families = ("iPhone", "iPad") if set(scheme_list) == set(IOS_SCHEMES) else ("iPhone",)
    tokens = ["core", "Core-UIKit", *(f"{scheme}-package" for scheme in scheme_list)]
    for scheme in scheme_list:
        for family in families:
            tokens.append(f"{scheme}-{family}")
        tokens.append(f"{scheme}-UIKit")
    return tokens


def ios_test_shards(tokens):
    # Share a runner for the short host builds. Keep Ink's cold build and
    # simulator workload independent and start them early on constrained pools.
    groups = {}
    for token in tokens:
        if token in ("core", "Core-UIKit", "BBS-package", "MC-package"):
            name = "packages"
        elif token == "Ink-package":
            name = token
        else:
            name = token.partition("-")[0]
        groups.setdefault(name, []).append(token)
    return [{"name": name, "tests": ",".join(groups[name])}
            for name in sorted(groups, key=lambda group: not group.startswith("Ink"))]


def ios_test_families(mode, schemes):
    scheme_list = normalise_schemes(schemes)
    if mode == "package":
        return ""
    if mode == "regression" or set(scheme_list) == set(IOS_SCHEMES):
        return "iPhone,iPad"
    return "iPhone"


def parse_ios_xcconfig(text):
    values = {}
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("//") or line.startswith("#"):
            continue
        if "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip()
    try:
        version_name = values["MARKETING_VERSION"]
        sequence = values["IOS_BUILD_SEQUENCE"]
        project_version = values["CURRENT_PROJECT_VERSION"]
    except KeyError as error:
        raise ValueError(f"Missing {error.args[0]} in ios/Config/Version.xcconfig") from error
    project_version = project_version.replace("$(IOS_BUILD_SEQUENCE)", sequence)
    if "$(" in project_version or "$(" in version_name:
        raise ValueError("Unresolved variable in ios/Config/Version.xcconfig")
    return version_name, project_version


def compute_trusted_source(event, ref, reachable_from_main):
    if event in ("pull_request", "pull_request_target") or str(ref).startswith("refs/pull/"):
        return False
    if event == "push":
        if ref == "refs/heads/main":
            return bool(reachable_from_main)
        if re.fullmatch(r"refs/tags/v.*", str(ref or "")):
            return bool(reachable_from_main)
        return False
    if event in ("workflow_dispatch", "schedule"):
        return ref == "refs/heads/main" and bool(reachable_from_main)
    return False


def validate_ios_plan(*, mode, schemes_text, version_input, build_input, tested_tree,
                      tree, gradle_text, xcconfig_text, event, ref,
                      reachable_from_main, force_var, fallback_var, policy=None):
    mode = (mode or "").strip()
    if mode not in IOS_MODES:
        raise ValueError(f"Invalid iOS mode {mode!r}; expected one of {', '.join(IOS_MODES)}")
    schemes = normalise_schemes(schemes_text)
    if not schemes:
        raise ValueError("At least one iOS scheme is required")
    if mode in ("regression", "package") and set(schemes) != set(IOS_SCHEMES):
        raise ValueError(f"iOS {mode} mode requires all schemes: {','.join(IOS_SCHEMES)}")
    gradle_version, gradle_code = version(gradle_text)
    expected_version, expected_build = ios_version_build(gradle_version, gradle_code)
    xcconfig_version, xcconfig_build = parse_ios_xcconfig(xcconfig_text)
    if (xcconfig_version, xcconfig_build) != (expected_version, expected_build):
        raise ValueError("Stale ios/Config/Version.xcconfig; run python3 ios/scripts/sync-design.py")
    if version_input != expected_version:
        raise ValueError(f"iOS version input {version_input!r} != planned {expected_version!r}")
    if build_input != expected_build:
        raise ValueError(f"iOS build input {build_input!r} != planned {expected_build!r}")
    if not re.fullmatch(r"[0-9a-f]{40}", tree or ""):
        raise ValueError(f"Invalid checked-out tree {tree!r}")
    tested = (tested_tree or "").strip()
    if tested and not re.fullmatch(r"[0-9a-f]{40}", tested):
        raise ValueError(f"Invalid tested_tree {tested_tree!r}")
    if mode == "package":
        if not tested or tested != tree:
            raise ValueError("Package mode requires tested_tree equal to the checked-out tree")
    elif tested and tested != tree:
        raise ValueError("tested_tree does not match the checked-out tree")
    trusted = compute_trusted_source(event, ref, reachable_from_main)
    force = trusted and str(force_var).strip() == "true"
    fallback_enabled = str(fallback_var).strip() == "true"
    eligible = trusted and fallback_enabled
    if force and not eligible:
        raise ValueError(
            "FORCE_SELF_HOSTED_IOS requires a trusted main/tag source and IOS_FALLBACK_ENABLED=true"
        )
    return {
        "plan_ok": "true",
        "trusted": "true" if trusted else "false",
        "force": "true" if force else "false",
        "fallback_enabled": "true" if fallback_enabled else "false",
        "eligible": "true" if eligible else "false",
        "run_official": "false" if force else "true",
        "mode": mode,
        "schemes": ",".join(schemes),
        "tests": ",".join(ios_test_tokens(mode, schemes)),
        "families": ios_test_families(mode, schemes),
        "tree": tree,
        "policy": policy or ios_check_policy_digest(),
    }


def evaluate_gate(*, detect_result="success", planned=None, results=None,
                  ios_gate_result=None):
    planned = planned or {}
    results = results or {}
    problems = []
    if detect_result != "success":
        problems.append(f"detect result is {detect_result!r}, expected 'success'")
    for name in ("android", "device", "ios"):
        planned_value = str(planned.get(name, "")).strip().lower()
        if planned_value not in ("true", "false"):
            problems.append(f"{name} planned output is missing or invalid: {planned_value!r}")
        is_planned = planned_value == "true"
        actual = results.get(name, "")
        if is_planned:
            if actual != "success":
                problems.append(f"{name} planned but result is {actual!r}")
            if name == "ios" and str(ios_gate_result or "").strip().lower() != "success":
                problems.append(f"ios gate result is {ios_gate_result!r}")
        elif actual != "skipped":
            problems.append(f"{name} not planned but result is {actual!r}")
    return problems


def _split_coverage(value):
    return {part for part in re.split(r"[,\s]+", str(value or "").strip()) if part}


def evaluate_ios_gate(*, preflight_result, preflight_plan_ok, official, fallback,
                      tree, schemes, required_tests, policy):
    problems = []
    if preflight_result != "success" or str(preflight_plan_ok).strip().lower() != "true":
        problems.append(
            f"preflight failed (result={preflight_result!r}, plan_ok={preflight_plan_ok!r})"
        )
    if not re.fullmatch(r"[0-9a-f]{40}", tree or ""):
        problems.append(f"missing inspected tree: {tree!r}")
    scheme_list = []
    try:
        scheme_list = normalise_schemes(schemes)
    except ValueError as error:
        problems.append(str(error))
    required = _split_coverage(required_tests)
    if not required:
        problems.append("missing required iOS test coverage")

    producers = []
    for name, leg in (("ios_official", official), ("ios_self_hosted", fallback)):
        result = str(leg.get("result") or "").strip()
        passed = str(leg.get("passed") or "").strip().lower() == "true"
        retryable = str(leg.get("infra_retryable") or "").strip().lower() == "true"
        if result in ("failure", "cancelled"):
            problems.append(f"{name} hard failure ({result})")
        elif result == "skipped":
            pass
        elif result == "success":
            if passed:
                producers.append((name, leg))
            elif not retryable:
                problems.append(f"{name} completed without passed/retryable result")
        else:
            problems.append(f"{name} unexpected result {result!r}")

    if len(producers) != 1:
        problems.append(f"expected exactly one verified producer, got {len(producers)}")

    selected_leg, artifact_id, artifact_name, proof = "", "", "", ""
    if len(producers) == 1:
        name, leg = producers[0]
        selected_leg = name
        coverage = _split_coverage(leg.get("coverage"))
        if not coverage:
            problems.append(f"{name} missing test coverage")
        elif not required <= coverage:
            problems.append(
                f"{name} coverage missing {','.join(sorted(required - coverage))}"
            )
        artifact_id = str(leg.get("artifact_id") or "").strip()
        artifact_name = str(leg.get("artifact_name") or "").strip()
        if not artifact_id or not artifact_name:
            problems.append(f"{name} missing artifact identity")
        sdk = str(leg.get("sdk") or "").strip()
        toolchain = str(leg.get("toolchain") or "").strip()
        if not sdk or not toolchain:
            problems.append(f"{name} missing SDK/toolchain evidence")
        if not problems:
            try:
                proof = ios_proof(tree, scheme_list, coverage, sdk, toolchain, policy)
            except ValueError as error:
                problems.append(str(error))
    ok = not problems
    return {
        "ok": ok,
        "problems": problems,
        "proof": proof if ok else "",
        "selected_leg": selected_leg if ok else "",
        "artifact_id": artifact_id if ok else "",
        "artifact_name": artifact_name if ok else "",
    }


def release_ios_plan(*, version_name, version_code, prerelease, mode, proof=None):
    mode = (mode or "auto").strip() or "auto"
    if mode not in ("auto", "android", "combined"):
        raise ValueError(f"Invalid release_mode {mode!r}; expected auto, android or combined")
    if prerelease and mode == "combined":
        raise ValueError("Unsupported prerelease combined iOS IPA combination")
    combined = mode == "combined" or (mode == "auto" and not prerelease)
    if not combined:
        return {
            "ios": "false",
            "ios_mode": "",
            "ios_schemes": "",
            "ios_tested_tree": "",
            "ios_build": "",
            "ios_version": version_name,
        }
    planned_version, planned_build = ios_version_build(version_name, version_code)
    if proof:
        ios_mode = "package"
        tested_tree = proof["tree"]
    else:
        ios_mode = "regression"
        tested_tree = ""
    return {
        "ios": "true",
        "ios_mode": ios_mode,
        "ios_schemes": ",".join(IOS_SCHEMES),
        "ios_tested_tree": tested_tree,
        "ios_build": planned_build,
        "ios_version": planned_version,
    }


# ---------------------------------------------------------------------------
# Timing helpers
# ---------------------------------------------------------------------------


def parse_timestamp(value):
    if not value:
        return None
    if isinstance(value, dt.datetime):
        return value
    parsed = dt.datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=dt.timezone.utc)
    return parsed


def summarize_timings(jobs, run=None):
    rows = []
    for job in jobs or []:
        started = parse_timestamp(job.get("started_at"))
        completed = parse_timestamp(job.get("completed_at"))
        if started is None or completed is None:
            continue
        created = parse_timestamp(job.get("created_at"))
        queue = int(max(0, (started - created).total_seconds())) if created else 0
        elapsed = int(max(0, (completed - started).total_seconds()))
        rows.append({
            "name": job.get("name", ""),
            "conclusion": job.get("conclusion") or job.get("status") or "",
            "queue_seconds": queue,
            "elapsed_seconds": elapsed,
        })
    wall = None
    if run:
        run_created = parse_timestamp(run.get("created_at"))
        run_updated = parse_timestamp(run.get("updated_at"))
        if run_created and run_updated:
            wall = int(max(0, (run_updated - run_created).total_seconds()))
    return {
        "jobs": rows,
        "total_job_seconds": sum(row["elapsed_seconds"] for row in rows),
        "wall_seconds": wall,
    }


def render_timing_summary(jobs, run=None):
    summary = summarize_timings(jobs, run)
    lines = [
        "### CI 时序摘要",
        "",
        "| Job | Conclusion | Queue (s) | Elapsed (s) |",
        "|---|---|---:|---:|",
    ]
    for row in summary["jobs"]:
        name = str(row["name"]).replace("|", "\\|")
        lines.append(
            f"| {name} | {row['conclusion']} | {row['queue_seconds']} | {row['elapsed_seconds']} |"
        )
    lines.append("")
    lines.append(f"- Aggregate job seconds: {summary['total_job_seconds']}s")
    if summary["wall_seconds"] is not None:
        lines.append(f"- Wall clock seconds: {summary['wall_seconds']}s")
    return "\n".join(lines) + "\n"


# ---------------------------------------------------------------------------
# Event planning and CLI
# ---------------------------------------------------------------------------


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
        if "full-ci" in labels:
            return full("requested", apk)
        if apk and not result["jobs"]:
            return plan(SCOPES, APP_ORDER, "full", True, apk, "requested",
                        result.get("schemes", ()), result.get("ios_mode", "verify"))
        return result
    if event == "schedule":
        return plan(reader="full", creator=True, reason="device regression",
                    schemes=IOS_SCHEMES, ios_mode="regression")
    if payload.get("inputs", {}).get("mode") == "devices":
        return plan(reader="full", creator=True, reason="device regression")
    return full("manual", payload.get("inputs", {}).get("apk") == "true")


def outputs(**values):
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        for key, value in values.items():
            text = value if isinstance(value, str) else json.dumps(value, separators=(",", ":"))
            print(f"{key}={text}", file=out)
            print(f"{key}={text}")


def _option(args, name, default=""):
    for index, value in enumerate(args):
        if value == name and index + 1 < len(args):
            return args[index + 1]
        if value.startswith(name + "="):
            return value.split("=", 1)[1]
    return default


def _flag(args, name):
    return name in args


def _run_sync_design():
    subprocess.run([sys.executable, "ios/scripts/sync-design.py", "--check"], check=True)


def _is_reachable_from_main(commit):
    for ref in ("refs/remotes/origin/main", "refs/heads/main"):
        proc = subprocess.run(
            ["git", "merge-base", "--is-ancestor", commit, ref],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
        if proc.returncode == 0:
            return True
    return False


def _load_event_payload():
    path = os.environ.get("GITHUB_EVENT_PATH", "")
    if path and Path(path).is_file():
        return json.loads(Path(path).read_text())
    return {}


def _env(name, default=""):
    return os.environ.get(name, default)


def _cmd_plan():
    payload = _load_event_payload()
    result = event_plan(os.environ["GITHUB_EVENT_NAME"], payload)
    jobs = result["jobs"]
    base = payload.get("pull_request", {}).get("base", {}).get("sha", "")
    tree = git("rev-parse", "HEAD^{tree}")
    marker = proof(base, tree, [job["scope"] for job in jobs])
    version_name, version_code = version(Path("gradle.properties").read_text())
    ios_build = ""
    if result["schemes"]:
        _, ios_build = ios_version_build(version_name, version_code)
    outputs(matrix={"include": jobs}, android=bool(jobs), marker=marker,
            reader=result["reader"], creator=result["creator"],
            devices=result["reader"] != "off" or result["creator"],
            ios=bool(result["schemes"]), schemes=",".join(result["schemes"]),
            ios_mode=result.get("ios_mode", "verify"), tree=tree,
            version=version_name, build=ios_build)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as out:
        print("### CI plan\n\n    " + json.dumps(result, indent=2).replace("\n", "\n    "), file=out)


def _cmd_timing(args):
    run_id = args[0] if args else _env("GITHUB_RUN_ID")
    if not run_id:
        raise ValueError("timing requires a run id argument or GITHUB_RUN_ID")
    run = api(f"actions/runs/{run_id}")
    jobs = api(f"actions/runs/{run_id}/jobs?filter=latest&per_page=100")["jobs"]
    rendered = render_timing_summary(jobs, run)
    print(rendered, end="")
    summary = _env("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write(rendered)


def _cmd_ios_sync():
    event = _env("GITHUB_EVENT_NAME")
    payload = _load_event_payload()
    base = ""
    if event == "pull_request":
        base = payload.get("pull_request", {}).get("base", {}).get("sha", "")
    elif event == "push":
        base = payload.get("before", "")
    paths = changed_paths(base) if base else None
    if paths is None or requires_sync_design(paths):
        _run_sync_design()
        print("iOS design/version sync check passed")
    else:
        print("iOS design/version sync check skipped: no iOS or cross-platform inputs")


def _cmd_ios_preflight():
    source_sha = _env("INPUT_SOURCE_SHA")
    head = git("rev-parse", "HEAD")
    if not re.fullmatch(r"[0-9a-f]{40}", source_sha or ""):
        raise ValueError(f"Invalid source_sha {source_sha!r}")
    if source_sha != head:
        raise ValueError(f"source_sha {source_sha} does not match checked out commit {head}")
    github_sha = _env("GITHUB_SHA_VALUE")
    if github_sha and source_sha != github_sha:
        raise ValueError(f"source_sha {source_sha} does not match caller commit {github_sha}")
    tree = git("rev-parse", "HEAD^{tree}")
    reachable = _is_reachable_from_main(head)
    result = validate_ios_plan(
        mode=_env("INPUT_MODE"),
        schemes_text=_env("INPUT_SCHEMES"),
        version_input=_env("INPUT_VERSION"),
        build_input=_env("INPUT_BUILD"),
        tested_tree=_env("INPUT_TESTED_TREE"),
        tree=tree,
        gradle_text=Path("gradle.properties").read_text(),
        xcconfig_text=Path("ios/Config/Version.xcconfig").read_text(),
        event=_env("EVENT_NAME"),
        ref=_env("REF"),
        reachable_from_main=reachable,
        force_var=_env("FORCE_SELF_HOSTED"),
        fallback_var=_env("FALLBACK_ENABLED"),
    )
    outputs(**result, shards=ios_test_shards(result["tests"].split(",")))
    print(json.dumps(result, ensure_ascii=False))


def _cmd_ios_gate():
    def leg(prefix):
        return {
            "result": _env(f"{prefix}_RESULT"),
            "passed": _env(f"{prefix}_PASSED"),
            "infra_retryable": _env(f"{prefix}_RETRYABLE"),
            "coverage": _env(f"{prefix}_COVERAGE"),
            "artifact_id": _env(f"{prefix}_ARTIFACT_ID"),
            "artifact_name": _env(f"{prefix}_ARTIFACT_NAME"),
            "sdk": _env(f"{prefix}_SDK"),
            "toolchain": _env(f"{prefix}_TOOLCHAIN"),
        }

    decision = evaluate_ios_gate(
        preflight_result=_env("PREFLIGHT_RESULT"),
        preflight_plan_ok=_env("PREFLIGHT_PLAN_OK"),
        official=leg("OFFICIAL"),
        fallback=leg("FALLBACK"),
        tree=_env("TREE"),
        schemes=_env("SCHEMES"),
        required_tests=_env("REQUIRED_TESTS"),
        policy=_env("POLICY"),
    )
    outputs(result="success" if decision["ok"] else "failure",
            proof=decision["proof"],
            artifact_id=decision["artifact_id"],
            artifact_name=decision["artifact_name"],
            selected_leg=decision["selected_leg"])
    if not decision["ok"]:
        for problem in decision["problems"]:
            print(f"::error::iOS gate: {problem}", file=sys.stderr)
        sys.exit(1)
    print(json.dumps(decision, ensure_ascii=False))


def _cmd_gate():
    payload = _load_event_payload()
    event = _env("GITHUB_EVENT_NAME")
    if is_ignored_label_event(event, payload):
        print("Ignored unrelated pull_request label event")
        return
    problems = evaluate_gate(
        detect_result=_env("DETECT_RESULT"),
        planned={
            "android": _env("ANDROID_PLANNED"),
            "device": _env("DEVICE_PLANNED"),
            "ios": _env("IOS_PLANNED"),
        },
        results={
            "android": _env("ANDROID_RESULT"),
            "device": _env("DEVICE_RESULT"),
            "ios": _env("IOS_RESULT"),
        },
        ios_gate_result=_env("IOS_GATE_RESULT"),
    )
    if problems:
        for problem in problems:
            print(f"::error::CI gate: {problem}", file=sys.stderr)
        sys.exit(1)
    print("CI gate passed: all planned results verified")


def _cmd_ios_proof(args):
    result = ios_proof(
        tree=_option(args, "--tree"),
        schemes=_option(args, "--schemes"),
        tests=_option(args, "--tests"),
        sdk=_option(args, "--sdk"),
        toolchain=_option(args, "--toolchain"),
        policy=_option(args, "--policy") or None,
    )
    print(result)


def _cmd_release_ios(args):
    version_name = _option(args, "--version-name")
    version_code = int(_option(args, "--version-code"))
    prerelease = _option(args, "--prerelease", "false").lower() == "true"
    mode = _option(args, "--release-mode", "auto")
    mode = (mode or "auto").strip() or "auto"
    if mode not in ("auto", "android", "combined"):
        raise ValueError(f"Invalid release_mode {mode!r}; expected auto, android or combined")
    if prerelease and mode == "combined":
        raise ValueError("Unsupported prerelease combined iOS IPA combination")
    planned_version, planned_code = version(Path("gradle.properties").read_text())
    if (planned_version, planned_code) != (version_name, version_code):
        raise ValueError("Release version does not match gradle.properties")
    proof = None
    if not prerelease and mode != "android":
        # Only look for proof when a combined stable release is requested.
        try:
            xcconfig_version, xcconfig_build = parse_ios_xcconfig(
                Path("ios/Config/Version.xcconfig").read_text())
            expected_version, expected_build = ios_version_build(version_name, version_code)
            if (xcconfig_version, xcconfig_build) != (expected_version, expected_build):
                raise ValueError(
                    "Stale ios/Config/Version.xcconfig; run python3 ios/scripts/sync-design.py"
                )
        except ValueError:
            raise
        try:
            commit = git("rev-parse", "HEAD")
            tree = git("rev-parse", "HEAD^{tree}")
            parents = git("show", "-s", "--format=%P", "HEAD").split()
            if parents:
                proof = verified_ios_proof(
                    commit, parents[0], tree, IOS_SCHEMES,
                    ios_test_tokens("regression", IOS_SCHEMES),
                    ios_check_policy_digest(),
                )
        except subprocess.CalledProcessError:
            proof = None
    result = release_ios_plan(
        version_name=version_name, version_code=version_code,
        prerelease=prerelease, mode=mode, proof=proof,
    )
    outputs(**result)
    print(json.dumps(result, ensure_ascii=False))


def main(command, *args):
    if command == "plan":
        _cmd_plan()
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
    elif command == "timing":
        _cmd_timing(list(args))
    elif command == "ios-sync":
        _cmd_ios_sync()
    elif command == "ios-preflight":
        _cmd_ios_preflight()
    elif command == "ios-gate":
        _cmd_ios_gate()
    elif command == "ios-proof":
        _cmd_ios_proof(list(args))
    elif command == "gate":
        _cmd_gate()
    elif command == "release-ios":
        _cmd_release_ios(list(args))
    else:
        raise ValueError(command)


if __name__ == "__main__":
    main(*sys.argv[1:])
