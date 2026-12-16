"""Validate release assets before publishing or after downloading a release."""
from __future__ import annotations

import hashlib
import json
import re
import sys
from pathlib import Path

PACKAGES = {"bbs": "net.igng.bbs", "mc": "net.igng.mcstatus", "ink": "net.igng.ink"}


def validate(directory, name, code, sha, tag=None):
    files = {key: f"igng-{key}-v{name}.apk" for key in PACKAGES}
    if {p.name for p in directory.glob("*.apk")} != set(files.values()):
        raise ValueError("Missing or unexpected release APK")
    records = {}
    if tag:
        manifest = json.loads((directory / "update-manifest.json").read_text())
        if (manifest["tag"], manifest["version_name"], manifest["version_code"]) != (tag, name, code):
            raise ValueError("Release version mismatch")
        if not re.fullmatch("[a-f0-9]{7,40}", manifest["commit"]) or not sha.startswith(manifest["commit"]):
            raise ValueError("Release commit mismatch")
        if set(manifest["apps"]) != set(files):
            raise ValueError("Incomplete manifest")
    else:
        if {p.name for p in directory.glob("meta-*.json")} != {f"meta-{k}.json" for k in files}:
            raise ValueError("Incomplete application metadata")
    certs = set()
    for key, filename in files.items():
        path = directory / filename
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        size = path.stat().st_size
        if tag:
            item = manifest["apps"][key]
            actual = (item["package_name"], item["asset_name"], item["size_bytes"], item["sha256"])
        else:
            item = json.loads((directory / f"meta-{key}.json").read_text())
            if (item["app_key"], item["commit"], item["version_code"]) != (key, sha, code):
                raise ValueError(f"{key} from a different build")
            actual = (item["app_id"], item["asset_name"], item["apk_size_bytes"], item["apk_sha256"])
        if not size or actual != (PACKAGES[key], filename, size, digest):
            raise ValueError(f"Incorrect metadata for {filename}")
        cert = item["cert_sha256"]
        if not re.fullmatch("[0-9a-f]{64}", cert) or cert in certs:
            raise ValueError(f"Missing, invalid or shared signing certificate for {key}")
        certs.add(cert)
        records[filename] = digest
    expected = "".join(f"{digest}  {asset}\n" for asset, digest in sorted(records.items()))
    sums = directory / "SHA256SUMS.txt"
    if tag:
        if sums.read_text() != expected:
            raise ValueError("Invalid checksum list")
    else:
        sums.write_text(expected)


if __name__ == "__main__":
    folder, version, version_code, commit, *tags = sys.argv[1:]
    validate(Path(folder), version, int(version_code), commit, *tags)
