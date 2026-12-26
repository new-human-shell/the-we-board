#!/usr/bin/env bash
set -euo pipefail
src=$(cd "$(dirname "$0")" && pwd)
out=$1
mkdir -p "$out"
out=$(cd "$out" && pwd)
android=${ANDROID_HOME:?}/platforms/android-35/android.jar
tools=$ANDROID_HOME/build-tools/35.0.0
mkdir -p "$out/classes" "$out/dex"
"$tools/aapt2" link -o "$out/unsigned.apk" --manifest "$src/AndroidManifest.xml" -I "$android"
javac -source 8 -target 8 -Xlint:-options -cp "$android" -d "$out/classes" "$src/Editor.java" "$src/ImageSource.java" "$src/UpgradeCheck.java"
jar cf "$out/classes.jar" -C "$out/classes" .
"$tools/d8" --min-api 26 --lib "$android" --output "$out/dex" "$out/classes.jar"
(cd "$out/dex" && zip -q "$out/unsigned.apk" classes.dex)
"$tools/zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
if [[ ! -e "$out/test-only.jks" ]]; then
    keytool -genkeypair -keystore "$out/test-only.jks" -storepass android -keypass android -alias probe -dname CN=UpgradeTestOnly -keyalg RSA -validity 30 >/dev/null 2>&1
fi
"$tools/apksigner" sign --ks "$out/test-only.jks" --ks-pass pass:android --out "$out/probe.apk" "$out/aligned.apk"
