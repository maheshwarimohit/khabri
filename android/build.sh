#!/bin/bash
# Builds khabri.apk. Needs: apt-get install aapt apksigner zipalign dalvik-exchange, and a JDK.
# Usage: build.sh SIGNING_FOLDER   (khabri.jks and password.txt; never put these in the public repository)
set -euo pipefail
cd "$(dirname "$0")"
SIGN=$1; V=14-robolectric-10818077; JAR=lib/android-all-$V.jar
mkdir -p lib; [ -f $JAR ] || curl -fsSo $JAR https://repo1.maven.org/maven2/org/robolectric/android-all/$V/android-all-$V.jar
rm -rf out assets; mkdir -p out/gen out/classes assets
cp ../index.html ../data.json assets/
aapt package -f -m -J out/gen -M AndroidManifest.xml -S res -A assets -I $JAR -0 arsc -F out/raw.apk
javac -nowarn --release 8 -cp $JAR -d out/classes $(find src out/gen -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output=out/classes.dex out/classes
(cd out && aapt add raw.apk classes.dex)
zipalign -f 4 out/raw.apk out/aligned.apk
apksigner sign --ks "$SIGN/khabri.jks" --ks-pass "file:$SIGN/password.txt" --out khabri.apk out/aligned.apk
apksigner verify --verbose khabri.apk | grep -E 'Verif|v[123] scheme'
