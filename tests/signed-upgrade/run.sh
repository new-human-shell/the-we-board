#!/usr/bin/env bash
# On a fresh emulator: run.sh OLD_SIGNED.apk NEW_SIGNED.apk PROBE.apk [--clipboard] [--ranking]
set -euo pipefail
old=$1 new=$2 probe=$3
pkg=org.weboard.ime.preview
tools=${ANDROID_HOME:?}/build-tools/35.0.0
[[ "$(adb shell -n getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
inspect() {
    local apk=$1
    "$tools/apksigner" verify --print-certs "$apk" | awk '/Signer #1 certificate SHA-256 digest:/ {print $NF}'
}
old_signer=$(inspect "$old")
[[ -n "$old_signer" && "$old_signer" == "$(inspect "$new")" ]]
echo "Same signing certificate: $old_signer"
version_of() {
    "$tools/aapt2" dump badging "$1" | sed -n "s/^package: name='$pkg' versionCode='\([0-9]*\)'.*/\1/p"
}
old_version=$(version_of "$old")
new_version=$(version_of "$new")
((old_version > 0 && new_version > old_version))
installed_version() {
    adb shell -n dumpsys package "$pkg" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -n1
}
phase() {
    local mode=$1
    adb shell -n am instrument -w -e phase "$mode" org.weboard.upgradecheck/.UpgradeCheck | tee "upgrade-$mode.log"
    if ! grep -qF "INSTRUMENTATION_RESULT: result=PASS $mode" "upgrade-$mode.log"; then
        adb logcat -d -v brief | grep -Ei 'WeBoardProbe|permission denial|ClipboardService|AndroidRuntime|ContentProvider|SecurityException' > "upgrade-$mode-device.log" || true
        return 1
    fi
}
adb shell -n input keyevent KEYCODE_WAKEUP
adb shell -n wm dismiss-keyguard
adb shell -n settings put secure show_ime_with_hard_keyboard 1
adb install "$old"
[[ "$(installed_version)" == "$old_version" ]]
adb install -r "$probe"
echo "Installed signed baseline $old_version"
phase seed
adb install -r "$new"
[[ "$(installed_version)" == "$new_version" ]]
echo "Updated in place to signed build $new_version"
phase verify
adb shell -n dumpsys vibrator > upgrade-vibrator-before.log
phase typing
adb shell -n dumpsys vibrator > upgrade-vibrator-after.log
if [[ "${4:-}" == --clipboard ]]; then
    phase gear
    for state in before after; do
        adb exec-out run-as org.weboard.upgradecheck cat "files/gear-$state.log" > "upgrade-gear-$state.log"
    done
    phase clipboard
    adb exec-out run-as org.weboard.upgradecheck cat files/pinned-clipboard.png > upgrade-pinned-clipboard.png
fi
if [[ "${5:-}" == --ranking ]]; then
    phase globe
    for when in before after; do
        adb exec-out run-as org.weboard.upgradecheck cat "files/globe-$when.log" > "upgrade-globe-$when.log"
    done
    adb exec-out run-as org.weboard.upgradecheck cat files/globe-key.png > upgrade-globe-key.png
    adb exec-out run-as org.weboard.upgradecheck cat files/language-chooser.png > upgrade-language-chooser.png
    phase ranking
    adb exec-out run-as org.weboard.upgradecheck cat files/cake-inline.png > upgrade-cake-inline.png
    phase images
    for name in quick history; do
        adb exec-out run-as org.weboard.upgradecheck cat "files/image-$name.png" > "upgrade-image-$name.png"
    done
    adb shell -n pm grant org.weboard.upgradecheck android.permission.READ_EXTERNAL_STORAGE
    phase screenshot
    adb exec-out run-as org.weboard.upgradecheck cat files/screenshot-chip.png > upgrade-screenshot-chip.png
fi
if [[ "${5:-}" == --history-image ]]; then
    phase image-history
    adb exec-out run-as org.weboard.upgradecheck cat files/image-history.png > upgrade-image-history.png
fi
