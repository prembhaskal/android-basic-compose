# SETUP.md — Repeatable Fresh-Phone Setup Guide

Step-by-step guide to build, install, and run **Offline English Rewriter** on any fresh Android 8.0+ (`minSdk 26`) phone without hitting the issues we encountered during initial setup.

---

## 1. Prerequisites
- **Laptop**: JDK 17, Android SDK (`local.properties` with `sdk.dir=/Users/<user>/Library/Android/sdk`), and `adb` on `PATH`.
- **Phone**: Android 8.0+ with **Developer options** and **USB debugging** enabled.
- **Model file** (needed for phones not on Google's ML Kit GenAI / AICore allowlist, such as OnePlus 13R):
  - Download **`gemma3-1b-it-int4.litertlm`** (~557 MB) in a browser from:
    `https://huggingface.co/litert-community/Gemma3-1B-IT` *(accept the Gemma license if prompted)*.

---

## 2. Build & Install the App
From `offline-eng-rewriter/`:

```bash
# Verify device is connected
adb devices

# Run unit tests, build debug APK, and install on the phone
./gradlew :app:testDebugUnitTest :app:installDebug
```

---

## 3. Provision the Offline Model

### Path A — Device supports ML Kit GenAI / AICore (e.g., Pixel 9/10, OnePlus 13/13s/15/15R, Galaxy S25/S26 with locked bootloader)
1. Launch the app while online.
2. If the banner shows **Ready offline — Gemini Nano (AICore)**, you're done.
3. If it shows **Downloadable**, tap **Download** and wait for completion.

### Path B — Device is not AICore-allowlisted (e.g., OnePlus 13R `CPH2691`)
The app automatically falls back to **LiteRT-LM**. Load `gemma3-1b-it-int4.litertlm` onto the phone using **either** method:

**Option 1: `adb push` from laptop (fastest)**
```bash
adb shell mkdir -p /sdcard/Android/data/com.prem.rewriter/files/models
adb push ~/Downloads/gemma3-1b-it-int4.litertlm /sdcard/Android/data/com.prem.rewriter/files/models/
```

**Option 2: In-app picker (no laptop needed)**
1. Download `gemma3-1b-it-int4.litertlm` directly on the phone.
2. Open the app → tap **Import .litertlm** in the status banner → pick the `.litertlm` file.

---

## 4. Launch & Verify in Airplane Mode

```bash
adb shell am start -n com.prem.rewriter/.MainActivity
```

1. Confirm the banner shows **Ready offline — LiteRT-LM (gemma3-1b-it-int4.litertlm)** *(or tap **Rescan** if you pushed the file while the app was already open)*.
2. Turn on **Airplane Mode** (Wi-Fi and mobile data off).
3. Enter a 4–5 sentence English draft, select **Clear & Simple** (`REPHRASE`), and tap **Rewrite**.
4. Confirm:
   - Live streaming text appears and completes into a **Suggested Rewrite** card.
   - The TopAppBar subtitle updates to **`LiteRT-LM (gemma3-1b-it-int4.litertlm · GPU)`** (Adreno GPU via OpenCL, or `· CPU` on devices without OpenCL).
   - Repeat with **Professional** (`PROFESSIONAL`) and test **Copy** + **Share**.

---

## 5. Gotchas Already Fixed in This Repo (For Reference)
| Issue We Hit | Root Cause | Already Fixed In |
|---|---|---|
| AICore error `606` / `3-PREPARATION_ERROR` on OnePlus 13R (`CPH2691`) | OnePlus 13R is not on Google's third-party ML Kit GenAI allowlist (even with locked bootloader & latest AICore) | `CompositeRewriteEngine.kt` + `LiteRtRewriteEngine.kt` auto-fallback |
| `litertlm-android:0.21.0` Kotlin metadata `2.4.0` mismatch | Project uses Kotlin `2.2.20` | Pinned `litertlm = "0.10.2"` in `gradle/libs.versions.toml` |
| `INVALID_ARGUMENT: Invalid magic number` | Picking a non-model file in the file picker saved a bogus `.litertlm` copy with a newer timestamp | `LocalModelStore.kt` validates `LITERTLM` / `.task` magic bytes before saving or loading |
| `Can not find OpenCL library on this device` | Android 12+ hides `/vendor/lib64/libOpenCL.so` unless declared | `<uses-native-library android:name="libOpenCL.so" android:required="false" />` in `AndroidManifest.xml` + runtime GPU → CPU fallback in `LiteRtRewriteEngine.kt` |

---

## 6. Quick Troubleshooting Commands

```bash
# Confirm model file is present and non-empty (~557 MB)
adb shell ls -lh /sdcard/Android/data/com.prem.rewriter/files/models/

# Confirm OpenCL library is linked for GPU acceleration
adb shell dumpsys package com.prem.rewriter | grep -A 5 usesLibraryFiles

# Tail app & LiteRT-LM logs
adb logcat --pid=$(adb shell pidof com.prem.rewriter)
```
