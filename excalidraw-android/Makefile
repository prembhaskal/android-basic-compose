SHELL := /bin/bash
WEB_DIR := web
ANDROID_DIR := android
ASSETS_WEB := $(ANDROID_DIR)/app/src/main/assets/web
DEBUG_APK := $(ANDROID_DIR)/app/build/outputs/apk/debug/app-debug.apk

.PHONY: help web-install web test-web test-android test debug install clean

help:
	@echo "Targets:"
	@echo "  make web       Build web UI and copy into Android assets"
	@echo "  make test      Run web (Vitest) and Android (JUnit) unit tests"
	@echo "  make debug     Build web UI + debug APK"
	@echo "  make install   Install debug APK via adb"
	@echo "  make clean     Remove build artifacts"

web-install:
	cd $(WEB_DIR) && npm ci

web:
	cd $(WEB_DIR) && npm run build
	rm -rf $(ASSETS_WEB)
	mkdir -p $(ASSETS_WEB)
	cp -R $(WEB_DIR)/dist/. $(ASSETS_WEB)/

test-web:
	cd $(WEB_DIR) && npm test

test-android:
	cd $(ANDROID_DIR) && ./gradlew testDebugUnitTest

test: test-web test-android

debug: web
	cd $(ANDROID_DIR) && ./gradlew assembleDebug

install: debug
	adb install -r $(DEBUG_APK)

clean:
	rm -rf $(WEB_DIR)/dist $(ASSETS_WEB) $(ANDROID_DIR)/build $(ANDROID_DIR)/app/build
