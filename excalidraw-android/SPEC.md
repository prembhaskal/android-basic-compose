# Prompt: Build "Excalidroid" — an Android app to open/save Excalidraw diagram files

## Goal
Build a small personal Android app that wraps [Excalidraw](https://github.com/excalidraw/excalidraw)
so I can **open a `.excalidraw` file from my phone's storage, edit it, and save it back to the
same file** (true overwrite, not "download a copy"). No cloud backend, no OAuth, no accounts,
no network access required at runtime. Everything works offline.

Files can live anywhere the Android system file picker can reach (internal storage, Downloads,
SD card, and any installed document provider such as Google Drive), because access goes through
the **Storage Access Framework (SAF)**.

## Reference implementations (read these first, reuse and port rather than reinventing)
I already have two desktop apps doing the same job against a local folder (Google Drive for
desktop). They live in my repo `prembhaskal/studious-enigma`
(`git@github.com:prembhaskal/studious-enigma.git`, local clone at
`~/code/github.com/prembhaskal/studious-enigma`). If the repo isn't accessible to you, ask me to
clone it or paste the files. Read-only reference: **do not modify that repo**.

- **`excaliweb/`**: Go + web port (macOS/Linux/Windows). Its **`web/`** is the UI you should
  base yours on:
  - `web/src/App.tsx`: Excalidraw host, dirty tracking, save/open/new flow, keyboard shortcuts.
  - `web/src/scene.ts` (+ `scene.test.ts`): scene parse/validate/serialize, empty and
    data-loss checks. Port or reuse directly.
  - `web/src/native.ts`: the UI's storage/native abstraction. Model `FileStorage` and the
    Android bridge on it.
  - `web/src/Sidebar.tsx`, `Dialog.tsx`: recents/file list and conflict/confirm dialogs.
  - `internal/store/store.go`, `scene.go`, `store_test.go`: the **safe-save rules in Go**
    (conflict check by sha256, data-loss guard, backup of last 20, write, read-back verify) and
    their tests. Port the logic and test cases to Kotlin `FileStore`.
  - `README.md`: describes the behavior and security model.
- **`excalidrive/`**: the original macOS (Swift/WKWebView) app.
  - `macos/Sources/ExcalidriveCore/FileStore.swift` and `SceneCheck.swift`: the same
    safe-save rules and scene checks in Swift.
  - `macos/Sources/Excalidrive/Bridge.swift`, `AssetSchemeHandler.swift`: how the WKWebView
    talks to native code and serves bundled assets. Android's `AndroidBridge` +
    `WebViewAssetLoader` play the same roles.
  - `README.md`: user-facing behavior (sidebar, shortcuts, export PNG, backups).

What to keep and what to change versus the desktop apps:
- **Keep:** the save-safety rules, scene validation, dirty/unsaved handling, dialog wording,
  PNG export (2x, scene embedded), library persistence, and overall UX.
- **Change:** no folder browsing or sidebar file tree (Android has no folder root; use SAF
  single-file open plus a recents list). Use `content://` URIs instead of paths. No atomic
  rename (SAF); use truncate-write + read-back verify instead. Touch-first mobile layout
  instead of a desktop sidebar and menu bar.
- Where the desktop code differs from this prompt, this prompt wins, but tell me about it.

## Tech stack (use these unless you find a strong reason not to, and tell me why)
- **Plain Kotlin Android app (no Capacitor/Cordova/React Native)** with a single Activity hosting
  an `android.webkit.WebView`. Gradle (Kotlin DSL) project, AndroidX only.
- **Web UI:** Vite + React + TypeScript + `@excalidraw/excalidraw`. The Vite build output is copied
  into `app/src/main/assets/web/` and served with `androidx.webkit.WebViewAssetLoader` from
  `https://appassets.androidplatform.net/` (no `file://`, no CDN, no remote loading; Excalidraw
  fonts/assets must be served locally from the bundle). Block all non-asset navigation and
  network requests in the WebView (`shouldOverrideUrlLoading` / `shouldInterceptRequest`), and
  disable file/content access flags the app doesn't need.
- **Native bridge:** a small `@JavascriptInterface` object (`window.AndroidBridge`) for SAF file
  access, plus a JS-side promise wrapper (see "Native bridge API").
- Tests: Vitest for web logic; JUnit for Kotlin logic.
- Min SDK 26, target the latest stable SDK. Package id: `dev.personal.excalidroid`.

Before writing code, show me a short plan (repo layout, bridge API, screens) and wait for my
OK if anything is a large structural decision. Work on a feature branch, not main. Make small
commits with clear messages. Don't push.

## Functional requirements

### Open
- "Open" button and Ctrl/Cmd+O. Launches `ACTION_OPEN_DOCUMENT` (MIME `*/*`; do not rely on a
  `.excalidraw` MIME type, it is not registered — filter by extension after pick and accept
  `.excalidraw`, `.json`).
- Call `takePersistableUriPermission(READ|WRITE)` so the URI stays writable across restarts.
- Read the bytes, verify it parses as an Excalidraw scene (`type === "excalidraw"` and an
  `elements` array). Otherwise show an error and do not load it.
- Remember the content SHA-256 of what was loaded ("base hash") and the display name.
- Also handle being launched via an Android "Open with" intent (`ACTION_VIEW` /
  `ACTION_EDIT` on `.excalidraw` files, and `ACTION_SEND`). Add intent filters for these.

### Save
- "Save" (Ctrl/Cmd+S) writes back to the same URI it was opened from.
- "Save as…" uses `ACTION_CREATE_DOCUMENT` (suggested name `<name>.excalidraw`), then
  persist permission and switch the current file to the new URI.
- "New" creates an empty unsaved diagram; the first Save behaves like Save as.
- Show an unsaved-changes indicator (dot in the title bar). Warn before New/Open/back-press
  discards unsaved edits.
- Autosave is optional and OFF by default (setting).

### Safe saving (same rules as my desktop apps)
Implement these in a single, well-tested module (`FileStore`) on the native side, or on the web
side if simpler, but keep it unit-tested:
1. **Refuse non-scenes:** never write something that doesn't parse as an Excalidraw scene.
2. **Conflict check:** before writing, re-read the target and compare its SHA-256 to the base
   hash. If it changed (e.g. Drive synced an edit from elsewhere), ask: *Save as a copy* /
   *Overwrite* / *Cancel*. "Save as a copy" goes through `ACTION_CREATE_DOCUMENT`.
3. **Data-loss guard:** if the save would empty a non-empty diagram, or drop image data
   (`files`) that exists in the file on disk, ask for confirmation first.
4. **Backup:** before overwriting, copy the previous bytes to app-private storage
   (`filesDir/backups/<hash-of-uri>/<timestamp>.excalidraw`). Keep the last 20 per file.
   Backups live outside the user's file location.
5. **Write strategy:** SAF has no atomic rename and it varies by provider. Open the output
   stream with mode `"wt"` (truncate), write, flush, close. Then **read back and compare**
   the bytes/hash to what was written. If the read-back mismatches, restore the file from the
   backup just taken and show a clear error. Document this limitation in the README.
6. Update the base hash after a successful save.

### Reload on resume
- When the app returns to the foreground and the file changed on disk: if there are no unsaved
  edits, reload it automatically (with a brief toast); if there are unsaved edits, leave the
  editor alone and flag that the file changed (the conflict check handles it on save).

### Other features
- **Recents:** last 20 opened/saved files (name, URI, timestamp) stored in app storage; a
  simple drawer/sheet to reopen them. If a persisted permission is gone or the file no longer
  exists, show "unavailable" and offer to remove it.
- **Export PNG** (2x, scene embedded) and **Export SVG**: write through `ACTION_CREATE_DOCUMENT`
  (or the Android share sheet via `ACTION_SEND` as an alternative button).
- **Excalidraw library** (`.excalidrawlib` items): persist in app storage so it survives restarts.
- **Theme:** follow system light/dark; allow a manual override.
- **Mobile UX:** full-screen canvas, safe-area insets, a compact top bar (file name, dirty dot,
  Open / Save / overflow menu). Excalidraw's own touch, pinch-zoom and stylus handling must
  keep working; avoid the WebView or the system swallowing gestures (handle back button,
  disable pull-to-refresh / overscroll, `touch-action` as needed).
- Screen stays awake while the editor is open (optional setting).

## Architecture

```
excalidroid/
  web/                      # web UI project (Vite + React + TS)
    package.json, vite.config.ts
    src/
      app/                  # App shell, top bar, recents sheet, dialogs
      storage/
        FileStorage.ts      # interface: open(), save(), saveAs(), readCurrent(), listRecents()...
        androidStorage.ts   # implementation calling window.AndroidBridge via the promise wrapper
        memoryStorage.ts    # in-memory fake for tests / `vite dev` in a desktop browser
      bridge/bridge.ts      # promise wrapper: callback-id registry, resolve/reject, event listeners
      model/scene.ts        # parse/validate/serialize scene, hashing, empty/data-loss checks
      state/                # dirty tracking, current file, recents
  android/                  # Gradle project (Kotlin)
    app/src/main/java/dev/personal/excalidroid/
      MainActivity.kt       # WebView setup, AssetLoader, back button, onNewIntent, ActivityResult launchers
      AndroidBridge.kt      # @JavascriptInterface methods; runs work off the UI thread; posts results back
      FileStore.kt          # backup, hash, conflict, read-back verify (unit-testable, minimal Android deps)
    app/src/main/assets/web/   # populated by the web build (gitignored)
  README.md
```

### Native bridge API
`@JavascriptInterface` methods are synchronous and called on a WebView background thread, and
the file pickers are asynchronous (`registerForActivityResult`). So design the bridge as
**fire-and-callback**:
- JS calls `AndroidBridge.call(id, method, argsJson)` (single entry point, returns immediately).
- Kotlin does the work (pickers via `ActivityResultLauncher` on the UI thread, file IO on a
  background executor) and replies with `webView.evaluateJavascript("window.__bridgeResolve(id, resultJson)")`
  or `window.__bridgeReject(id, {code, message})`.
- `bridge.ts` wraps this into `Promise`s (id registry, timeouts where sensible) and exposes
  native-initiated events via `window.__bridgeEvent(name, payloadJson)` (e.g. `incomingIntent`,
  `resumed`).
- Only expose `AndroidBridge` to the app's own asset origin. Validate every argument on the
  Kotlin side (treat JS as untrusted input: only URIs the app obtained from a picker or intent).

Methods (all async, errors carry stable codes):
- `pickOpen() -> { uri, name, data, lastModified }`
- `pickCreate({ suggestedName, data }) -> { uri, name }`
- `read({ uri }) -> { data, name, lastModified }`
- `write({ uri, data, expectedBaseHash? }) -> { hash }` (performs backup, conflict check,
  write, read-back verify; rejects with typed errors `CONFLICT`, `VERIFY_FAILED`,
  `PERMISSION_LOST`, `NOT_FOUND`, etc., so the UI can drive the dialogs)
- `getIncomingIntent() -> { uri?, ... }` plus the `incomingIntent` event for intents that
  arrive while running (`onNewIntent`).
- Treat file contents as **UTF-8 text** (`.excalidraw` is JSON); pass as strings, not base64,
  unless large-image performance forces otherwise (then explain the change). Watch for
  `evaluateJavascript` payload size limits with big files; if they bite, serve file data via a
  custom `WebViewAssetLoader` path handler or `shouldInterceptRequest` instead.

Keep UI logic behind the `FileStorage` interface so the whole web app runs and is testable in
a desktop browser with `memoryStorage` (no Android needed for most development).

## Non-goals
- No Google Drive API, no OAuth, no sync service, no accounts, no analytics, no ads.
- No Play Store release work (debug/sideloaded APK is fine; a signed release build script is a bonus).
- No iOS.
- No real-time collaboration.

## Testing & verification
- Unit tests: scene validation, hashing, empty/data-loss detection, recents eviction, backup
  retention (keep 20), conflict decision logic.
- Kotlin tests for `FileStore` (temp dirs / fake `ContentResolver`): backup, read-back verify,
  restore-on-failure.
- Manual test checklist in the README (emulator or device): open from Downloads; open from
  Google Drive provider; edit + save overwrites the same file; change the file externally then
  save triggers conflict dialog; save empty diagram prompts; kill app and reopen via recents
  (permission persisted); "Open with" from the Files app; rotate screen without losing unsaved
  edits; stylus/touch drawing; airplane mode works.
- Provide `make`/npm scripts: `npm run dev` (browser dev with memory storage), `npm test`,
  `npm run build` (in `web/`), plus a top-level `Makefile` (or scripts) with: `make web` (build UI
  and copy into `android/app/src/main/assets/web/`), `make debug` (web + `./gradlew assembleDebug`),
  `make install` (`adb install -r` the debug APK).
- Actually build the debug APK and run the tests before claiming done; report results honestly,
  including anything you could not verify (e.g. no device/emulator available).

## Deliverables
1. The working repo as described, on a feature branch with clean commits.
2. `README.md`: what it is, build/run instructions (Node version, JDK 17 + Android SDK
   requirements, how to install the APK), SAF limitations (no atomic rename, provider
   variance), the safe-save rules, and the manual test checklist.
3. A short list of known limitations and follow-ups.

## Working style
- Be concise; prefer clarity over cleverness.
- Ask before large structural changes or before adding a dependency that isn't listed here.
- Don't commit secrets or keystores. Don't push.
