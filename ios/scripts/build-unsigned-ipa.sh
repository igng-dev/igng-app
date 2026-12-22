#!/bin/bash
set -euo pipefail

cd "$(dirname "$0")/.."
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
scratch="${BUILD_SCRATCH_ROOT:-$HOME/.build}/igng-app/ios-native-p0"
case "${1:-all}" in
    all) apps=(BBS MC Ink) ;;
    bbs|BBS) apps=(BBS) ;;
    mc|MC) apps=(MC) ;;
    ink|Ink) apps=(Ink) ;;
    *) echo "Usage: $0 [bbs|mc|ink|all]" >&2; exit 2 ;;
esac
mkdir -p "$scratch/ipa"
python3 scripts/sync-design.py --check
stage=$(mktemp -d "$scratch/package.XXXXXXXX")
trap 'rm -rf "$stage"' EXIT

for app in "${apps[@]}"; do
    key=$(printf '%s' "$app" | tr '[:upper:]' '[:lower:]')
    bundle="net.igng.$key"
    if [[ "$app" == MC ]]; then bundle=net.igng.mcstatus; fi

    xcodebuild -project IGNG.xcodeproj -scheme "$app" -configuration Release \
        -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath "$scratch/Release" \
        CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build

    product="$scratch/Release/Build/Products/Release-iphoneos/$app.app"
    plist="$product/Info.plist"
    version=$(plutil -extract CFBundleShortVersionString raw "$plist")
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
    python3 scripts/verify-ipa.py "$stage/$archive" "$app" "$bundle" "$version"
    mv "$stage/$archive" "$scratch/ipa/$archive"
    printf 'Unsigned IPA for re-signing: %s\n' "$scratch/ipa/$archive"
done
