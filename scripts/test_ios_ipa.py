import importlib.util
import json
import os
import plistlib
import stat
import struct
import tempfile
import unittest
import warnings
import zipfile
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]


def _load(name, relative):
    spec = importlib.util.spec_from_file_location(name, ROOT / relative)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


verify_ipa = _load("verify_ipa", "ios/scripts/verify-ipa.py")
write_evidence = _load("write_evidence", "ios/scripts/write-evidence.py")
probe_module = _load("ios_probe", "ios/scripts/probe.py")
runner = _load("ios_runner", "ios/scripts/run-tests.py")
test_summary = _load("test_summary", "ios/scripts/test-summary.py")

BUNDLES = {"BBS": "net.igng.bbs", "MC": "net.igng.mcstatus", "Ink": "net.igng.ink"}


def macho(signed=False, cputype=0x0100000C):
    if signed:
        header = struct.pack("<IIIIIIII", 0xFEEDFACF, cputype, 0, 2, 1, 16, 0, 0)
        return header + struct.pack("<II", 0x1D, 16)
    return struct.pack("<IIIIIIII", 0xFEEDFACF, cputype, 0, 2, 0, 0, 0, 0)


def plist_bytes(app="BBS", bundle=None, version="3.26.3", build="326.3.1", overrides=None):
    bundle = bundle or BUNDLES[app]
    info = {
        "CFBundleIdentifier": bundle,
        "CFBundleExecutable": app,
        "CFBundleName": app,
        "CFBundleShortVersionString": version,
        "CFBundleVersion": build,
        "CFBundleSupportedPlatforms": ["iPhoneOS"],
        "MinimumOSVersion": "17.4",
        "UIDeviceFamily": [1, 2],
        "OAuthClientID": f"igng_{app.lower()}_ios",
        "CFBundleURLTypes": [{
            "CFBundleTypeRole": "Editor",
            "CFBundleURLSchemes": [bundle],
        }],
    }
    if overrides:
        info.update(overrides)
    return plistlib.dumps(info)


def zip_entry(name, data, mode):
    info = zipfile.ZipInfo(name)
    info.external_attr = mode << 16
    info.compress_type = zipfile.ZIP_DEFLATED
    return info, data


def make_ipa(path, app="BBS", bundle=None, version="3.26.3", build="326.3.1",
             plist_overrides=None, executable_mode=0o100755, executable=None,
             extra_entries=(), directory_entries=True, plist=None):
    bundle = bundle or BUNDLES[app]
    entries = []
    if directory_entries:
        entries.append(zip_entry("Payload/", b"", stat.S_IFDIR | 0o755))
        entries.append(zip_entry(f"Payload/{app}.app/", b"", stat.S_IFDIR | 0o755))
    entries.append(zip_entry(
        f"Payload/{app}.app/Info.plist",
        plist if plist is not None else plist_bytes(app, bundle, version, build, plist_overrides),
        stat.S_IFREG | 0o644,
    ))
    entries.append(zip_entry(
        f"Payload/{app}.app/{app}",
        executable if executable is not None else macho(),
        stat.S_IFREG | executable_mode,
    ))
    entries.extend(extra_entries)
    with zipfile.ZipFile(path, "w") as archive:
        for info, data in entries:
            archive.writestr(info, data)
    return path


class VerifyIpaTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)
        self.ipa = self.dir / "test.ipa"

    def verify(self, app="BBS", version="3.26.3", build="326.3.1"):
        return verify_ipa.verify(str(self.ipa), app, BUNDLES[app], version, build)

    def test_valid_all_schemes(self):
        for app in ("BBS", "MC", "Ink"):
            with self.subTest(app=app):
                make_ipa(self.ipa, app=app)
                self.verify(app)

    def test_corrupted_zip(self):
        self.ipa.write_bytes(b"not a zip")
        with self.assertRaises(ValueError):
            self.verify()
        make_ipa(self.ipa)
        data = self.ipa.read_bytes()
        self.ipa.write_bytes(data[: len(data) // 2])
        with self.assertRaises(ValueError):
            self.verify()

    def test_duplicate_entries(self):
        info = zip_entry("Payload/BBS.app/Info.plist",
                         plist_bytes(), stat.S_IFREG | 0o644)
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "dup.ipa"
            with warnings.catch_warnings():
                warnings.simplefilter("ignore")
                with zipfile.ZipFile(path, "w") as archive:
                    archive.writestr(info[0], plist_bytes())
                    archive.writestr(info[0], plist_bytes())
                    archive.writestr(zip_entry("Payload/BBS.app/BBS", macho(),
                                               stat.S_IFREG | 0o755)[0], macho())
            with self.assertRaises(ValueError):
                verify_ipa.verify(str(path), "BBS", BUNDLES["BBS"], "3.26.3", "326.3.1")

    def test_unsafe_links_and_paths(self):
        bad_entries = [
            zip_entry("Payload/BBS.app/link", b"/etc/passwd", stat.S_IFLNK | 0o777),
            zip_entry("Payload/BBS.app/../../evil", b"x", stat.S_IFREG | 0o644),
            zip_entry("/Payload/BBS.app/Info.plist", b"x", stat.S_IFREG | 0o644),
            zip_entry("Payload\\BBS.app\\Info.plist", b"x", stat.S_IFREG | 0o644),
            zip_entry("Payload/Other.app/Info.plist", b"x", stat.S_IFREG | 0o644),
            zip_entry("Payload/BBS.app/PlugIns/Other.app/Other", b"x", stat.S_IFREG | 0o644),
            zip_entry("Payload/BBS.app/Watch/Other.appex/Other", b"x", stat.S_IFREG | 0o644),
            zip_entry("Payload/BBS.app/Payload/Thing", b"x", stat.S_IFREG | 0o644),
        ]
        for entry in bad_entries:
            with self.subTest(entry=entry[0].filename):
                make_ipa(self.ipa, extra_entries=[entry])
                with self.assertRaises(ValueError):
                    self.verify()

    def test_stale_or_mismatched_version_and_build(self):
        make_ipa(self.ipa)
        for version, build in (("3.26.4", "326.3.1"), ("3.26.3", "326.3.2"),
                               ("", "326.3.1"), ("3.26.3", "")):
            with self.subTest(version=version, build=build):
                with self.assertRaises(ValueError):
                    self.verify(version=version, build=build)
        make_ipa(self.ipa, version="3.25.0")
        with self.assertRaises(ValueError):
            self.verify()
        make_ipa(self.ipa, build="325.0.1")
        with self.assertRaises(ValueError):
            self.verify()

    def test_swapped_app_metadata(self):
        make_ipa(self.ipa, app="BBS")
        with self.assertRaises(ValueError):
            verify_ipa.verify(str(self.ipa), "MC", BUNDLES["MC"], "3.26.3", "326.3.1")
        with self.assertRaises(ValueError):
            verify_ipa.verify(str(self.ipa), "BBS", BUNDLES["MC"], "3.26.3", "326.3.1")
        for key, value in (
            ("CFBundleIdentifier", BUNDLES["MC"]),
            ("CFBundleExecutable", "MC"),
            ("OAuthClientID", "igng_mc_ios"),
            ("CFBundleURLTypes", [{"CFBundleTypeRole": "Editor",
                                   "CFBundleURLSchemes": [BUNDLES["MC"]]}]),
        ):
            with self.subTest(key=key):
                make_ipa(self.ipa, plist_overrides={key: value})
                with self.assertRaises(ValueError):
                    self.verify()

    def test_signed_or_provisioned_fixtures_rejected(self):
        extras = [
            zip_entry("Payload/BBS.app/_CodeSignature/CodeResources", b"x", stat.S_IFREG | 0o644),
            zip_entry("Payload/BBS.app/embedded.mobileprovision", b"x", stat.S_IFREG | 0o644),
            zip_entry("Payload/BBS.app/SC_Info/BBS.sinf", b"x", stat.S_IFREG | 0o644),
        ]
        for entry in extras:
            with self.subTest(entry=entry[0].filename):
                make_ipa(self.ipa, extra_entries=[entry])
                with self.assertRaises(ValueError):
                    self.verify()
        make_ipa(self.ipa, executable=macho(signed=True))
        with self.assertRaises(ValueError):
            self.verify()

    def test_architecture_permissions_and_local_paths(self):
        make_ipa(self.ipa, executable=macho(cputype=0x01000007))
        with self.assertRaises(ValueError):
            self.verify()
        make_ipa(self.ipa, executable=b"not macho")
        with self.assertRaises(ValueError):
            self.verify()
        make_ipa(self.ipa, executable_mode=0o100644)
        with self.assertRaises(ValueError):
            self.verify()
        marker = "/" + "Users/" + "tester/"
        make_ipa(self.ipa, plist_overrides={"Leak": marker + "file"})
        with self.assertRaises(ValueError):
            self.verify()


class EvidenceTest(unittest.TestCase):
    def test_write_evidence(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            ipa_dir = root / "ipa"
            ipa_dir.mkdir()
            for key, scheme in (("bbs", "BBS"), ("mc", "MC"), ("ink", "Ink")):
                (ipa_dir / f"{key}-ios-v3.26.3.ipa").write_bytes(key.encode() * 4)
            out = root / "artifact"
            evidence = write_evidence.build_evidence(
                ipa_dir=ipa_dir, out_dir=out, source_sha="a" * 40, tree="b" * 40,
                version="3.26.3", build="326.3.1", mode="regression",
                schemes_text="BBS,MC,Ink", tests="core,BBS-iPhone",
                sdk="iphoneos-26.5", toolchain="xcode-26.6", policy="c" * 64,
            )
            self.assertEqual(set(evidence["apps"]), {"bbs", "mc", "ink"})
            self.assertEqual(evidence["apps"]["bbs"]["asset_name"], "bbs-ios-v3.26.3.ipa")
            self.assertEqual(evidence["apps"]["mc"]["bundle_id"], "net.igng.mcstatus")
            self.assertTrue((out / "ios-evidence.json").is_file())
            self.assertTrue((out / "bbs-ios-v3.26.3.ipa").is_file())
            with self.assertRaises(ValueError):
                write_evidence.build_evidence(
                    ipa_dir=ipa_dir, out_dir=root / "bad", source_sha="a" * 40,
                    tree="b" * 40, version="3.26.3", build="326.3.2", mode="regression",
                    schemes_text="BBS,MC,Ink", tests="core",
                    sdk="iphoneos-26.5", toolchain="xcode-26.6", policy="c" * 64,
                )
            (ipa_dir / "ink-ios-v3.26.3.ipa").unlink()
            with self.assertRaises(ValueError):
                write_evidence.build_evidence(
                    ipa_dir=ipa_dir, out_dir=root / "missing", source_sha="a" * 40,
                    tree="b" * 40, version="3.26.3", build="326.3.1", mode="regression",
                    schemes_text="BBS,MC,Ink", tests="core",
                    sdk="iphoneos-26.5", toolchain="xcode-26.6", policy="c" * 64,
                )


class IosCiHelpersTest(unittest.TestCase):
    def test_pve1_runners_do_not_shut_down_each_others_simulators(self):
        devices = [((26, 5), "runtime", {"name": family, "udid": f"{family}-{index}"})
                   for family in ("iPhone", "iPad") for index in range(3)]
        pick = probe_module.simulator_for_runner
        for family in ("iPhone", "iPad"):
            for index, name in enumerate(("hosted", "pve1-macos-igng-1", "pve1-macos-igng-2")):
                self.assertEqual(pick(devices, family, name), ((26, 5), f"{family}-{index}"))
            self.assertEqual(pick(devices, family, "pve1-macos-igng-3"), (None, ""))

    def test_device_sdk_probe_does_not_require_a_simulator(self):
        with tempfile.TemporaryDirectory() as tmp:
            result = Path(tmp) / "ipa-probe.json"
            xcode = (tmp, "Xcode 26.6", {})
            replies = {
                "--show-sdk-version": "27.0",
                "--show-sdk-path": tmp,
                "-showdestinations": "platform:iOS, name:Any iOS Device",
                "iphoneos": "SDKROOT = iphoneos27.0",
            }
            with patch.object(probe_module, "select_developer_dir", return_value=xcode), \
                    patch.object(probe_module, "run", side_effect=lambda cmd, env: (0, replies[cmd[-1]])):
                probe_module.probe(result, [])
            data = json.loads(result.read_text())
            self.assertEqual(data["sdk"], "iphoneos-27.0")
            self.assertEqual(data["simulator_runtime"], "")

    def test_workflow_checks_shards_before_switching_to_device_sdk(self):
        workflow = (ROOT / ".github/workflows/ios.yml").read_text()
        producer = workflow.split("\n  ios_official:", 1)[1].split("\n  ios_gate:", 1)[0]
        collect, package = producer.split("python3 ios/scripts/run-tests.py collect")
        self.assertIn("DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer", collect)
        self.assertNotIn("xcode-ios27-env.sh", collect)
        self.assertIn("source /usr/local/etc/xcode-ios27-env.sh", package)
        probe = next(line for line in package.splitlines() if "python3 ios/scripts/probe.py" in line)
        self.assertNotIn("--families", probe)
        self.assertIn('IOS_SDK="$IOS_SDK+package-$package_sdk"', package)

    def test_probe_failure_classification(self):
        for text in (
            "xcode-select: error: tool 'xcodebuild' requires Xcode",
            "Unable to find a destination matching the provided destination specifier",
            "No available simulator runtime",
            "The runner has lost communication with the server",
            "CoreSimulatorService connection invalid",
        ):
            self.assertEqual(probe_module.classify_probe_failure(text), "infra_retryable")
        self.assertEqual(probe_module.classify_probe_failure("CompileSwift failed"), "hard")

    def test_swift_final_run_counts_not_cases(self):
        parse = test_summary.parse_counts
        self.assertEqual(parse("✔ Test run with 0 tests in 0 suites passed"), (0, 0))
        self.assertEqual(parse("✔ Test run with 1 test in 1 suite passed"), (1, 0))
        self.assertEqual(parse("✘ Test run with 2 tests in 0 suites failed"), (2, 1))
        self.assertEqual(parse("✔ Test one passed after 1s\n✔ Test run with 0 tests passed"), (0, 0))
        self.assertEqual(parse("Executed 1 test, with 0 failures\n✔ Test run with 0 tests passed"), (1, 0))
        self.assertEqual(parse("Executed 0 tests, with 0 failures\n✔ Test run with 3 tests passed"), (3, 0))
        self.assertEqual(parse("✔ Test one passed after 1s\n✘ Test two failed after 1s"), (2, 1))

    def test_shard_proof_requires_positive_unique_matching_groups(self):
        with tempfile.TemporaryDirectory() as tmp, patch.dict(os.environ, {
            "SOURCE_SHA": "a" * 40, "TREE": "b" * 40, "IOS_TOOLCHAIN": "xcode", "IOS_SDK": "sdk"
        }):
            root = Path(tmp)
            out = root / "out"
            source = root / "source.json"
            source.write_text(json.dumps(runner.provenance()))
            path = root / "test-summary.json"
            for tests, failures in ((0, 0), (1, 1)):
                test_summary.update_summary(root, "core", tests, failures)
                with self.assertRaises(ValueError):
                    runner.collect([path], out, ["core"])
            test_summary.update_summary(root, "core", 3, 0)
            for paths, groups in (([path], ["core", "Ink-UIKit"]), ([path, path], ["core"]),
                                  ([path], ["other"])):
                with self.assertRaises(ValueError):
                    runner.collect(paths, out, groups)
            runner.collect([path], out, ["core"])
            self.assertEqual((out / "tests.txt").read_text().strip(), "core")
            for mismatch in ({"TREE": "c" * 40}, {"IOS_SDK": "iphoneos-27.0"}):
                source.write_text(json.dumps({**runner.provenance(), **mismatch}))
                with self.assertRaises(ValueError):
                    runner.collect([path], out, ["core"])

    def test_test_summary_counts_and_sanitizes(self):
        xctest_log = (
            "Test Case '-[BBSTests.ShellTests testInstalledIdentityAndCallback]' passed "
            "(0.01 seconds).\n"
            "Executed 1 test, with 0 failures (0 unexpected) in 0.01 (0.02) seconds\n"
        )
        self.assertEqual(test_summary.parse_counts(xctest_log), (1, 0))
        swift_log = "✔ Test callbacks passed after 0.01 seconds\nTest run with 8 tests passed\n"
        self.assertEqual(test_summary.parse_counts(swift_log), (8, 0))
        failing = "Test Case '-[BBSTests.ShellTests testX]' failed\nExecuted 1 test, with 1 failure\n"
        self.assertEqual(test_summary.parse_counts(failing), (1, 1))
        self.assertEqual(test_summary.parse_counts("no tests\n"), (0, 0))
        marker = "/" + "Users/" + "tester/" + "file\n"
        sanitized = test_summary.sanitize(marker)
        self.assertNotIn("tester", sanitized)
        self.assertIn("<user>", sanitized)


if __name__ == "__main__":
    unittest.main()
