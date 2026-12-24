#!/bin/bash
# Builds the app and puts it in app/, where installed apps look for a newer version. Then commit and push.
# Usage: release.sh SIGNING_FOLDER   (first raise versionCode and versionName in AndroidManifest.xml)
set -euo pipefail
cd "$(dirname "$0")"
bash build.sh "$1"
CODE=$(grep -o 'versionCode="[0-9]*"' AndroidManifest.xml | grep -o '[0-9]*')
NAME=$(grep -o 'versionName="[0-9.]*"' AndroidManifest.xml | grep -o '[0-9.]*')
mkdir -p ../app
if [ -f ../app/version.json ] && [ "$(python3 -c 'import json;print(json.load(open("../app/version.json"))["code"])')" -ge "$CODE" ]; then
  echo "versionCode $CODE is already released: raise it first" >&2; exit 1
fi
rm -f ../app/khabri-*.apk
cp khabri.apk "../app/khabri-$NAME.apk"
printf '{"code": %s, "name": "%s", "file": "khabri-%s.apk", "sha256": "%s"}\n' "$CODE" "$NAME" "$NAME" "$(sha256sum khabri.apk | cut -d' ' -f1)" > ../app/version.json
cat ../app/version.json
