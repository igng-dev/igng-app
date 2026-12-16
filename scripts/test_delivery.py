import hashlib
import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import bundle
import ci
import delivery
import release_utils

OLD = "org.gradle.parallel=true\nIGNG_APP_VERSION_NAME=3.0.0\nIGNG_APP_VERSION_CODE=30000\n"
NEW = OLD.replace("3.0.0", "3.0.1").replace("30000", "30001")


class ScopeTest(unittest.TestCase):
    def test_only_version_values(self):
        self.assertTrue(ci.version_only(OLD, NEW))
        self.assertFalse(ci.version_only(OLD, NEW.replace("true", "false")))
        self.assertFalse(ci.version_only(OLD, NEW + "key=value\n"))
        for bad in (OLD, NEW.replace("30001", "30002"), NEW + "IGNG_APP_VERSION_CODE=30001\n"):
            with self.assertRaises(ValueError):
                ci.version_only(NEW, bad) if bad == OLD else ci.version_only(OLD, bad)

    @patch("ci.api", return_value={"tag_name": "v3.0.1"})
    def test_published_version(self, api):
        with self.assertRaises(ValueError):
            ci.version_only(OLD, NEW, True)
        ci.check_published(30002)

    def test_bump(self):
        self.assertEqual(delivery.bump(OLD, "patch"), NEW)
        self.assertEqual(ci.version(delivery.bump(NEW, "minor")), ("3.1.0", 30100))
        self.assertEqual(ci.version(delivery.bump(NEW, "major")), ("4.0.0", 40000))
        for bad in ["3.0.0", "3.100.0", "3.0.1", "3.0.1-beta.0"]:
            with self.assertRaises(ValueError):
                delivery.bump(NEW, bad)

    def test_docs(self):
        self.assertEqual(ci.classify(["README.md"])["jobs"], [])

    def test_unknown_or_shared(self):
        for path in ["unknown", "gradle.properties", "build-logic/plugin.kt", ".github/workflows/release.yml"]:
            result = ci.classify([path])
            self.assertEqual(len(result["jobs"]), 4)
            self.assertEqual(result["reader"], "full")
        self.assertEqual(len(ci.changes("0" * 40)["jobs"]), 4)

    def test_ordinary_app(self):
        self.assertEqual(ci.classify(["features/bbs/creator/src/main/Screen.kt"]), ci.plan(["bbs"]))
        self.assertEqual(ci.classify(["apps/ink/src/main/Settings.kt"]), ci.plan(["ink"]))
        self.assertEqual(ci.classify(["features/mc/explore/src/main/Ui.kt"], apk=True),
                         ci.plan(["mc"], apk=True))

    def test_r8(self):
        for path in ("apps/mc/proguard-rules.pro", "apps/mc/src/main/AndroidManifest.xml",
                     "features/mc/data/src/main/Client.kt", "features/mc/explore/src/main/Dto.kt",
                     "features/mc/wiki/src/release/Bindings.kt"):
            self.assertEqual(ci.classify([path]), ci.plan(["mc"], ["mc"]))
        path = "features/bbs/post/src/main/Binding.kt"
        self.assertEqual(ci.classify([path], [path]), ci.plan(["bbs"], ["bbs"]))

    def test_device_modes(self):
        self.assertEqual(ci.classify(["features/ink/creator/src/main/Editor.kt"]),
                         ci.plan(["ink"], creator=True))
        self.assertEqual(ci.classify(["features/ink/reader/src/main/Footer.kt"]),
                         ci.plan(["ink"], reader="smoke"))
        for path in ("features/ink/reader/src/main/PageCurl.kt", "features/ink/reader/src/androidTest/Test.kt"):
            self.assertEqual(ci.classify([path]), ci.plan(["ink"], reader="full"))
        self.assertEqual(ci.classify(["features/ink/reader/src/test/Foo.kt"]), ci.plan(["ink"]))
        self.assertEqual(ci.classify(["core/markdown/src/main/Text.kt"])["reader"], "off")
        result = ci.classify(["core/designsystem/src/main/PredictiveBack.kt"])
        self.assertEqual(result["reader"], "full")
        self.assertTrue(result["creator"])

    def test_manual_schedule_and_labels(self):
        self.assertEqual(ci.event_plan("schedule", {})["jobs"], [])
        self.assertTrue(ci.event_plan("workflow_dispatch", {"inputs": {"apk": "true"}})["jobs"][1]["apk"])
        with patch("ci.changes", return_value=ci.plan(["mc"])):
            result = ci.event_plan("pull_request", {"pull_request": {
                "labels": [{"name": "full-ci"}], "base": {"sha": "base"}}})
            self.assertEqual(result["reader"], "full")
            self.assertEqual(len(result["jobs"]), 4)

    def test_unit_discovery(self):
        tasks = ci.unit_tasks(ci.SCOPES)
        for module in ("bbs:creator", "bbs:post", "ink:reader", "ink:creator", "mc:wiki", "mc:explore"):
            self.assertIn(f":features:{module}:testDebugUnitTest", tasks)
        self.assertEqual(len(tasks), len(set(tasks)))
        self.assertEqual(ci.unit_tasks([]), [])
        self.assertTrue(all(":mc:" in task for task in ci.unit_tasks(["mc"])))

    def test_real_diff_including_delete_and_rename(self):
        with tempfile.TemporaryDirectory() as tmp:
            def git(*args):
                return subprocess.check_output(["git", "-C", tmp, *args], text=True).strip()
            git("init", "-q")
            root = Path(tmp)
            (root/"gradle.properties").write_text(OLD)
            (root/"apps/bbs").mkdir(parents=True)
            (root/"apps/bbs/Old.kt").write_text("class Old")
            git("add", ".")
            base = git("write-tree")
            (root/"gradle.properties").write_text(NEW)
            with patch("ci.git", side_effect=git), patch("ci.Path", side_effect=lambda path: root/path), \
                    patch("ci.device_dependencies", return_value=set()):
                self.assertEqual(ci.changes(base, worktree=True)["jobs"], [])
                (root/"apps/mc").mkdir()
                (root/"apps/bbs/Old.kt").rename(root/"apps/mc/New.kt")
                self.assertEqual([j["scope"] for j in ci.changes(base, worktree=True)["jobs"]], ["bbs", "mc"])


class EvidenceTest(unittest.TestCase):
    def setUp(self):
        self.pr = dict(merged_at="now", merge_commit_sha="merge", base=dict(ref="main", sha="base"),
                       head=dict(sha="head"))
        self.run = dict(id=1, head_sha="head", conclusion="success", html_url="run")
        self.job = dict(name=ci.proof("base", "tree", ["ink"]), conclusion="success")

    def evidence(self):
        responses = [[self.pr], {"workflow_runs": [self.run]}, {"jobs": [self.job]}]
        with patch("ci.api", side_effect=responses):
            return ci.verified_scopes("merge", "base", "tree")

    def test_coverage(self):
        self.assertEqual(self.evidence(), {"ink"})
        self.job["name"] = ci.proof("base", "tree", [])
        self.assertEqual(self.evidence(), set())

    def test_fallback(self):
        for target, key, wrong in ((self.pr["base"], "sha", "old"), (self.pr, "merge_commit_sha", "other"),
                                   (self.run, "head_sha", "other"), (self.run, "conclusion", "failure"),
                                   (self.job, "name", ci.proof("base", "other", ["ink"])),
                                   (self.job, "conclusion", "skipped")):
            with patch.dict(target, {key: wrong}):
                self.assertIsNone(self.evidence())
        with patch("ci.api", side_effect=subprocess.TimeoutExpired("gh", 1)):
            self.assertIsNone(ci.verified_scopes("merge", "base", "tree"))

    @patch("ci.git", return_value="base")
    def test_main(self, git):
        with patch("ci.evidence", return_value=set()):
            self.assertEqual(ci.event_plan("push", {"before": "base"})["jobs"], [])
            self.assertEqual(len(ci.event_plan("push", {"before": "other"})["jobs"]), 4)
        with patch("ci.evidence", return_value=None):
            self.assertEqual(len(ci.event_plan("push", {"before": "base"})["jobs"]), 4)

    def test_retry_classification(self):
        download = "Received status code 503"
        self.assertEqual(delivery.failure_kind(download), "infrastructure")
        self.assertEqual(delivery.failure_kind(download + "\nAssertionError"), "test-or-verification")
        self.assertEqual(delivery.failure_kind("unknown error"), "inspect")


class BundleTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)
        self.sha = "a" * 40
        self.args = (self.dir, "3.0.1", 30001, self.sha)
        for i, (key, package) in enumerate(bundle.PACKAGES.items()):
            filename = f"igng-{key}-v3.0.1.apk"
            data = key.encode()
            (self.dir / filename).write_bytes(data)
            meta = dict(commit=self.sha, app_key=key, app_id=package, version_code=30001,
                        asset_name=filename, apk_sha256=hashlib.sha256(data).hexdigest(),
                        cert_sha256=str(i)*64, apk_size_bytes=len(data))
            (self.dir/f"meta-{key}.json").write_text(json.dumps(meta))

    def test_manifest(self):
        bundle.validate(*self.args)
        manifest = release_utils.build_update_manifest(
            tag="v3.0.1", version_name="3.0.1", version_code=30001, commit=self.sha[:7],
            prerelease=False, apps=release_utils.load_app_metadata(self.dir))
        (self.dir/"update-manifest.json").write_text(json.dumps(manifest))
        bundle.validate(*self.args, "v3.0.1")
        (self.dir/"SHA256SUMS.txt").write_text("")
        with self.assertRaises(ValueError):
            bundle.validate(*self.args, "v3.0.1")

    def test_wrong_metadata(self):
        file = self.dir/"meta-ink.json"
        meta = json.loads(file.read_text())
        for key, wrong in [("cert_sha256", ""), ("cert_sha256", "0"*64), ("app_key", "mc"),
                           ("commit", "other"), ("version_code", 30000), ("apk_size_bytes", 0)]:
            file.write_text(json.dumps({**meta, key: wrong}))
            with self.assertRaises(ValueError):
                bundle.validate(*self.args)

    def test_corrupt_and_missing(self):
        file = self.dir/"igng-ink-v3.0.1.apk"
        file.write_bytes(b"bad")
        with self.assertRaises(ValueError):
            bundle.validate(*self.args)
        file.unlink()
        with self.assertRaises(ValueError):
            bundle.validate(*self.args)
