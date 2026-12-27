#!/usr/bin/env bash
set -euo pipefail
mkdir -p keyboard-evidence
adb shell ime list -s | tee keyboard-evidence/methods.txt
adb shell dumpsys package com.google.android.inputmethod.latin | sed -n '/versionCode=/p;/versionName=/p' | tee keyboard-evidence/gboard-version.txt
adb shell getprop ro.build.fingerprint | tee keyboard-evidence/android-build.txt
adb shell settings get secure default_input_method | tee keyboard-evidence/default-ime.txt
