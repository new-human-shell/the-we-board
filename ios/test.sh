#!/bin/sh
set -eu
cd "$(dirname "$0")"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT
swiftc -parse App/*.swift Keyboard/*.swift Shared/*.swift
swiftc -warnings-as-errors Shared/DictationDraft.swift Shared/Settings.swift Shared/Typing.swift Shared/KeyboardLayer.swift Shared/SigningGroup.swift Tests/main.swift -o "$build/tests"
"$build/tests"

