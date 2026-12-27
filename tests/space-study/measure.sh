#!/usr/bin/env bash
set -euo pipefail
out=$PWD/space-evidence
mkdir -p "$out"
board=org.weboard.ime.preview
helper=org.weboard.keyboardprobe
adb install "$1"
adb install "$2"
adb shell wm dismiss-keyguard
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell getprop ro.build.fingerprint > "$out/android.txt"
for label in ${METHODS:-gboard baseline}; do
    pkg=$board
    if [[ $label == gboard ]]; then pkg=com.google.android.inputmethod.latin; fi
    ime=$(adb shell ime list -a -s | tr -d '\r' | awk -v x="$pkg/" 'index($0,x)==1{print;exit}')
    test -n "$ime"
    adb shell ime enable "$ime"
    adb shell ime set "$ime"
    adb shell dumpsys package "$pkg" | sed -n '/versionName=/p;/versionCode=/p' > "$out/$label-version.txt"
    adb shell -n am instrument -w -e name "$label" -e group "$SHARD" -e pkg "$pkg" "$helper/.Measure" | tee "$out/$label-run.log"
    grep -qF "result=PASS $label $SHARD 30" "$out/$label-run.log"
    adb exec-out run-as "$helper" cat "files/$label-space.json" > "$out/$label-space.json"
done
