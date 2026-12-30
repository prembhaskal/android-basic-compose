# DESIGN.md — Offline English Sentence Rewriter (v1)

## Overview
Offline-first Android app built with Kotlin, Jetpack Compose (Material 3), and **ML Kit GenAI Rewriting** (`com.google.mlkit:genai-rewriting:1.0.0-beta1`) backed by on-device **Gemini Nano / Android AICore**.

## Architecture
MVVM with unidirectional state flow (`StateFlow<RewriteUiState>`) and an engine abstraction (`CompositeRewriteEngine`) that uses ML Kit GenAI (AICore) when available and falls back to **LiteRT-LM** (`com.google.ai.edge.litertlm:litertlm-android:0.10.2`) on devices where AICore does not expose Rewriting to third-party apps:

```mermaid
flowchart LR
    UI["RewriteScreen (Compose)"] -->|events| VM["RewriteViewModel"]
    VM -->|StateFlow&lt;RewriteUiState&gt;| UI
    VM --> WC["WordCounter"]
    VM --> COMP["CompositeRewriteEngine"]
    COMP -->|primary| ML["MlKitRewriteEngine (AICore)"]
    COMP -->|fallback| LRT["LiteRtRewriteEngine (LiteRT-LM)"]
    LRT --> STORE["LocalModelStore (.litertlm)"]
```

## Package Structure (`com.prem.rewriter`)
- `MainActivity.kt` — Edge-to-edge `ComponentActivity` hosting `OfflineEngRewriterTheme` and `RewriteScreen` with `RewriteViewModel.factory(applicationContext)`.
- `util/WordCounter.kt` — Unicode/punctuation-aware word counter (`[\p{L}\p{N}]+(?:['’-][\p{L}\p{N}]+)*`) with constants `SOFT_WARNING_WORDS = 150` and `MAX_WORDS = 200`.
- `model/RewriteUiState.kt` — Immutable UI state and domain models:
  - `RewriteStyle`: `CLEAR_AND_SIMPLE`, `FRIENDLY`, `PROFESSIONAL`, `SHORTER`.
  - `FeatureAvailability`: `Checking`, `Available`, `Downloadable`, `Downloading(bytesDownloaded, totalBytes)`, `Unavailable(message)`.
  - `RewriteCandidate(text)` and `RewriteUiState` with derived `isSoftWarning`, `isOverLimit`, `canRewrite`.
- `data/RewriteEngine.kt` — `AutoCloseable` interface and `RewriteEngineException(userMessage)` so `RewriteViewModel` is testable without AICore.
- `data/MlKitRewriteEngine.kt` — Wraps `com.google.mlkit.genai.rewriting.Rewriter` via `Rewriting.getClient(RewriterOptions)`:
  - Configures `RewriterOptions.Language.ENGLISH` and maps `RewriteStyle` to `RewriterOptions.OutputType` (`REPHRASE`, `FRIENDLY`, `PROFESSIONAL`, `SHORTEN`).
  - Reuses the active `Rewriter` for the same style and closes/recreates it on style switch.
  - `checkFeatureStatus()` maps `FeatureStatus.{AVAILABLE, DOWNLOADABLE, DOWNLOADING, UNAVAILABLE}` and catches `GenAiException`.
  - `downloadFeature()` exposes `DownloadCallback` progress as a `Flow<FeatureAvailability>`.
  - `rewrite()` runs streaming `runInference(request, StreamingCallback)` with automatic fallback to non-streaming `runInference(request)` on unsupported/processing errors.
  - Retries `GenAiException.ErrorCode.BUSY` up to 3 times with exponential backoff (`400ms -> 800ms -> 1600ms`).
  - Maps `GenAiException` codes and background/quota/bootloader messages to actionable user-facing errors.
- `ui/RewriteViewModel.kt` — Manages `StateFlow<RewriteUiState>`, cancels superseded rewrite jobs, guards against invalid word counts or unavailable model, and calls `engine.close()` in `onCleared()`.
- `ui/RewriteScreen.kt` — Material 3 screen:
  - Refreshes `checkFeatureStatus()` on `Lifecycle.Event.ON_RESUME`.
  - Offline Status Banner with Download trigger + progress bar (`Downloadable`/`Downloading`) and third-party eligibility notice (`Unavailable`).
  - Draft Input Card (`OutlinedTextField`, live `X / 200 words`, 150+ soft warning, >200 error, Paste/Clear).
  - Style selector `FilterChip` row, Rewrite button, retry/error cards, live streaming preview card, and ranked candidate cards (primary + alternatives) with Copy (`ClipboardManager` + `Snackbar`) and Share (`Intent.ACTION_SEND`).
- `ui/theme/Theme.kt` — Material 3 light/dark theme with dynamic color on Android 12+.

## Key Decisions & Constraints
- **No `INTERNET` permission**: Inference is offline-first; AICore handles model downloads at the system-service level.
- **No bundled weights**: APK stays small; relies on device-provisioned Gemini Nano / AICore.
- **Foreground-only inference**: Runs exclusively inside `viewModelScope` (no `Service` or `WorkManager`).
- **Toolchain**: `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, AGP `8.13.2`, Kotlin `2.2.20`, Compose BOM `2025.09.01`, JDK 17.
- **v1 Scope**: Optional DataStore/Room persistence deferred.

## Gemini Nano / ML Kit GenAI Device Limitation
- ML Kit GenAI (`com.google.mlkit:genai-rewriting`) only works on **Google-allowlisted devices with a locked bootloader** (for OnePlus: **OnePlus 13, 13s, 15, 15R, Pad 3**).
- Non-allowlisted devices (verified on **OnePlus 13R `CPH2691`**, Snapdragon 8 Gen 3, locked bootloader, latest AICore) return `errorCode = 606` (`3-PREPARATION_ERROR: Feature not available`) because `AicFeatures__customer_packages` only allowlists first-party apps.
- **Do not debug AICore on unsupported devices** — `CompositeRewriteEngine` automatically falls back to **LiteRT-LM** (`gemma3-1b-it-int4.litertlm` on Adreno GPU via OpenCL, or CPU).

