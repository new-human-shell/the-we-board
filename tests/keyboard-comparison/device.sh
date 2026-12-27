#!/usr/bin/env bash
set -euo pipefail
mkdir -p keyboard-evidence
adb shell ime list -s | tee keyboard-evidence/methods.txt
adb shell dumpsys package com.google.android.inputmethod.latin | sed -n '/versionCode=/p;/versionName=/p' | tee keyboard-evidence/gboard-version.txt
adb shell getprop ro.build.fingerprint | tee keyboard-evidence/android-build.txt
adb shell settings get secure default_input_method | tee keyboard-evidence/default-ime.txt
helper=org.weboard.keyboardprobe
board=org.weboard.ime.preview
gboard=com.google.android.inputmethod.latin
adb install "$RUNNER_TEMP/weboard.apk"
adb install -r "$RUNNER_TEMP/current.apk"
adb install "$RUNNER_TEMP/probe/probe.apk"
adb shell wm dismiss-keyguard
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put system haptic_feedback_enabled 1
adb shell dumpsys package "$board" | sed -n '/versionCode=/p;/versionName=/p' | tee keyboard-evidence/weboard-version.txt
n=0
methods=(weboard)
# The frozen reference on this same Play image is in run 52137689204.
# Recheck both IMEs for the examples and collect full screenshots.
case "$GROUP" in
  detailed) methods=(gboard weboard); GROUP='' ;;
  one-edit-context|next-word|prefix-context) methods=(gboard weboard) ;;
esac
group_args=()
if [[ -n "$GROUP" ]]; then group_args=(-e group "$GROUP"); fi
for name in "${methods[@]}"; do
    pkg=$gboard
    if [[ $name == weboard ]]; then pkg=$board; fi
    method=$(adb shell ime list -a -s | tr -d '\r' | awk -v p="$pkg/" 'index($0,p)==1{print;exit}')
    test -n "$method" || { echo "Missing IME $pkg"; n=1; continue; }
    adb shell ime enable "$method"
    adb shell ime set "$method"
    adb shell settings get secure default_input_method | tee "keyboard-evidence/$name-selected.txt"
    adb shell dumpsys vibrator_manager > "keyboard-evidence/$name-vibrator-before.txt"
    adb shell -n am instrument -w "${group_args[@]}" -e name "$name" -e pkg "$pkg" "$helper/.Measure" | tee "keyboard-evidence/$name-run.log"
    grep -q "result=PASS $name" "keyboard-evidence/$name-run.log" || n=1
    adb shell dumpsys vibrator_manager > "keyboard-evidence/$name-vibrator-after.txt"
done
while IFS= read -r file; do
    file=${file%$'\r'}
    adb exec-out run-as "$helper" cat "files/$file" > "keyboard-evidence/$file"
done < <(adb shell -n run-as "$helper" ls files)
exit "$n"
