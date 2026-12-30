# SPEC.md — Offline English Sentence Rewriter (Android v1)

## 1. Goal
Build a simple, offline-first Android app for non-native English speakers that takes a short draft (typically 4–5 sentences, hard cap 200 words) and rewrites it into clearer, simpler, more natural English using Gemini Nano via **ML Kit GenAI Rewriting** (`com.google.mlkit:genai-rewriting`).

## 2. Target Device & Constraints
- **Primary device:** OnePlus phone with on-device Gemini Nano / AICore already provisioned.
- **Min SDK:** `26` (Android 8.0+) to match ML Kit GenAI requirements; target latest stable Android SDK.
- **Offline requirement:** Core rewrite flow must work with Wi-Fi and mobile data off (Airplane Mode).
- **No bundled multi-GB weights:** Do not ship LLM weights inside the APK.
- **Foreground-only inference:** Run rewrites only from active UI/ViewModel lifecycle (avoid background `Service` / `WorkManager` inference).

## 3. Tech Stack
- **Language & UI:** Kotlin, Jetpack Compose, Material 3
- **Architecture:** MVVM (`UiState`, `StateFlow`, `RewriteRepository`)
- **On-device Engine:** `com.google.mlkit:genai-rewriting:1.0.0-beta1`
- **Local Persistence (optional v1):** DataStore (last selected output style) and/or Room (last 20 rewrites, local only)

## 4. Core Features (v1 Scope)
1. **Draft Input Card**
   - Multi-line `OutlinedTextField` with live **word count** (`X / 200 words`, whitespace/punctuation-aware).
   - Block **Rewrite** when 0 words or > 200 words.
   - Show a **soft warning** around 150+ words (Rewriting API expects short inputs under ~256 tokens, so 200 words can approach limits).
   - Clear & Paste buttons.
2. **Style Selector**
   - Map UI chips to `RewriterOptions.OutputType`:
     - `Clear & Simple` -> `REPHRASE` (default)
     - `Friendly` -> `FRIENDLY`
     - `Professional` -> `PROFESSIONAL`
     - `Shorter` -> `SHORTEN`
3. **Offline Status Banner**
   - Check `checkFeatureStatus()` on launch and on resume (`AVAILABLE`, `DOWNLOADABLE`, `DOWNLOADING`, `UNAVAILABLE`).
   - If `DOWNLOADABLE`, allow triggering `downloadFeature()` with clear progress/status text (do not crash).
   - If `UNAVAILABLE`, show a clear message explaining third-party app eligibility may differ from Google Messages.
4. **Rewrite Execution & Output**
   - Support streaming updates where available, with fallback to non-streaming `runInference()`.
   - Display ranked candidate results (primary suggestion prominent + secondary alternatives if returned).
   - One-tap **Copy** (ClipboardManager + Snackbar) and **Share** (`Intent.ACTION_SEND`).
5. **Error Handling**
   - Handle `GenAiException` gracefully:
     - `BUSY`: retry with short exponential backoff + user-friendly message.
     - Background block / quota / unsupported bootloader: surface actionable status without crashing.

## 5. Non-Goals (Out of Scope for v1)
- Cloud LLM API calls or user accounts
- Custom LiteRT-LM / `.litertlm` model downloader (defer to v2 fallback)
- Grammar-rule explanations or multi-language translation UI

## 6. Suggested Package Structure
- `ui/RewriteScreen.kt`
- `ui/RewriteViewModel.kt`
- `data/MlKitRewriteEngine.kt` (wraps `RewritingClient`, implements `close()`)
- `util/WordCounter.kt`
- `model/RewriteUiState.kt`

## 7. Acceptance Criteria (Definition of Done)
- Compiles cleanly with Gradle and passes unit tests for `WordCounter` and `RewriteUiState` transitions.
- Enforces the 200-word limit and shows a soft warning above 150 words.
- Properly calls `rewriter.close()` on `ViewModel.onCleared()` to avoid native/AICore leaks.
- Verified on the OnePlus device in **Airplane Mode** for both `REPHRASE` and `PROFESSIONAL`.