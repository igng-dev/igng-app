import hashlib
import json
import tempfile
import unittest
from pathlib import Path

import bundle
import release_utils

OK_POLICY = "c" * 64


class BundleModesTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)
        self.name = "3.0.1"
        self.code = 30001
        self.sha = "a" * 40
        self.tree = "b" * 40
        self.build = "300.1.1"
        self.certs = {}

    def populate(self, combined):
        for index, (key, package) in enumerate(bundle.PACKAGES.items()):
            filename = f"igng-{key}-v{self.name}.apk"
            data = (key * 7).encode()
            (self.dir / filename).write_bytes(data)
            cert = f"{index + 1:x}" * 64
            self.certs[key] = cert
            meta = {
                "commit": self.sha,
                "version_code": self.code,
                "app_key": key,
                "app_title": {"bbs": "IGNG BBS", "mc": "IGNG MC", "ink": "IGNG Ink"}[key],
                "app_id": package,
                "asset_name": filename,
                "apk_size_bytes": len(data),
                "apk_sha256": hashlib.sha256(data).hexdigest(),
                "cert_sha256": cert,
                "applinks_fp": "AA:BB",
                "keystore_format": "PKCS12",
            }
            (self.dir / f"meta-{key}.json").write_text(json.dumps(meta), encoding="utf-8")
        if combined:
            apps = {}
            for key, scheme in bundle.IOS_SCHEMES.items():
                filename = f"{key}-ios-v{self.name}.ipa"
                data = (key + "-ipa").encode()
                (self.dir / filename).write_bytes(data)
                apps[key] = {
                    "scheme": scheme,
                    "bundle_id": bundle.PACKAGES[key],
                    "asset_name": filename,
                    "version": self.name,
                    "build": self.build,
                    "size_bytes": len(data),
                    "sha256": hashlib.sha256(data).hexdigest(),
                    "unsigned": True,
                }
            evidence = {
                "schema_version": 1,
                "source_sha": self.sha,
                "tree": self.tree,
                "version_name": self.name,
                "build": self.build,
                "mode": "regression",
                "tests": "core,BBS-iPhone",
                "sdk": "iphoneos-26.5",
                "toolchain": "xcode-26.6",
                "policy": OK_POLICY,
                "schemes": ["BBS", "MC", "Ink"],
                "apps": apps,
            }
            (self.dir / "ios-evidence.json").write_text(
                json.dumps(evidence, indent=2), encoding="utf-8"
            )

    def write_manifest(self):
        manifest = release_utils.build_update_manifest(
            tag=f"v{self.name}",
            version_name=self.name,
            version_code=self.code,
            commit=self.sha[:7],
            prerelease=False,
            apps=release_utils.load_app_metadata(self.dir),
            published_at="2026-12-22T00:00:00Z",
        )
        (self.dir / "update-manifest.json").write_text(json.dumps(manifest), encoding="utf-8")
        return manifest

    def validate(self, combined, tag=None):
        return bundle.validate(self.dir, self.name, self.code, self.sha, tag, combined=combined)

    def test_combined_mode_six_binaries(self):
        self.populate(combined=True)
        records = self.validate(True)
        self.assertEqual(len(records), 6)
        sums = (self.dir / "SHA256SUMS.txt").read_text(encoding="utf-8").splitlines()
        self.assertEqual(len(sums), 6)
        names = {line.split("  ", 1)[1] for line in sums}
        self.assertEqual([line.split("  ", 1)[1] for line in sums], sorted(names))
        self.assertEqual(names, {
            "igng-bbs-v3.0.1.apk", "igng-mc-v3.0.1.apk", "igng-ink-v3.0.1.apk",
            "bbs-ios-v3.0.1.ipa", "mc-ios-v3.0.1.ipa", "ink-ios-v3.0.1.ipa",
        })
        for line in sums:
            digest, name = line.split("  ", 1)
            self.assertEqual(hashlib.sha256((self.dir / name).read_bytes()).hexdigest(), digest)
        manifest = self.write_manifest()
        self.assertEqual(set(manifest["apps"]), {"bbs", "mc", "ink"})
        self.assertEqual(manifest["apps"]["bbs"]["asset_name"], "igng-bbs-v3.0.1.apk")
        self.assertEqual(manifest["apps"]["mc"]["cert_sha256"], self.certs["mc"])
        self.assertNotIn("ipa", json.dumps(manifest))
        self.validate(True, tag="v3.0.1")

    def test_android_only_mode_three_binaries(self):
        self.populate(combined=False)
        records = self.validate(False)
        self.assertEqual(len(records), 3)
        sums = (self.dir / "SHA256SUMS.txt").read_text(encoding="utf-8").splitlines()
        self.assertEqual(len(sums), 3)
        names = {line.split("  ", 1)[1] for line in sums}
        self.assertEqual([line.split("  ", 1)[1] for line in sums], sorted(names))
        self.assertEqual(names, {
            "igng-bbs-v3.0.1.apk", "igng-mc-v3.0.1.apk", "igng-ink-v3.0.1.apk",
        })
        self.write_manifest()
        self.validate(False, tag="v3.0.1")

    def test_published_asset_sets_without_internal_metadata(self):
        for combined, expected in ((True, 6), (False, 3)):
            with self.subTest(combined=combined):
                for item in list(self.dir.iterdir()):
                    item.unlink()
                self.populate(combined=combined)
                self.validate(combined)
                self.write_manifest()
                for path in list(self.dir.glob("meta-*.json")) + [
                        self.dir / "ios-evidence.json"]:
                    if path.exists():
                        path.unlink()
                self.assertEqual(len(list(self.dir.iterdir())), expected + 2)
                self.validate(combined, tag="v3.0.1")

    def test_missing_asset_rejection(self):
        self.populate(combined=True)
        (self.dir / "bbs-ios-v3.0.1.ipa").unlink()
        with self.assertRaises(ValueError):
            self.validate(True)
        self.populate(combined=True)
        (self.dir / "igng-ink-v3.0.1.apk").unlink()
        with self.assertRaises(ValueError):
            self.validate(True)
        self.populate(combined=False)
        (self.dir / "meta-mc.json").unlink()
        with self.assertRaises(ValueError):
            self.validate(False)

    def test_swapped_and_extra_asset_rejection(self):
        self.populate(combined=True)
        bbs = (self.dir / "bbs-ios-v3.0.1.ipa").read_bytes()
        mc = (self.dir / "mc-ios-v3.0.1.ipa").read_bytes()
        (self.dir / "bbs-ios-v3.0.1.ipa").write_bytes(mc)
        (self.dir / "mc-ios-v3.0.1.ipa").write_bytes(bbs)
        with self.assertRaises(ValueError):
            self.validate(True)

        self.populate(combined=True)
        extra = self.dir / "extra-ios-v3.0.1.ipa"
        extra.write_bytes(b"extra")
        with self.assertRaises(ValueError):
            self.validate(True)
        extra.unlink()

        evidence_path = self.dir / "ios-evidence.json"
        evidence = json.loads(evidence_path.read_text())
        evidence["apps"]["bbs"], evidence["apps"]["mc"] = (
            evidence["apps"]["mc"], evidence["apps"]["bbs"])
        evidence_path.write_text(json.dumps(evidence))
        with self.assertRaises(ValueError):
            self.validate(True)

    def test_android_only_rejects_ipa(self):
        self.populate(combined=False)
        (self.dir / "bbs-ios-v3.0.1.ipa").write_bytes(b"ipa")
        with self.assertRaises(ValueError):
            self.validate(False)
        with self.assertRaises(ValueError):
            bundle.validate(self.dir, self.name, self.code, self.sha)

    def test_duplicate_manifest_or_evidence_json_rejected(self):
        self.populate(combined=True)
        evidence_path = self.dir / "ios-evidence.json"
        text = evidence_path.read_text()
        evidence_path.write_text(text.replace('"schema_version": 1,',
                                              '"schema_version": 1, "schema_version": 1,', 1))
        with self.assertRaises(ValueError):
            self.validate(True)

        self.populate(combined=True)
        self.validate(True)
        manifest = self.write_manifest()
        manifest_path = self.dir / "update-manifest.json"
        manifest_path.write_text(json.dumps(manifest).replace(
            '"apps": {', '"apps": {"bbs": {}, ', 1))
        with self.assertRaises(ValueError):
            self.validate(True, tag="v3.0.1")

    def test_checksum_file_verification(self):
        self.populate(combined=True)
        self.validate(True)
        self.write_manifest()
        sums_path = self.dir / "SHA256SUMS.txt"
        original = sums_path.read_text()
        lines = original.splitlines()
        malformed = {
            "duplicate": "\n".join([lines[0], lines[0], *lines[1:]]) + "\n",
            "swapped": "\n".join(list(reversed(lines))) + "\n",
            "removed": "\n".join(lines[:-1]) + "\n",
            "bad_digest": ("0" * 64 + lines[0][64:]) + "\n" + "\n".join(lines[1:]) + "\n",
            "wrong_name": lines[0].replace(".ipa", ".apk", 1) + "\n" + "\n".join(lines[1:]) + "\n",
        }
        for label, content in malformed.items():
            with self.subTest(label=label):
                sums_path.write_text(content, encoding="utf-8")
                with self.assertRaises(ValueError):
                    self.validate(True, tag="v3.0.1")
        sums_path.write_text(original, encoding="utf-8")
        self.validate(True, tag="v3.0.1")
        (self.dir / "igng-bbs-v3.0.1.apk").write_bytes(b"tampered")
        with self.assertRaises(ValueError):
            self.validate(True, tag="v3.0.1")

    def test_invalid_ios_evidence_fields(self):
        self.populate(combined=True)
        path = self.dir / "ios-evidence.json"
        original = json.loads(path.read_text())
        mutations = [
            {"source_sha": "d" * 40},
            {"version_name": "3.0.2"},
            {"build": "300.1.2"},
            {"policy": "short"},
            {"schemes": ["BBS", "MC"]},
            {"tests": ""},
            {"sdk": ""},
            {"apps": {k: v for k, v in original["apps"].items() if k != "ink"}},
        ]
        for mutation in mutations:
            with self.subTest(mutation=list(mutation)):
                data = dict(original)
                data.update(mutation)
                path.write_text(json.dumps(data))
                with self.assertRaises(ValueError):
                    self.validate(True)
        data = json.loads(json.dumps(original))
        data["apps"]["ink"]["unsigned"] = False
        path.write_text(json.dumps(data))
        with self.assertRaises(ValueError):
            self.validate(True)


if __name__ == "__main__":
    unittest.main()
