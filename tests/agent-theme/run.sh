#!/usr/bin/env bash
set -euo pipefail
baseline=$1 target=$2 probe=$3 mode=$4
board=org.weboard.ime.preview
helper=org.weboard.workshoptest
out=$PWD/agent-theme-evidence
mkdir -p "$out"
inspect() {
    "$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --print-certs "$1" | awk '/Signer #1 certificate SHA-256 digest:/ {print $NF}'
}
version() {
    "$ANDROID_HOME/build-tools/35.0.0/aapt2" dump badging "$1" | sed -n "s/^package: name='$board' versionCode='\([0-9]*\)'.*/\1/p"
}
adb shell -n input keyevent KEYCODE_WAKEUP
adb shell -n wm dismiss-keyguard
adb install "$baseline"
if [[ "$mode" == published ]]; then
    old_signer=$(inspect "$baseline")
    [[ -n "$old_signer" && "$old_signer" == "$(inspect "$target")" ]]
    (( $(version "$target") > $(version "$baseline") ))
    adb install -r "$target"
fi
adb install "$probe"
adb shell -n dumpsys package "$board" | grep -E 'versionName=|versionCode=' | head -2 | tee "$out/installed.log"
adb shell -n dumpsys webviewupdate > "$out/webview-provider.log"
phase() {
    local name=$1 visual=$2
    adb shell -n am instrument -w -e phase "$name" -e mode "$visual" "$helper/.WorkshopThemeCheck" | tee "$out/$visual-$name.log"
    grep -qF "INSTRUMENTATION_RESULT: result=PASS $name $visual" "$out/$visual-$name.log"
}
n=0
for visual in dark light; do
    system=no
    if [[ "$visual" == light ]]; then system=yes; fi
    adb shell -n cmd uimode night "$system"
    adb shell -n cmd uimode night | tee "$out/$visual-os.log"
    phase setup "$visual" || n=1
    adb shell -n screenrecord --size 540x960 --bit-rate 6000000 --time-limit 150 "/sdcard/ws-$visual.mp4" &
    recording=$!
    sleep 0.75
    phase flow "$visual" || n=1
    python3 tests/agent-theme/visual-flow.py "$visual" "$out" || n=1
    adb shell -n pkill -INT -x screenrecord || true
    wait "$recording" || true
    adb pull "/sdcard/ws-$visual.mp4" "$out/$visual-entry.mp4" || n=1
done
while read -r f; do
    f=${f%$'\r'}
    [[ "$f" == *.png ]] || continue
    adb exec-out run-as "$helper" cat "files/$f" > "$out/$f"
done < <(adb shell -n run-as "$helper" ls files)
adb logcat -d -v brief | grep -Ei 'chromium|AndroidRuntime|workshoptest' > "$out/android.log" || true
mode_arg=assert
if [[ "$mode" == baseline ]]; then mode_arg=observe; fi
python3 tests/agent-theme/analyze.py "$out" "$mode_arg" || n=1
exit "$n"
