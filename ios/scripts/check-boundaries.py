"""Verify the SwiftPM and Xcode dependency boundaries for the three apps."""
import json
import re
import subprocess
from pathlib import Path

ios = Path(__file__).resolve().parents[1]
apps = ("BBS", "MC", "Ink")


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def check_imports(root, allowed):
    for source in root.rglob("*.swift"):
        imports = set(re.findall(r"\bimport\s+(IGNG\w+)", source.read_text()))
        require(imports <= allowed, f"{source.name} imports {imports - allowed}")


def check_package(name):
    path = ios / "Packages" / name
    manifest = json.loads(subprocess.check_output(["swift", "package", "--package-path", path, "dump-package"]))
    expected = [] if name == "Core" else [ios / "Packages/Core"]
    dependencies = [Path(item["fileSystem"][0]["path"]) for item in manifest["dependencies"]]
    require(dependencies == expected, f"{name} must depend only on {expected}")
    require(any(p["platformName"] == "ios" and p["version"] == "17.4"
                for p in manifest["platforms"]), f"{name} deployment target changed")
    check_imports(path / "Sources", {"IGNGCore", f"IGNG{name}"})


def check_project():
    project = ios / "IGNG.xcodeproj/project.pbxproj"
    objects = json.loads(subprocess.check_output(["plutil", "-convert", "json", "-o", "-", project]))["objects"]
    targets = {obj["name"]: obj for obj in objects.values()
               if obj.get("productType") == "com.apple.product-type.application"}
    require(set(targets) == set(apps), "Unexpected app targets")
    for app, target in targets.items():
        allowed = {"IGNGCore", f"IGNG{app}"}
        check_imports(ios / "Apps" / app, allowed)
        products = {objects[ref]["productName"] for ref in target["packageProductDependencies"]}
        require(products == allowed, f"{app} unexpected package dependencies {products}")
        require(not target["dependencies"], f"{app} must build independently")
        for phase in target["buildPhases"]:
            for ref in objects[phase]["files"]:
                file = objects[ref]
                if "productRef" in file:
                    require(objects[file["productRef"]]["productName"] in allowed, f"{app} links another domain")
                else:
                    path = objects[file["fileRef"]]["path"]
                    require(path.startswith(f"Apps/{app}/"), f"{app} includes {path}")


if __name__ == "__main__":
    for package in ("Core", *apps):
        check_package(package)
    check_project()
    print("SwiftPM and Xcode app boundaries passed")
