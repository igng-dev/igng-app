#!/usr/bin/env bash
# Common verification for both unsigned CI builds and the actual signed release file.
set -euo pipefail
app=$1
case "$app" in
  bbs) id=net.igng.bbs ;;
  mc) id=net.igng.mcstatus ;;
  ink) id=net.igng.ink ;;
  *) exit 2 ;;
esac
if [[ $# -eq 2 ]]; then
  apk=$2
else
  files=("apps/$app/build/outputs/apk/release/"*.apk)
  test "${#files[@]}" -eq 1
  apk=${files[0]}
fi
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -n 1)
name=$(sed -n 's/^IGNG_APP_VERSION_NAME=//p' gradle.properties)
code=$(sed -n 's/^IGNG_APP_VERSION_CODE=//p' gradle.properties)
badging=$("$tools/aapt2" dump badging "$apk" | awk '/^package:/ && !seen++ {print}')
echo "$badging"
grep -Fq "name='$id'" <<< "$badging"
grep -Fq "versionName='$name'" <<< "$badging"
grep -Fq "versionCode='$code'" <<< "$badging"
python3 scripts/verify-release-dex.py --app "$app" "$apk" --dexdump "$tools/dexdump"
