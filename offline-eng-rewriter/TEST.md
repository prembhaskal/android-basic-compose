# TEST.md — Build & Verification Guide

All commands below are run from `offline-eng-rewriter/`.

## 1. Unit Tests (JVM)
Runs `WordCounterTest` (7 tests) and `RewriteViewModelTest` (8 tests):

```bash
./gradlew :app:testDebugUnitTest
```

HTML report: `app/build/reports/tests/testDebugUnitTest/index.html`

## 2. Build Debug APK

```bash
./gradlew :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

## 3. On-Device Testing via `adb` (OnePlus / Android 8.0+)

### Prerequisites
1. Enable **Developer options** and **USB debugging** on the phone.
2. Connect via USB and verify `adb` sees the device:

```bash
adb devices
```

### Install and Launch

```bash
./gradlew :app:installDebug
adb shell am start -n com.prem.rewriter/.MainActivity
```

*(Alternatively, install the built APK directly: `adb install -r app/build/outputs/apk/debug/app-debug.apk`)*

### Pre-flight Check (Online, First Launch)
1. Open the app with network on.
2. Check the **Offline Status Banner**:
   - **Ready offline**: Gemini Nano (AICore) or a local `.litertlm` model is ready; proceed to Airplane Mode testing.
   - **Downloadable**: Tap **Download** and wait for progress to finish until the banner shows **Ready offline**.
   - **Needs local model** (e.g., OnePlus where AICore returns `606`):
     1. Download **`gemma3-1b-it-int4.litertlm`** from `https://huggingface.co/litert-community/Gemma3-1B-IT` (in your browser — accept the Gemma license if prompted).
     2. Load it onto the phone via **either**:
        - **Option A (in-app picker)**: Download the `.litertlm` file on your phone, tap **Import .litertlm** in the banner, and select it.
        - **Option B (`adb push`)**:
          ```bash
          adb shell mkdir -p /sdcard/Android/data/com.prem.rewriter/files/models
          adb push ~/Downloads/gemma3-1b-it-int4.litertlm /sdcard/Android/data/com.prem.rewriter/files/models/
          ```
          Then tap **Rescan** (or reopen the app). The banner will switch to **Ready offline — LiteRT-LM (gemma3-1b-it-int4.litertlm)**.

### Airplane Mode Verification (Required Acceptance Criteria)
Turn on **Airplane Mode** (Wi-Fi and mobile data off) on the device — or toggle via `adb` if permitted:

```bash
# Optional: disable Wi-Fi and mobile data via adb
adb shell svc wifi disable
adb shell svc data disable
```

Then verify on the device:
1. **Background & Resume**: Press Home, reopen the app, and confirm the status banner still shows **Ready offline** (`ON_RESUME` check).
2. **`REPHRASE` (`Clear & Simple`)**:
   - Enter a 4–5 sentence draft (e.g., *"I am writing to inform you that I will not be able to attend the meeting tomorrow because I have a doctor appointment in the morning. Please let me know what was discussed and if there are any action items for me."*).
   - Keep **Clear & Simple** selected and tap **Rewrite**.
   - Confirm streaming/result appears offline, and test **Copy** (shows Snackbar) and **Share** (opens Android share sheet).
3. **`PROFESSIONAL`**:
   - Select **Professional** chip and tap **Rewrite** on the same draft.
   - Confirm a more formal rewrite is returned offline.
4. **Other Styles**: Smoke-test **Friendly** and **Shorter**.
5. **Word Limit & Soft Warning**:
   - Paste ~160 words -> verify soft warning appears and **Rewrite** remains enabled.
   - Paste >200 words -> verify error highlight appears and **Rewrite** is disabled.
   - Tap **Clear** -> verify draft, counter (`0 / 200 words`), and results reset, and **Rewrite** is disabled.

Re-enable network when done:

```bash
adb shell svc wifi enable
adb shell svc data enable
```

## 4. Debugging with `adb logcat`
Inspect ML Kit / AICore / app logs while running rewrites:

```bash
adb logcat -c
adb logcat | grep -i -E "rewriter|mlkit|aicore|genai"
```

Check if Android AICore is installed and its version on the device:

```bash
adb shell dumpsys package com.google.android.aicore | grep -E "versionName|versionCode"
```

## 5. Uninstall

```bash
adb uninstall com.prem.rewriter
```
