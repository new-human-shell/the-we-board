#!/usr/bin/env bash
set -euo pipefail
src=$(cd "$(dirname "$0")" && pwd)
out=$1
mkdir -p "$out/classes" "$out/dex" "$out/assets"
cp "$src/prompts.tsv" "$out/assets/"
out=$(cd "$out" && pwd)
android=${ANDROID_HOME:?}/platforms/android-35/android.jar
tools=$ANDROID_HOME/build-tools/35.0.0
"$tools/aapt2" link -o "$out/unsigned.apk" --manifest "$src/AndroidManifest.xml" -I "$android" -A "$out/assets"
javac -source 8 -target 8 -Xlint:-options -cp "$android" -d "$out/classes" "$src/Editor.java" "$src/Measure.java"
jar cf "$out/classes.jar" -C "$out/classes" .
"$tools/d8" --min-api 26 --lib "$android" --output "$out/dex" "$out/classes.jar"
(cd "$out/dex" && zip -q "$out/unsigned.apk" classes.dex)
"$tools/zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
keytool -genkeypair -keystore "$out/probe.jks" -storepass android -keypass android -alias probe -dname CN=KeyboardComparisonProbe -keyalg RSA -validity 30 >/dev/null 2>&1
"$tools/apksigner" sign --ks "$out/probe.jks" --ks-pass pass:android --out "$out/probe.apk" "$out/aligned.apk"
