"""Check the zipped device payload before exposing it as a sideloading asset."""
import plistlib
import sys
import zipfile
from pathlib import Path


def verify(archive, app, bundle, version):
    prefix = f"Payload/{app}.app/"
    with zipfile.ZipFile(archive) as ipa:
        for name in ipa.namelist():
            if name != "Payload/" and not name.startswith(prefix):
                raise ValueError(f"Unexpected archive entry {name}")
            if ".." in Path(name).parts or "_CodeSignature" in name or name.endswith(".mobileprovision"):
                raise ValueError(f"Forbidden archive entry {name}")
            data = ipa.read(name)  # Also validates CRC.
            if any(path in data for path in (b"/Users/", b"/home/", bytes(Path.home()))):
                raise ValueError(f"Local home path in {name}")
        info = plistlib.loads(ipa.read(prefix + "Info.plist"))
        expected = {
            "CFBundleIdentifier": bundle,
            "CFBundleExecutable": app,
            "CFBundleShortVersionString": version,
            "CFBundleSupportedPlatforms": ["iPhoneOS"],
            "MinimumOSVersion": "17.4",
            "UIDeviceFamily": [1, 2],
            "OAuthClientID": f"igng_{app.lower()}_ios",
        }
        for key, value in expected.items():
            if info.get(key) != value:
                raise ValueError(f"{app} unexpected {key}")
        if [item["CFBundleURLSchemes"] for item in info["CFBundleURLTypes"]] != [[bundle]]:
            raise ValueError(f"{app} unexpected callback scheme")
        if not (ipa.getinfo(prefix + app).external_attr >> 16) & 0o111:
            raise ValueError(f"{app} missing executable permission")


if __name__ == "__main__":
    verify(*sys.argv[1:])
