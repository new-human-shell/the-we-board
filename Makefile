.PHONY: android open-android apk install develop uninstall install-latest device-install dictionary check-dictionary test core-test lint clean
.DEFAULT_GOAL := apk

PREFIX ?= $(HOME)/.global
ADB ?= adb
PYTHON ?= python3
apk := build/weboard-debug.apk
install_dir := $(DESTDIR)$(PREFIX)/share/the-we-board
install_apk := $(install_dir)/$(notdir $(apk))
dictionary_sources = $(if $(CUN_SOURCE),--cun-source "$(CUN_SOURCE)") $(if $(ALPHABET_SOURCE),--alphabet-source "$(ALPHABET_SOURCE)")

android: apk

open-android: device-install

apk:
	@if [ -f /etc/NIXOS ] && [ ! -f local.properties ] && [ -z "$${ANDROID_HOME}$${ANDROID_SDK_ROOT}" ]; then \
		nix-shell ./shell.nix --run './gradlew :app:assembleDebug'; \
	else \
		./gradlew :app:assembleDebug; \
	fi
	install -D -m 644 app/build/outputs/apk/debug/app-debug.apk "$(apk)"

install: apk
	install -DT -m 644 "$(apk)" "$(install_apk)"

develop: apk
	install -d "$(install_dir)"
	ln -sfnT "$(abspath $(apk))" "$(install_apk)"

uninstall:
	rm -f -- "$(install_apk)"

install-latest: device-install

device-install: apk
	$(ADB) install -r "$(apk)"

dictionary:
	PREFIX="$(PREFIX)" $(PYTHON) scripts/build-dictionary.py $(dictionary_sources)

check-dictionary:
	PREFIX="$(PREFIX)" $(PYTHON) scripts/build-dictionary.py $(dictionary_sources) --check

test:
	./gradlew :core:coreTest :app:testDebugUnitTest

core-test:
	./scripts/test-core.sh

lint:
	./gradlew :app:lintDebug

clean:
	./gradlew clean
	rm -rf -- build


.PHONY: db
db: ; @cat -- README.md
