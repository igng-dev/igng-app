"""Check the zipped device payload before exposing it as a sideloading asset."""
from __future__ import annotations

import plistlib
import re
import stat
import struct
import sys
import zipfile
from pathlib import Path

EXPECTED_BUNDLES = {"BBS": "net.igng.bbs", "MC": "net.igng.mcstatus", "Ink": "net.igng.ink"}
VERSION_RE = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+$")
FORBIDDEN_PARTS = {"_CodeSignature", "CodeResources", "SC_Info"}
FORBIDDEN_SUFFIXES = (".mobileprovision",)
NESTED_BUNDLE_SUFFIXES = (".app", ".appex", ".xpc")
LOCAL_PATH_MARKERS = (b"/Users/", b"/home/")


def _parts(name):
    if not name or "\x00" in name or "\\" in name:
        raise ValueError(f"Unsafe archive entry {name!r}")
    if name.startswith("/"):
        raise ValueError(f"Absolute archive entry {name!r}")
    is_dir = name.endswith("/")
    raw = name[:-1] if is_dir else name
    if not raw:
        raise ValueError(f"Invalid archive entry {name!r}")
    parts = raw.split("/")
    if any(part in ("", ".", "..") for part in parts):
        raise ValueError(f"Unsafe archive entry {name!r}")
    return parts, is_dir


def _check_entry(info, app):
    name = info.filename
    parts, is_dir = _parts(name)
    if parts[0] != "Payload":
        raise ValueError(f"Unexpected archive entry {name}")
    if len(parts) == 1:
        if not is_dir:
            raise ValueError(f"Unexpected Payload file {name}")
        return parts, is_dir
    if parts[1] != f"{app}.app":
        raise ValueError(f"Unexpected payload {name}")
    for part in parts[2:]:
        if part == "Payload" or part in FORBIDDEN_PARTS:
            raise ValueError(f"Forbidden archive entry {name}")
        if any(part.endswith(suffix) for suffix in FORBIDDEN_SUFFIXES):
            raise ValueError(f"Provisioning profile in archive: {name}")
        if any(part.endswith(suffix) for suffix in NESTED_BUNDLE_SUFFIXES):
            raise ValueError(f"Unexpected nested payload: {name}")
    mode = (info.external_attr >> 16) & 0xFFFF
    if mode:
        file_type = stat.S_IFMT(mode)
        if file_type == stat.S_IFLNK:
            raise ValueError(f"Unsafe symlink in archive: {name}")
        if file_type not in (0, stat.S_IFREG, stat.S_IFDIR):
            raise ValueError(f"Unsafe archive entry type: {name}")
        if is_dir and file_type == stat.S_IFREG:
            raise ValueError(f"Directory entry is a regular file: {name}")
        if not is_dir and file_type == stat.S_IFDIR:
            raise ValueError(f"File entry is a directory: {name}")
    return parts, is_dir


def _check_macho(data, app):
    if len(data) < 32:
        raise ValueError(f"{app} executable is truncated")
    magic = data[:4]
    if magic == b"\xcf\xfa\xed\xfe":
        endian = "<"
    elif magic == b"\xfe\xed\xfa\xcf":
        endian = ">"
    else:
        raise ValueError(f"{app} executable is not a 64-bit Mach-O")
    cputype, _subtype, filetype, ncmds, sizeofcmds, _flags, _reserved = struct.unpack_from(
        endian + "IIIIIII", data, 4)
    if cputype != 0x0100000C:
        raise ValueError(f"{app} executable is not arm64")
    if filetype != 2:
        raise ValueError(f"{app} executable is not MH_EXECUTE")
    offset = 32
    end = offset + sizeofcmds
    if end > len(data):
        raise ValueError(f"{app} executable has truncated load commands")
    for _ in range(ncmds):
        if offset + 8 > end:
            raise ValueError(f"{app} executable has truncated load commands")
        cmd, size = struct.unpack_from(endian + "II", data, offset)
        if size < 8 or offset + size > end:
            raise ValueError(f"{app} executable has invalid load command")
        if cmd == 0x1D:
            raise ValueError(f"Post-build code signature present in {app}")
        offset += size


def _contains_local_path(data):
    if any(marker in data for marker in LOCAL_PATH_MARKERS):
        return True
    home = bytes(Path.home())
    return len(home) > 4 and home in data


def verify(archive, app, bundle, version, build):
    if app not in EXPECTED_BUNDLES:
        raise ValueError(f"Unknown app scheme {app!r}")
    if EXPECTED_BUNDLES[app] != bundle:
        raise ValueError(f"{app} bundle id mismatch: {bundle!r}")
    if not VERSION_RE.fullmatch(version or ""):
        raise ValueError(f"Invalid planned version {version!r}")
    if not VERSION_RE.fullmatch(build or ""):
        raise ValueError(f"Invalid planned build {build!r}")
    prefix = f"Payload/{app}.app/"
    try:
        with zipfile.ZipFile(archive) as ipa:
            infos = ipa.infolist()
            if not infos:
                raise ValueError("Empty archive")
            seen = set()
            seen_casefold = set()
            names = set()
            for info in infos:
                name = info.filename
                parts, is_dir = _check_entry(info, app)
                canonical = "/".join(parts) + ("/" if is_dir else "")
                folded = canonical.casefold()
                if name in seen or canonical in seen or folded in seen_casefold:
                    raise ValueError(f"Duplicate archive entry {name}")
                seen.add(name)
                seen.add(canonical)
                seen_casefold.add(folded)
                names.add(name)
            for required in (prefix + "Info.plist", prefix + app):
                if required not in names:
                    raise ValueError(f"Missing required archive entry {required}")
            contents = {}
            for info in infos:
                name = info.filename
                _, is_dir = _check_entry(info, app)
                if is_dir:
                    continue
                try:
                    data = ipa.read(info)  # Validates the ZIP CRC.
                except (zipfile.BadZipFile, RuntimeError, NotImplementedError, EOFError) as exc:
                    raise ValueError(f"Corrupted archive entry {name}: {exc}") from exc
                if _contains_local_path(data):
                    raise ValueError(f"Local home path in {name}")
                if name in (prefix + "Info.plist", prefix + app):
                    contents[name] = data
            if set(contents) != {prefix + "Info.plist", prefix + app}:
                raise ValueError("Missing readable payload files")
            try:
                info = plistlib.loads(contents[prefix + "Info.plist"])
            except Exception as exc:
                raise ValueError(f"{app} invalid Info.plist: {exc}") from exc
            _check_macho(contents[prefix + app], app)
            executable_info = next(info_item for info_item in infos
                                   if info_item.filename == prefix + app)
            if not ((executable_info.external_attr >> 16) & 0o111):
                raise ValueError(f"{app} missing executable permission")
    except (zipfile.BadZipFile, zipfile.LargeZipFile, OSError, EOFError) as exc:
        raise ValueError(f"Corrupted or unreadable IPA: {exc}") from exc
    expected = {
        "CFBundleIdentifier": bundle,
        "CFBundleExecutable": app,
        "CFBundleShortVersionString": version,
        "CFBundleVersion": build,
        "CFBundleSupportedPlatforms": ["iPhoneOS"],
        "MinimumOSVersion": "17.4",
        "UIDeviceFamily": [1, 2],
        "OAuthClientID": f"igng_{app.lower()}_ios",
    }
    for key, value in expected.items():
        if info.get(key) != value:
            raise ValueError(f"{app} unexpected {key}")
    url_types = info.get("CFBundleURLTypes")
    if (not isinstance(url_types, list) or not url_types
            or any(not isinstance(item, dict) for item in url_types)
            or [item.get("CFBundleURLSchemes") for item in url_types] != [[bundle]]):
        raise ValueError(f"{app} unexpected callback scheme")
    if not any(item.get("CFBundleTypeRole") == "Editor" for item in url_types):
        raise ValueError(f"{app} unexpected callback role")


if __name__ == "__main__":
    if len(sys.argv) != 6:
        print("Usage: verify-ipa.py <ipa> <Scheme> <bundle-id> <version> <build>", file=sys.stderr)
        raise SystemExit(2)
    try:
        verify(*sys.argv[1:])
    except (ValueError, OSError, plistlib.InvalidFileException) as error:
        print(f"IPA verification failed: {error}", file=sys.stderr)
        raise SystemExit(1)
    print(f"Verified unsigned IPA: {sys.argv[1]}")
