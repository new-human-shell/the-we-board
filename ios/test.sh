#!/bin/sh
set -eu
cd "$(dirname "$0")"
build="$(mktemp -d)"
trap 'rm -rf "$build"' EXIT
swiftc -parse App/*.swift Keyboard/*.swift Shared/*.swift
swiftc -O -warnings-as-errors Shared/EnglishTyping.swift Shared/EnglishContext.swift Shared/DictationDraft.swift Shared/Settings.swift Shared/Typing.swift Shared/ScriptIndex.swift Shared/KeyboardLayer.swift Shared/SigningGroup.swift Tests/main.swift -o "$build/tests"
gzip -dc ../app/src/main/assets/typing/en-US.tsv.gzip > "$build/en.tsv"
gzip -dc ../app/src/main/assets/typing/english-pairs.bin.gzip > "$build/pairs.bin"
"$build/tests" "$build/en.tsv" ../app/src/main/assets/typing/english-context.tsv "$build/pairs.bin"
