"""Validate release assets before publishing or after downloading a release."""
from __future__ import annotations

import hashlib
import json
import re
import sys
from pathlib import Path

from release_utils import ios_build_number

PACKAGES = {"bbs": "net.igng.bbs", "mc": "net.igng.mcstatus", "ink": "net.igng.ink"}
IOS_SCHEMES = {"bbs": "BBS", "mc": "MC", "ink": "Ink"}
IOS_EVIDENCE_FILE = "ios-evidence.json"


def _load_json(path):
    def reject_duplicates(pairs):
        obj = {}
        for key, value in pairs:
            if key in obj:
                raise ValueError(f"Duplicate JSON key {key!r} in {path.name}")
            obj[key] = value
        return obj

    try:
        return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=reject_duplicates)
    except json.JSONDecodeError as exc:
        raise ValueError(f"Invalid JSON in {path.name}: {exc}") from exc


def expected_assets(name, combined=False):
    apks = {key: f"igng-{key}-v{name}.apk" for key in PACKAGES}
    ipas = {key: f"{key}-ios-v{name}.ipa" for key in PACKAGES} if combined else {}
    return apks, ipas


def _validate_ios_evidence(directory, name, code, sha, ipas, require_evidence=True):
    evidence_path = directory / IOS_EVIDENCE_FILE
    if not evidence_path.is_file():
        if require_evidence:
            raise ValueError("Missing iOS evidence")
        # Published assets only carry the six binaries, checksum list and
        # Android manifest. Bind each IPA name to its actual digest so the
        # checksum verification below still rejects missing/swapped files.
        records = {}
        for filename in ipas.values():
            path = directory / filename
            if not path.is_file():
                raise ValueError(f"Missing iOS IPA {filename}")
            data = path.read_bytes()
            if not data:
                raise ValueError(f"Empty iOS IPA {filename}")
            records[filename] = hashlib.sha256(data).hexdigest()
        return records
    evidence = _load_json(evidence_path)
    expected_build = ios_build_number(code)
    if evidence.get("schema_version") != 1:
        raise ValueError("Unsupported iOS evidence schema")
    if evidence.get("source_sha") != sha:
        raise ValueError("iOS evidence source commit mismatch")
    if evidence.get("version_name") != name:
        raise ValueError("iOS evidence version mismatch")
    if evidence.get("build") != expected_build:
        raise ValueError("iOS evidence build mismatch")
    if not re.fullmatch(r"[0-9a-f]{40}", str(evidence.get("tree", ""))):
        raise ValueError("Invalid iOS evidence tree")
    if evidence.get("mode") not in ("verify", "regression", "package"):
        raise ValueError("Invalid iOS evidence mode")
    if not isinstance(evidence.get("tests"), str) or not evidence["tests"].strip():
        raise ValueError("Missing iOS test evidence")
    if not re.fullmatch(r"[0-9a-f]{64}", str(evidence.get("policy", ""))):
        raise ValueError("Invalid iOS check policy digest")
    for field in ("sdk", "toolchain"):
        value = evidence.get(field)
        if not isinstance(value, str) or not re.fullmatch(r"[A-Za-z0-9._:+/-]+", value):
            raise ValueError(f"Invalid iOS evidence {field}")
    schemes = evidence.get("schemes")
    if (not isinstance(schemes, list) or len(schemes) != len(set(schemes))
            or set(schemes) != set(IOS_SCHEMES.values())):
        raise ValueError("Unexpected iOS evidence schemes")
    apps = evidence.get("apps")
    if not isinstance(apps, dict) or set(apps) != set(PACKAGES):
        raise ValueError("Incomplete or unexpected iOS evidence")
    records = {}
    for key, filename in ipas.items():
        item = apps.get(key)
        if not isinstance(item, dict):
            raise ValueError(f"Missing iOS metadata for {key}")
        expected = {
            "scheme": IOS_SCHEMES[key],
            "bundle_id": PACKAGES[key],
            "asset_name": filename,
            "version": name,
            "build": expected_build,
            "unsigned": True,
        }
        for field, value in expected.items():
            if item.get(field) != value:
                raise ValueError(f"Incorrect iOS metadata for {filename} ({field})")
        path = directory / filename
        if not path.is_file():
            raise ValueError(f"Missing iOS IPA {filename}")
        data = path.read_bytes()
        digest = hashlib.sha256(data).hexdigest()
        if not data or item.get("size_bytes") != len(data) or item.get("sha256") != digest:
            raise ValueError(f"Incorrect iOS metadata for {filename}")
        records[filename] = digest
    return records


def validate(directory, name, code, sha, tag=None, combined=None):
    directory = Path(directory)
    if combined is None:
        combined = any(directory.glob("*.ipa"))
    apks, ipas = expected_assets(name, combined)
    actual_apks = {path.name for path in directory.glob("*.apk")}
    if actual_apks != set(apks.values()):
        raise ValueError("Missing or unexpected release APK")
    actual_ipas = {path.name for path in directory.glob("*.ipa")}
    if combined:
        if actual_ipas != set(ipas.values()):
            raise ValueError("Missing or unexpected release IPA")
    elif actual_ipas:
        raise ValueError("Unexpected iOS IPA in Android-only release")

    manifest = None
    if tag:
        manifest_path = directory / "update-manifest.json"
        if not manifest_path.is_file():
            raise ValueError("Missing update manifest")
        manifest = _load_json(manifest_path)
        if (manifest.get("tag"), manifest.get("version_name"), manifest.get("version_code")) != (
                tag, name, code):
            raise ValueError("Release version mismatch")
        if (not isinstance(manifest.get("commit"), str)
                or not re.fullmatch("[a-f0-9]{7,40}", manifest["commit"])
                or not sha.startswith(manifest["commit"])):
            raise ValueError("Release commit mismatch")
        if not isinstance(manifest.get("apps"), dict) or set(manifest["apps"]) != set(PACKAGES):
            raise ValueError("Incomplete manifest")
    else:
        if {path.name for path in directory.glob("meta-*.json")} != {
                f"meta-{key}.json" for key in PACKAGES}:
            raise ValueError("Incomplete application metadata")

    certs = set()
    records = {}
    for key, filename in apks.items():
        path = directory / filename
        if not path.is_file():
            raise ValueError(f"Missing release APK {filename}")
        data = path.read_bytes()
        digest = hashlib.sha256(data).hexdigest()
        size = len(data)
        if tag:
            item = manifest["apps"][key]
            if not isinstance(item, dict):
                raise ValueError(f"Incorrect metadata for {filename}")
            actual = (item.get("package_name"), item.get("asset_name"),
                      item.get("size_bytes"), item.get("sha256"))
        else:
            item = _load_json(directory / f"meta-{key}.json")
            if (item.get("app_key"), item.get("commit"), item.get("version_code")) != (
                    key, sha, code):
                raise ValueError(f"{key} from a different build")
            actual = (item.get("app_id"), item.get("asset_name"),
                      item.get("apk_size_bytes"), item.get("apk_sha256"))
        if not size or actual != (PACKAGES[key], filename, size, digest):
            raise ValueError(f"Incorrect metadata for {filename}")
        cert = item.get("cert_sha256")
        if (not isinstance(cert, str) or not re.fullmatch("[0-9a-f]{64}", cert)
                or cert in certs):
            raise ValueError(f"Missing, invalid or shared signing certificate for {key}")
        certs.add(cert)
        records[filename] = digest

    if combined:
        records.update(_validate_ios_evidence(
            directory, name, code, sha, ipas, require_evidence=not bool(tag)))

    expected = "".join(f"{digest}  {asset}\n" for asset, digest in sorted(records.items()))
    sums = directory / "SHA256SUMS.txt"
    if tag:
        if not sums.is_file() or sums.read_text(encoding="utf-8") != expected:
            raise ValueError("Invalid checksum list")
    else:
        sums.write_text(expected, encoding="utf-8")
    return records


if __name__ == "__main__":
    arguments = list(sys.argv[1:])
    combined_mode = None
    if "--combined" in arguments:
        combined_mode = True
        arguments.remove("--combined")
    if "--android-only" in arguments:
        if combined_mode:
            raise SystemExit("Cannot combine --combined and --android-only")
        combined_mode = False
        arguments.remove("--android-only")
    if len(arguments) not in (4, 5):
        raise SystemExit(
            "Usage: bundle.py <dir> <version> <version_code> <commit> [tag] "
            "[--combined|--android-only]"
        )
    folder, version_name, version_code, commit, *tags = arguments
    validate(Path(folder), version_name, int(version_code), commit,
             tags[0] if tags else None, combined=combined_mode)
