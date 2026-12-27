import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import ci

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = Path(__file__).resolve().parent / "fixtures"
TREE = "1" * 40
COMMIT = "2" * 40
OLD = "org.gradle.parallel=true\nIGNG_APP_VERSION_NAME=3.0.0\nIGNG_APP_VERSION_CODE=30000\n"
NEW = OLD.replace("3.0.0", "3.0.1").replace("30000", "30001")


class ClassificationFixtureTest(unittest.TestCase):
    def test_fixtures(self):
        data = json.loads((FIXTURES / "ci_classification.json").read_text())
        for case in data["cases"]:
            with self.subTest(case=case["name"]):
                result = ci.classify(case["files"])
                expected = case["expected"]
                self.assertEqual([job["scope"] for job in result["jobs"]], expected["job_scopes"])
                self.assertEqual([job["scope"] for job in result["jobs"] if job["r8"]],
                                 expected["r8"])
                self.assertEqual([job["scope"] for job in result["jobs"] if job["apk"]],
                                 expected["apk"])
                self.assertEqual(result["schemes"], expected["schemes"])
                self.assertEqual(result["reader"], expected["reader"])
                self.assertEqual(result["creator"], expected["creator"])
                self.assertEqual(result["reason"], expected["reason"])
                self.assertEqual(result["ios_mode"], expected["ios_mode"])

    def test_ios_paths_route_before_android_unknown_fallback(self):
        cases = {
            "ios/Apps/BBS/BBSApp.swift": ["BBS"],
            "ios/Packages/MC/Sources/IGNGMC/MCHome.swift": ["MC"],
            "ios/Packages/Ink/Package.swift": ["Ink"],
            "ios/Packages/Core/Sources/IGNGCore/OAuth.swift": ["BBS", "MC", "Ink"],
            "ios/IGNG.xcodeproj/project.pbxproj": ["BBS", "MC", "Ink"],
            "ios/IGNG.xcodeproj/xcshareddata/xcschemes/Ink.xcscheme": ["BBS", "MC", "Ink"],
            "ios/Tests/ShellTests.swift": ["BBS", "MC", "Ink"],
            "ios/Config/Version.xcconfig": ["BBS", "MC", "Ink"],
            "ios/scripts/verify-ipa.py": ["BBS", "MC", "Ink"],
            "ios/unknown/input.txt": ["BBS", "MC", "Ink"],
            ".github/workflows/ios.yml": ["BBS", "MC", "Ink"],
        }
        for path, schemes in cases.items():
            with self.subTest(path=path):
                result = ci.classify([path])
                self.assertEqual(result["jobs"], [])
                self.assertEqual(result["schemes"], schemes)

    def test_iOS_docs_only_and_version_only_do_not_run_jobs(self):
        result = ci.classify(["ios/README.md"])
        self.assertEqual(result["jobs"], [])
        self.assertEqual(result["schemes"], [])
        self.assertEqual(result["reason"], "metadata only")

    def test_missing_history_selects_both_platforms(self):
        for base in ("", "bad", "0" * 40):
            result = ci.changes(base)
            self.assertEqual(len(result["jobs"]), 4)
            self.assertEqual(result["schemes"], ["BBS", "MC", "Ink"])
            self.assertEqual(result["reader"], "full")

    def test_git_history_unavailable(self):
        with patch("ci.changed_paths", return_value={"apps/bbs/src/main/Main.kt"}), \
                patch("ci.git", side_effect=subprocess.CalledProcessError(128, ["git", "diff"])):
            result = ci.changes("a" * 40)
        self.assertEqual(len(result["jobs"]), 4)
        self.assertEqual(result["schemes"], ["BBS", "MC", "Ink"])
        self.assertEqual(result["reason"], "unavailable git history")


class ChangeSelectionTest(unittest.TestCase):
    def _repo(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)

        def git(*args):
            return subprocess.check_output(["git", "-C", str(root), *args], text=True).strip()

        git("init", "-q")
        git("config", "user.email", "ci@example.invalid")
        git("config", "user.name", "CI Test")
        return root, git

    def test_version_only_stripped_but_sync_check_uses_raw_path(self):
        root, git = self._repo()
        (root / "gradle.properties").write_text(OLD)
        git("add", ".")
        base = git("write-tree")
        (root / "gradle.properties").write_text(NEW)
        with patch("ci.git", side_effect=git), patch("ci.Path", side_effect=lambda path: root / path):
            raw = ci.changed_paths(base, worktree=True)
            self.assertIn("gradle.properties", raw)
            self.assertTrue(ci.requires_sync_design(raw))
            result = ci.changes(base, worktree=True)
        self.assertEqual(result["jobs"], [])
        self.assertEqual(result["schemes"], [])
        self.assertEqual(result["reason"], "metadata only")

    def test_mixed_rename_and_deletion(self):
        root, git = self._repo()
        (root / "apps/bbs").mkdir(parents=True)
        (root / "ios/Apps/Ink").mkdir(parents=True)
        (root / "apps/bbs/Old.kt").write_text("class Old")
        (root / "ios/Apps/Ink/Old.swift").write_text("// old")
        git("add", ".")
        base = git("write-tree")
        (root / "ios/Apps/MC").mkdir(parents=True)
        (root / "apps/bbs/Old.kt").rename(root / "ios/Apps/MC/New.swift")
        (root / "ios/Apps/Ink/Old.swift").unlink()
        with patch("ci.git", side_effect=git), patch(
                "ci.Path", side_effect=lambda path: root / path), \
                patch("ci.device_dependencies", return_value=set()):
            result = ci.changes(base, worktree=True)
        self.assertEqual([job["scope"] for job in result["jobs"]], ["bbs"])
        self.assertEqual(result["schemes"], ["MC", "Ink"])
        self.assertEqual(result["ios_mode"], "verify")

    def test_requires_sync_design_inputs(self):
        for path in (
            "gradle.properties",
            "core/designsystem/src/main/java/net/igng/core/designsystem/IgngTheme.kt",
            "core/designsystem/src/main/java/net/igng/core/designsystem/IgngMotion.kt",
            "ios/Apps/BBS/BBSApp.swift",
            "ios/README.md",
            ".github/workflows/ios.yml",
        ):
            self.assertTrue(ci.requires_sync_design([path]), path)
        for path in ("apps/bbs/src/main/Bbs.kt", "scripts/ci.py", "README.md"):
            self.assertFalse(ci.requires_sync_design([path]), path)

    def test_ios_sync_command_runs_for_version_only_and_missing_history(self):
        payload = {"pull_request": {"base": {"sha": "a" * 40}}}
        for paths, expected_call in (({"gradle.properties"}, True),
                                     ({"apps/bbs/src/main/X.kt"}, False)):
            with patch.dict("os.environ", {"GITHUB_EVENT_NAME": "pull_request"}), \
                    patch("ci._load_event_payload", return_value=payload), \
                    patch("ci.changed_paths", return_value=paths), \
                    patch("ci.subprocess.run") as run:
                ci._cmd_ios_sync()
                self.assertEqual(run.called, expected_call)
                if expected_call:
                    self.assertEqual(run.call_args.args[0],
                                     [sys.executable, "ios/scripts/sync-design.py", "--check"])
        with patch.dict("os.environ", {"GITHUB_EVENT_NAME": "push"}), \
                patch("ci._load_event_payload", return_value={"before": "0" * 40}), \
                patch("ci.changed_paths", return_value=None), \
                patch("ci.subprocess.run") as run:
            ci._cmd_ios_sync()
            self.assertTrue(run.called)

    def test_labels_and_payloads(self):
        base_payload = {
            "pull_request": {
                "labels": [{"name": "full-ci"}],
                "base": {"sha": "a" * 40},
            }
        }
        with patch("ci.changes", return_value=ci.classify(["apps/bbs/src/main/X.kt"])):
            full = ci.event_plan("pull_request", base_payload)
        self.assertEqual(len(full["jobs"]), 4)
        self.assertEqual(full["schemes"], ["BBS", "MC", "Ink"])
        self.assertEqual(full["reason"], "requested")

        selective_payload = {
            "pull_request": {"labels": [], "base": {"sha": "a" * 40}}
        }
        with patch("ci.changes", return_value=ci.classify(["apps/mc/src/main/X.kt"])):
            selective = ci.event_plan("pull_request", selective_payload)
        self.assertEqual([job["scope"] for job in selective["jobs"]], ["mc"])
        self.assertEqual(selective["schemes"], [])

        apk_payload = {
            "pull_request": {
                "labels": [{"name": "build-apk"}],
                "base": {"sha": "a" * 40},
            }
        }
        with patch("ci.changes", return_value=ci.classify(["apps/mc/src/main/X.kt"], apk=True)):
            apk = ci.event_plan("pull_request", apk_payload)
        self.assertEqual([job["scope"] for job in apk["jobs"]], ["mc"])
        self.assertTrue(apk["jobs"][0]["apk"])
        self.assertEqual(apk["schemes"], [])

        with patch("ci.changes", return_value=ci.classify(["README.md"], apk=True)):
            apk_docs = ci.event_plan("pull_request", apk_payload)
        self.assertEqual(len(apk_docs["jobs"]), 4)
        self.assertEqual(apk_docs["schemes"], [])
        self.assertEqual(apk_docs["reason"], "requested")

        with patch("ci.changes", return_value=ci.classify(["ios/Apps/Ink/X.swift"], apk=True)):
            apk_ios = ci.event_plan("pull_request", apk_payload)
        self.assertEqual(len(apk_ios["jobs"]), 4)
        self.assertEqual(apk_ios["schemes"], ["Ink"])
        self.assertEqual(apk_ios["ios_mode"], "verify")

    def test_manual_and_schedule(self):
        schedule = ci.event_plan("schedule", {})
        self.assertEqual(schedule["jobs"], [])
        self.assertEqual(schedule["schemes"], ["BBS", "MC", "Ink"])
        self.assertEqual(schedule["ios_mode"], "regression")
        self.assertTrue(schedule["creator"])
        devices = ci.event_plan("workflow_dispatch", {"inputs": {"mode": "devices"}})
        self.assertEqual(devices["jobs"], [])
        self.assertEqual(devices["schemes"], [])
        self.assertEqual(devices["reader"], "full")
        manual = ci.event_plan("workflow_dispatch", {"inputs": {"mode": "full", "apk": "true"}})
        self.assertEqual(len(manual["jobs"]), 4)
        self.assertEqual(manual["schemes"], ["BBS", "MC", "Ink"])
        self.assertEqual(manual["ios_mode"], "regression")

    def test_ignored_label_events(self):
        self.assertTrue(ci.is_ignored_label_event(
            "pull_request", {"action": "labeled", "label": {"name": "documentation"}}))
        self.assertFalse(ci.is_ignored_label_event(
            "pull_request", {"action": "labeled", "label": {"name": "full-ci"}}))
        self.assertFalse(ci.is_ignored_label_event(
            "pull_request", {"action": "synchronize"}))
        self.assertFalse(ci.is_ignored_label_event(
            "push", {"action": "labeled", "label": {"name": "documentation"}}))


class TimingTest(unittest.TestCase):
    def test_timing_summary_from_fixture(self):
        data = json.loads((FIXTURES / "ci_timings.json").read_text())
        summary = ci.summarize_timings(data["jobs"], data["run"])
        self.assertEqual(len(summary["jobs"]), 2)
        self.assertEqual(summary["jobs"][0]["queue_seconds"], 5)
        self.assertEqual(summary["jobs"][0]["elapsed_seconds"], 13)
        self.assertEqual(summary["jobs"][1]["queue_seconds"], 7)
        self.assertEqual(summary["jobs"][1]["elapsed_seconds"], 265)
        self.assertEqual(summary["total_job_seconds"], 278)
        self.assertEqual(summary["wall_seconds"], 449)
        rendered = ci.render_timing_summary(data["jobs"], data["run"])
        self.assertIn("### CI 时序摘要", rendered)
        self.assertIn("Android (bbs)", rendered)
        self.assertIn("Aggregate job seconds: 278s", rendered)
        self.assertIn("Wall clock seconds: 449s", rendered)
        self.assertNotIn("Ink 设备测试", rendered)


class ProofAndGateTest(unittest.TestCase):
    def setUp(self):
        self.policy = "a" * 64
        self.proof = ci.ios_proof(TREE, ["BBS", "MC", "Ink"], ["BBS-iPhone", "core"],
                                  "iphoneos-26.5", "xcode-26.6", self.policy)

    def test_ios_proof_roundtrip_and_validation(self):
        parsed = ci.parse_ios_proof(self.proof)
        self.assertIsNotNone(parsed)
        self.assertEqual(parsed["tree"], TREE)
        self.assertEqual(parsed["schemes"], ["BBS", "MC", "Ink"])
        self.assertEqual(parsed["tests"], "BBS-iPhone,core")
        self.assertEqual(parsed["sdk"], "iphoneos-26.5")
        self.assertEqual(parsed["toolchain"], "xcode-26.6")
        self.assertEqual(parsed["policy"], self.policy)
        self.assertTrue(ci.ios_proof_satisfies(
            parsed, TREE, ["BBS"], ["core"], self.policy,
            sdk="iphoneos-26.5", toolchain="xcode-26.6"))
        self.assertFalse(ci.ios_proof_satisfies(parsed, "3" * 40, ["BBS"]))
        self.assertTrue(ci.ios_proof_satisfies(parsed, TREE, ["Ink"]))
        single = ci.parse_ios_proof(ci.ios_proof(
            TREE, ["BBS"], ["core"], "iphoneos-26.5", "xcode-26.6", self.policy))
        self.assertFalse(ci.ios_proof_satisfies(single, TREE, ["Ink"]))
        self.assertFalse(ci.ios_proof_satisfies(parsed, TREE, ["BBS"], ["MC-iPhone"]))
        self.assertFalse(ci.ios_proof_satisfies(parsed, TREE, ["BBS"], None, "b" * 64))
        self.assertIsNone(ci.parse_ios_proof(self.proof.replace("v1", "v2")))
        self.assertIsNone(ci.parse_ios_proof(self.proof.replace("tests=", "test=")))
        self.assertIsNone(ci.parse_ios_proof(""))
        with self.assertRaises(ValueError):
            ci.ios_proof("bad", ["BBS"], ["core"], "sdk", "toolchain", self.policy)
        with self.assertRaises(ValueError):
            ci.ios_proof(TREE, ["BBS"], [], "sdk", "toolchain", self.policy)
        with self.assertRaises(ValueError):
            ci.ios_proof(TREE, ["BBS"], ["core"], "sdk", "toolchain", "not-a-digest")

    def test_policy_digest_is_stable_and_sensitive(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for rel in ci.IOS_POLICY_PATHS:
                path = root / rel
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(rel)
            first = ci.ios_check_policy_digest(root)
            self.assertRegex(first, r"^[0-9a-f]{64}$")
            self.assertEqual(first, ci.ios_check_policy_digest(root))
            (root / "ios/scripts/verify-ipa.py").write_text("changed")
            self.assertNotEqual(first, ci.ios_check_policy_digest(root))

    def test_verified_ios_proof_lookup(self):
        pr = dict(merged_at="now", merge_commit_sha="merge", base=dict(ref="main", sha="base"),
                  head=dict(sha="head"))
        run = dict(id=1, head_sha="head", conclusion="success", html_url="run")
        job = dict(name=self.proof, conclusion="success")
        responses = [[pr], {"workflow_runs": [run]}, {"jobs": [job]}]
        with patch("ci.api", side_effect=responses), \
                patch("ci.ios_check_policy_digest", return_value=self.policy):
            found = ci.verified_ios_proof("merge", "base", TREE,
                                          tests=["core", "BBS-iPhone"])
        self.assertIsNotNone(found)
        self.assertEqual(found["tree"], TREE)
        with patch("ci.api", side_effect=subprocess.TimeoutExpired("gh", 1)):
            self.assertIsNone(ci.verified_ios_proof("merge", "base", TREE))

    def test_parse_ios_xcconfig(self):
        text = ("// comment\nMARKETING_VERSION = 3.26.3\nIOS_BUILD_SEQUENCE = 1\n"
                "CURRENT_PROJECT_VERSION = 326.3.$(IOS_BUILD_SEQUENCE)\n")
        self.assertEqual(ci.parse_ios_xcconfig(text), ("3.26.3", "326.3.1"))
        with self.assertRaises(ValueError):
            ci.parse_ios_xcconfig("MARKETING_VERSION = 3.26.3\n")

    def test_ios_test_tokens_and_families(self):
        self.assertEqual(ci.ios_test_tokens("verify", ["BBS"]), ["core", "Core-UIKit", "BBS-package", "BBS-iPhone", "BBS-UIKit"])
        self.assertEqual(ci.ios_test_families("verify", ["BBS"]), "iPhone")
        self.assertEqual(ci.ios_test_tokens("verify", "BBS,MC,Ink"),
                         ["core", "Core-UIKit", "BBS-package", "MC-package", "Ink-package",
                          "BBS-iPhone", "BBS-iPad", "BBS-UIKit", "MC-iPhone", "MC-iPad", "MC-UIKit",
                          "Ink-iPhone", "Ink-iPad", "Ink-UIKit"])
        self.assertEqual(ci.ios_test_families("verify", ["BBS", "MC", "Ink"]), "iPhone,iPad")
        self.assertEqual(ci.ios_test_tokens("regression", "BBS,MC,Ink"),
                         ["core", "Core-UIKit", "BBS-package", "MC-package", "Ink-package",
                          "BBS-iPhone", "BBS-iPad", "BBS-UIKit", "MC-iPhone", "MC-iPad", "MC-UIKit",
                          "Ink-iPhone", "Ink-iPad", "Ink-UIKit"])
        self.assertEqual(ci.ios_test_tokens("package", "BBS,MC,Ink"), ["package"])
        self.assertEqual(ci.ios_test_families("package", "BBS,MC,Ink"), "")
        with self.assertRaises(ValueError):
            ci.ios_test_tokens("verify", ["Other"])

    def test_ios_shards_preserve_every_planned_group_once(self):
        for schemes in ("BBS", "Ink", "BBS,MC", "BBS,MC,Ink"):
            tokens = ci.ios_test_tokens("verify", schemes)
            shards = ci.ios_test_shards(tokens)
            self.assertCountEqual([token for shard in shards for token in shard["tests"].split(",")], tokens)
            self.assertEqual(len(shards), len({shard["name"] for shard in shards}))
        self.assertEqual([shard["name"] for shard in shards], ["Ink-package", "Ink", "packages", "BBS", "MC"])
        self.assertEqual(shards[2]["tests"], "core,Core-UIKit,BBS-package,MC-package")
        self.assertEqual(shards[1]["tests"], "Ink-iPhone,Ink-iPad,Ink-UIKit")

    def test_validate_ios_plan(self):
        gradle = OLD.replace("3.0.0", "3.26.3").replace("30000", "32603")
        xcconfig = ("MARKETING_VERSION = 3.26.3\nIOS_BUILD_SEQUENCE = 1\n"
                    "CURRENT_PROJECT_VERSION = 326.3.$(IOS_BUILD_SEQUENCE)\n")
        kwargs = dict(
            mode="verify", schemes_text="BBS", version_input="3.26.3",
            build_input="326.3.1", tested_tree="", tree=TREE,
            gradle_text=gradle, xcconfig_text=xcconfig,
            event="pull_request", ref="refs/pull/1/merge", reachable_from_main=False,
            force_var="true", fallback_var="true", policy=self.policy,
        )
        pr = ci.validate_ios_plan(**kwargs)
        self.assertEqual(pr["plan_ok"], "true")
        self.assertEqual(pr["trusted"], "false")
        self.assertEqual(pr["force"], "false")
        self.assertEqual(pr["eligible"], "false")
        self.assertEqual(pr["run_official"], "true")
        self.assertEqual(pr["tests"], "core,Core-UIKit,BBS-package,BBS-iPhone,BBS-UIKit")
        self.assertEqual(pr["families"], "iPhone")

        main_kwargs = dict(kwargs, event="push", ref="refs/heads/main",
                           reachable_from_main=True, force_var="false",
                           fallback_var="true", schemes_text="BBS,MC,Ink",
                           mode="regression")
        main = ci.validate_ios_plan(**main_kwargs)
        self.assertEqual(main["trusted"], "true")
        self.assertEqual(main["eligible"], "true")
        self.assertEqual(main["force"], "false")
        self.assertEqual(main["families"], "iPhone,iPad")

        forced = ci.validate_ios_plan(**dict(main_kwargs, force_var="true"))
        self.assertEqual(forced["force"], "true")
        self.assertEqual(forced["run_official"], "false")
        with self.assertRaises(ValueError):
            ci.validate_ios_plan(**dict(main_kwargs, force_var="true",
                                        fallback_var="false"))

        package = ci.validate_ios_plan(**dict(main_kwargs, mode="package",
                                              tested_tree=TREE))
        self.assertEqual(package["tests"], "package")
        self.assertEqual(package["families"], "")
        with self.assertRaises(ValueError):
            ci.validate_ios_plan(**dict(main_kwargs, mode="package", tested_tree=""))
        with self.assertRaises(ValueError):
            ci.validate_ios_plan(**dict(main_kwargs, mode="package", tested_tree="3" * 40))
        with self.assertRaises(ValueError):
            ci.validate_ios_plan(**dict(main_kwargs, mode="regression",
                                        schemes_text="BBS"))
        with self.assertRaises(ValueError):
            ci.validate_ios_plan(**dict(kwargs, build_input="326.3.2"))
        with self.assertRaises(ValueError):
            ci.validate_ios_plan(**dict(kwargs, xcconfig_text=xcconfig.replace("3.26.3", "3.26.4")))
        untrusted_force = ci.validate_ios_plan(**dict(
            main_kwargs, event="workflow_dispatch", ref="refs/heads/feature",
            force_var="true"))
        self.assertEqual(untrusted_force["trusted"], "false")
        self.assertEqual(untrusted_force["force"], "false")
        self.assertEqual(untrusted_force["run_official"], "true")

    def test_evaluate_gate(self):
        planned = {"android": "true", "device": "false", "ios": "true"}
        results = {"android": "success", "device": "skipped", "ios": "success"}
        self.assertEqual(ci.evaluate_gate(planned=planned, results=results,
                                          ios_gate_result="success"), [])
        for key, value in (("detect_result", "failure"), ("ios_gate_result", "")):
            args = dict(planned=planned, results=results, ios_gate_result="success")
            args[key] = value
            self.assertTrue(ci.evaluate_gate(**args))
        bad = dict(results, device="success")
        self.assertTrue(ci.evaluate_gate(planned=planned, results=bad,
                                         ios_gate_result="success"))
        bad = dict(results, android="cancelled")
        self.assertTrue(ci.evaluate_gate(planned=planned, results=bad,
                                         ios_gate_result="success"))
        self.assertTrue(ci.evaluate_gate(planned={"android": "", "device": "false", "ios": "false"},
                                         results={"android": "skipped", "device": "skipped",
                                                  "ios": "skipped"}))

    def test_evaluate_ios_gate(self):
        required = ",".join(ci.ios_test_tokens("verify", ["BBS", "MC", "Ink"]))
        base = dict(tree=TREE, schemes="BBS,MC,Ink", required_tests=required,
                    policy=self.policy)
        official_pass = {
            "result": "success", "passed": "true", "infra_retryable": "false",
            "coverage": required, "artifact_id": "id-1", "artifact_name": "ios-1-official",
            "sdk": "iphoneos-26.5", "toolchain": "xcode-26.6",
        }
        skipped = {"result": "skipped"}
        decision = ci.evaluate_ios_gate(preflight_result="success", preflight_plan_ok="true",
                                        official=official_pass, fallback=skipped, **base)
        self.assertTrue(decision["ok"], decision["problems"])
        self.assertEqual(decision["selected_leg"], "ios_official")
        self.assertTrue(decision["proof"].startswith("ios-verified v1 "))

        retryable = dict(official_pass, result="success", passed="false",
                         infra_retryable="true", coverage="", artifact_id="",
                         artifact_name="", sdk="", toolchain="")
        fallback_pass = dict(official_pass, artifact_id="id-2", artifact_name="ios-1-self")
        decision = ci.evaluate_ios_gate(preflight_result="success", preflight_plan_ok="true",
                                        official=retryable, fallback=fallback_pass, **base)
        self.assertTrue(decision["ok"], decision["problems"])
        self.assertEqual(decision["selected_leg"], "ios_self_hosted")

        decision = ci.evaluate_ios_gate(preflight_result="success", preflight_plan_ok="true",
                                        official=official_pass, fallback=fallback_pass, **base)
        self.assertFalse(decision["ok"])
        self.assertTrue(any("exactly one" in p for p in decision["problems"]))

        decision = ci.evaluate_ios_gate(preflight_result="success", preflight_plan_ok="true",
                                        official=dict(official_pass, coverage="core"),
                                        fallback=skipped, **base)
        self.assertFalse(decision["ok"])

        decision = ci.evaluate_ios_gate(preflight_result="success", preflight_plan_ok="true",
                                        official=official_pass,
                                        fallback={"result": "failure"}, **base)
        self.assertFalse(decision["ok"])

        decision = ci.evaluate_ios_gate(preflight_result="failure", preflight_plan_ok="false",
                                        official=skipped, fallback=skipped, **base)
        self.assertFalse(decision["ok"])

        forced = dict(preflight_result="success", preflight_plan_ok="true",
                      official=skipped, fallback=fallback_pass, **base)
        decision = ci.evaluate_ios_gate(**forced)
        self.assertTrue(decision["ok"], decision["problems"])

    def test_release_ios_plan(self):
        self.assertEqual(ci.release_ios_plan(
            version_name="3.26.3", version_code=32603, prerelease=False,
            mode="auto"), {
            "ios": "true", "ios_mode": "regression", "ios_schemes": "BBS,MC,Ink",
            "ios_tested_tree": "", "ios_build": "326.3.1", "ios_version": "3.26.3",
        })
        proof = ci.parse_ios_proof(self.proof)
        package = ci.release_ios_plan(version_name="3.26.3", version_code=32603,
                                      prerelease=False, mode="auto", proof=proof)
        self.assertEqual(package["ios_mode"], "package")
        self.assertEqual(package["ios_tested_tree"], TREE)
        android_only = ci.release_ios_plan(version_name="3.26.3", version_code=32603,
                                           prerelease=False, mode="android")
        self.assertEqual(android_only["ios"], "false")
        prerelease = ci.release_ios_plan(version_name="3.27.0-rc.1", version_code=32699,
                                         prerelease=True, mode="auto")
        self.assertEqual(prerelease["ios"], "false")
        with self.assertRaises(ValueError):
            ci.release_ios_plan(version_name="3.27.0-rc.1", version_code=32699,
                                prerelease=True, mode="combined")


if __name__ == "__main__":
    unittest.main()
