#!/bin/bash
# Build the APK without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
set -euo pipefail
cd "$(dirname "$0")"
BT=$HOME/Android/Sdk/build-tools/36.0.0
JAR=$HOME/Android/Sdk/platforms/android-34/android.jar
rm -rf build && mkdir -p build/classes build/gen
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml --java build/gen -o build/base.apk build/res.zip
javac --release 11 -cp "$JAR" -d build/classes $(find src build/gen -name '*.java')
"$BT/d8" --min-api 30 --lib "$JAR" --output build $(find build/classes -name '*.class')
(cd build && zip -q base.apk classes.dex)
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk
"$BT/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android \
    --out idle-off.apk build/aligned.apk
echo "built $(pwd)/idle-off.apk"
