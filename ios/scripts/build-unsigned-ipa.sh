#!/bin/bash
set -euo pipefail

cd "$(dirname "$0")/.."
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"

# BUILD_SCRATCH_ROOT is the per-run scratch root. Never reuse the historical
# fixed suffix or stale IPAs from an earlier run could be collected.
if [[ -n "${BUILD_SCRATCH_ROOT:-}" ]]; then
    scratch="$BUILD_SCRATCH_ROOT"
else
    run_id="${GITHUB_RUN_ID:-$(date -u +%Y%m%dT%H%M%SZ)-$$}"
    attempt="${GITHUB_RUN_ATTEMPT:-1}"
    scratch="$HOME/.build/igng-app/ios-native-p0/run-${run_id}-${attempt}"
fi
if [[ "$scratch" != /* || "$scratch" == "/" ]]; then
    echo "Refusing unsafe BUILD_SCRATCH_ROOT=$scratch" >&2
    exit 2
fi

apps=()
add_app() {
    local candidate="$1" existing
    for existing in "${apps[@]:-}"; do
        [[ "$existing" == "$candidate" ]] && return 0
    done
    apps+=("$candidate")
}
if [[ $# -eq 0 ]]; then
    set -- all
fi
for arg in "$@"; do
    case "$arg" in
        all) add_app BBS; add_app MC; add_app Ink ;;
        bbs|BBS) add_app BBS ;;
        mc|MC) add_app MC ;;
        ink|Ink) add_app Ink ;;
        *) echo "Usage: $0 [bbs|mc|ink|all]..." >&2; exit 2 ;;
    esac
done
if [[ "${#apps[@]}" -eq 0 ]]; then
    echo "No iOS apps selected" >&2
    exit 2
fi

python3 scripts/sync-design.py --check

version_file="Config/Version.xcconfig"
planned_version=$(awk -F' = ' '/^MARKETING_VERSION = /{print $2; exit}' "$version_file")
build_sequence=$(awk -F' = ' '/^IOS_BUILD_SEQUENCE = /{print $2; exit}' "$version_file")
planned_build=$(awk -F' = ' '/^CURRENT_PROJECT_VERSION = /{print $2; exit}' "$version_file")
planned_build="${planned_build//\$\(IOS_BUILD_SEQUENCE\)/${build_sequence}}"
if [[ ! "$planned_version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ || ! "$planned_build" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "Invalid planned iOS version/build in $version_file: version=$planned_version build=$planned_build" >&2
    exit 1
fi

mkdir -p "$scratch"
out="$scratch/ipa"
# Start from a clean output directory inside this run root.
rm -rf -- "$out"
mkdir -p "$out"
stage=$(mktemp -d "$scratch/package.XXXXXXXX")
trap 'rm -rf "$stage"' EXIT

for app in "${apps[@]}"; do
    key=$(printf '%s' "$app" | tr '[:upper:]' '[:lower:]')
    bundle="net.igng.$key"
    if [[ "$app" == MC ]]; then bundle=net.igng.mcstatus; fi

    # Standalone Swift 6.4 does not enable cross-import overlays by default.
    # PhotosUI + SwiftUI require the overlay for PhotosPicker and PhotosPickerItem.
    xcodebuild -project IGNG.xcodeproj -scheme "$app" -configuration Release \
        -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath "$scratch/Release" \
        'OTHER_SWIFT_FLAGS=$(inherited) -Xfrontend -enable-cross-import-overlays' \
        CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build

    product="$scratch/Release/Build/Products/Release-iphoneos/$app.app"
    plist="$product/Info.plist"
    version=$(plutil -extract CFBundleShortVersionString raw "$plist")
    build=$(plutil -extract CFBundleVersion raw "$plist")
    if [[ "$version" != "$planned_version" || "$build" != "$planned_build" ]]; then
        echo "$app version/build mismatch: built $version/$build, planned $planned_version/$planned_build" >&2
        exit 1
    fi
    [[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
    [[ $(plutil -extract CFBundleIdentifier raw "$plist") == "$bundle" ]]
    [[ $(plutil -extract CFBundleURLTypes.0.CFBundleURLSchemes.0 raw "$plist") == "$bundle" ]]
    [[ $(plutil -extract OAuthClientID raw "$plist") == "igng_${key}_ios" ]]
    xcrun lipo "$product/$app" -verify_arch arm64
    if codesign -d "$product" 2>/dev/null || \
       [[ -n $(find "$product" \( -name _CodeSignature -o -name '*.mobileprovision' \) -print -quit) ]]; then
        echo "Unexpected signature or provisioning profile in $app" >&2
        exit 1
    fi

    archive="$key-ios-v$version.ipa"
    payload="$stage/$app/Payload/$app.app"
    mkdir -p "$stage/$app/Payload"
    ditto --norsrc "$product" "$payload"
    # A plain Release build can retain absolute object paths in the Mach-O symbol table.
    xcrun strip -S -x "$payload/$app"
    (cd "$stage/$app" && zip -qryX "$stage/$archive" Payload)
    python3 scripts/verify-ipa.py "$stage/$archive" "$app" "$bundle" "$planned_version" "$planned_build"
    mv "$stage/$archive" "$out/$archive"
    printf 'Unsigned IPA for re-signing: %s\n' "$out/$archive"
done
