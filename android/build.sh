#!/bin/bash
# Builds khabri.apk. Needs: apt-get install aapt apksigner zipalign, and a JDK.
# Usage: build.sh SIGNING_FOLDER   (khabri.jks and password.txt; never put these in the public repository)
set -euo pipefail
cd "$(dirname "$0")"
SIGN=$1; JAR=lib/android.jar
mkdir -p lib
if [ ! -f $JAR ]; then
  curl -fsSo lib/platform.zip https://dl.google.com/android/repository/platform-34-ext7_r03.zip
  unzip -qojd lib lib/platform.zip "*/android.jar"
fi
D8=lib/r8-8.13.25.jar
[ -f $D8 ] || curl -fsSo $D8 https://dl.google.com/dl/android/maven2/com/android/tools/r8/8.13.25/r8-8.13.25.jar
rm -rf out assets; mkdir -p out/gen out/classes assets
cp ../index.html ../data.json ../shares.json dress.html assets/
aapt package -f -m -J out/gen -M AndroidManifest.xml -S res -A assets -I $JAR -0 arsc -F out/raw.apk
javac -nowarn --release 8 -cp $JAR -d out/classes $(find src out/gen -name '*.java')
java -cp $D8 com.android.tools.r8.D8 --release --min-api 26 --lib $JAR --output out $(find out/classes -name '*.class')
# Phones have no LambdaMetafactory: if it is left in, the app closes as soon as it reaches a lambda.
if grep -q LambdaMetafactory out/classes.dex; then echo "Lambdas were not converted" >&2; exit 1; fi
(cd out && aapt add raw.apk classes.dex)
zipalign -f 4 out/raw.apk out/aligned.apk
apksigner sign --ks "$SIGN/khabri.jks" --ks-pass "file:$SIGN/password.txt" --out khabri.apk out/aligned.apk
apksigner verify --verbose khabri.apk | grep -E 'Verif|v[123] scheme'
