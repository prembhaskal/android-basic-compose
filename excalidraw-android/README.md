# Excalidroid

An offline Android wrapper around [Excalidraw](https://github.com/excalidraw/excalidraw) that opens `.excalidraw` files via Android's **Storage Access Framework (SAF)** and saves changes back to the exact same file (true in-place overwrite, not "download a copy").

No cloud backend, no OAuth, no accounts, no `INTERNET` permission — everything runs locally.

## Prerequisites

- **Node.js** 20+ and `npm`
- **JDK 17**
- **Android SDK** (platform 36 / build-tools 36; set `ANDROID_HOME` or `android/local.properties` with `sdk.dir=/path/to/Android/sdk`)
- `adb` (for installing onto a device or emulator)

## Build & Run

```bash
# 1. Install web dependencies
make web-install

# 2. Run web UI in a desktop browser (uses in-memory storage, no Android needed)
cd web && npm run dev

# 3. Run all unit tests (Vitest + Kotlin JUnit)
make test

# 4. Build web bundle and assemble debug or release APK
#    Debug:   android/app/build/outputs/apk/debug/app-debug.apk
#    Release: android/app/build/outputs/apk/release/app-release.apk
make debug
make release

# 5. Install onto a connected device/emulator
make install          # debug APK
make install-release  # release APK
```

To sign release builds with your own key instead of the default debug keystore, create a gitignored `android/keystore.properties` with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.

## Safe-Save Rules

Every overwrite goes through `FileStore.safeWrite` (`android/app/src/main/java/dev/personal/excalidroid/FileStore.kt`):

1. **Refuse non-scenes:** Payload must be valid UTF-8 JSON with `type === "excalidraw"` and an `elements` array.
2. **Conflict check:** Before writing, the target URI is re-read and hashed (SHA-256). If it differs from the base hash loaded in the editor (e.g. Google Drive synced a change from another device), saving stops and prompts: **Save as a copy** / **Overwrite** / **Cancel**.
3. **Data-loss guard:** If the save would empty a non-empty diagram or drop embedded image data (`files[fileId].dataURL`) for image elements still present, saving stops and asks for confirmation.
4. **Local backups:** Before overwriting, the previous bytes are copied to app-private storage (`filesDir/backups/<sha256-of-uri>/<timestamp>.excalidraw`), keeping the last 20 per file.
5. **Truncate-write + read-back verify:** Writes with SAF mode `"wt"` (falling back to `"w"` if a provider rejects `"wt"`), flushes/closes, then immediately re-reads the target and compares bytes/SHA-256. If read-back fails or mismatches, the backup just taken is restored best-effort and an error is shown.
6. **Base hash update:** Updated only after read-back verification succeeds.

## SAF Limitations

- **No atomic rename:** Unlike desktop filesystems, Android's SAF does not expose atomic temp-file-and-rename on a single `content://` URI. Excalidroid mitigates this by taking a local backup first, writing with `"wt"`, and verifying read-back (restoring from backup on mismatch).
- **Provider variance:** Document providers (local storage, SD card, Google Drive, OneDrive, Nextcloud) differ in how they implement `"wt"` truncation, `takePersistableUriPermission`, and `COLUMN_LAST_MODIFIED`. Some providers (e.g. certain `ACTION_SEND` shares) grant only temporary or read-only access; in that case, use **Save as…**.

## Manual Test Checklist (Device / Emulator)

- [ ] Open a `.excalidraw` file from Downloads; edit and Save; verify the original file is overwritten in place.
- [ ] Open a `.excalidraw` file from the Google Drive document provider; edit and Save; verify Drive syncs the updated file.
- [ ] Modify an open file externally, then tap Save; verify the conflict dialog appears with *Save as a copy* / *Overwrite* / *Cancel*.
- [ ] Clear all elements of a non-empty diagram and tap Save; verify the data-loss confirmation dialog appears.
- [ ] Force-stop the app, relaunch, and reopen the file from **Recents** (verifies persisted SAF permission).
- [ ] Revoke or delete a recent file externally, open **Recents**, verify it shows *Unavailable* and can be removed.
- [ ] Tap a `.excalidraw` file in the Files app → **Open with Excalidroid** (both cold start and warm start).
- [ ] Rotate the screen while holding unsaved edits; verify the canvas and dirty state are preserved.
- [ ] Test touch drawing, pinch-zoom, and stylus input; verify back-press prompts when unsaved edits exist.
- [ ] Enable Airplane Mode; verify opening, editing, saving, and exporting PNG/SVG all work completely offline.

## Known Limitations & Follow-ups

- **No backup browser UI:** Local backups are retained in `filesDir/backups/` (last 20 per URI) and auto-restored on read-back failure, but browsing/restoring older backups manually currently requires `adb` or a future UI screen.
- **Large files:** Read payloads over 512 KB are served via a one-time local `WebViewAssetLoader` blob endpoint (`/__bridge_blob/<token>`) to avoid `evaluateJavascript` IPC limits; writes still pass UTF-8 JSON across `@JavascriptInterface` (fine for typical scenes, though multi-tens-of-MB embedded images could be moved to a chunked or `fetch` upload path if needed).
