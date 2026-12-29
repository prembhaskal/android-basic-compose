# Project Specification: Unlimited Call History Archive (Android)

You are my senior Android engineer. Help me build a clean, offline-first Android app that solves Android's local call-log cap (~500–1,000 entries) by incrementally archiving call logs to the user's personal Google Drive, giving them unlimited searchable history, custom call notes/tags, and CSV export.

## Core Product Constraints
- **Platform:** Android only.
- **Primary UX:** Auto-archive, instant offline search/filtering, notes & tags on any call, and manual CSV export via Storage Access Framework (SAF).
- **Play Store Compliance Requirement:** Because Google Play requires `READ_CALL_LOG` backup apps to support restoring back to the device's default phone handler, include a clean **"Restore to Phone"** feature tucked inside **Settings** (with a date-range picker like Last 30 days / 90 days / All / Custom). Do NOT clutter the main UI with restore prompts.
- **No Backend Servers:** All user data stays locally on the device and in the user's personal Google Drive (`appDataFolder` scope).

## Tech Stack & Current Android Standards
- **Language & UI:** Kotlin, Jetpack Compose, Material 3, Navigation Compose, MVVM + unidirectional StateFlow.
- **SDK Targets:** `compileSdk = 36`, `targetSdk = 36` (Android 16), `minSdk = 26`.
- **Android 16 Compliance:** Handle mandatory edge-to-edge UI properly (`enableEdgeToEdge()` + window insets) and support predictive back.
- **Local DB:** Room **2.8.x** (latest stable 2.8.5+) using **KSP** (NOT KAPT; do NOT use Room 3.0 / `androidx.room3` for MVP stability), plus **Paging 3** (`room-paging`) and an **FTS4** virtual table for fast full-text search.
- **Background Work:** AndroidX `WorkManager` (`PeriodicWorkRequest` every 6–12 hours, `NetworkType.CONNECTED` constraint, plus one-time manual sync trigger).
- **Dependency Injection:** Keep it simple—Hilt (with KSP) or manual AppContainer. Recommend Hilt if scaffolding from scratch.
- **Google Auth & Drive API:**
  - **Authentication:** Android **Credential Manager API** (do NOT use deprecated `GoogleSignIn` / `GoogleSignInOptions`).
  - **Authorization:** Play Services **`AuthorizationClient`** requesting `DriveScopes.DRIVE_APPDATA`.
  - **Account Disconnect:** Support disconnecting Google account in Settings using `AuthorizationClient.revokeAccess()` + Credential Manager `clearCredentialState()`.
  - **Cloud Sync:** Google Drive REST API v3 targeting `spaces="appDataFolder"` (hidden folder). Note: add required **R8 / ProGuard keep rules** for Drive REST API client/model classes so signed release builds don't break serialization.
  - **Serialization:** Kotlinx Serialization (or Gson) + GZIP compression.
- **Phone Number Normalization:** Use `libphonenumber` (Google's library) or `PhoneNumberUtils` with device SIM/locale country ISO fallback to produce E.164 format; retain raw number if unparseable (e.g., private/short codes).

## Database Schema (Room / SQLite)

```sql
CREATE TABLE call_logs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    dedup_hash TEXT NOT NULL UNIQUE,      -- SHA-256 of (normalized_number|timestamp_ms|duration_sec|call_type)
    phone_number TEXT NOT NULL,           -- Raw number as recorded by Android
    normalized_number TEXT NOT NULL,      -- E.164 format when possible
    contact_name TEXT,                    -- Cached name at call time (nullable)
    call_type INTEGER NOT NULL,           -- 1: Incoming, 2: Outgoing, 3: Missed, 5: Rejected, etc.
    timestamp_ms INTEGER NOT NULL,        -- Epoch milliseconds
    duration_sec INTEGER NOT NULL,        -- Duration in seconds
    sim_slot TEXT,                        -- Dual-SIM subscription_id / phone account ID (nullable)
    user_note TEXT,                       -- Custom note added by user (nullable)
    tags TEXT,                            -- Comma-separated tags or JSON array string (nullable)
    is_synced INTEGER NOT NULL DEFAULT 0, -- 0 = dirty / needs upload, 1 = synced to Drive
    updated_at_ms INTEGER NOT NULL        -- Updated whenever note/tags change for conflict resolution
);

CREATE INDEX idx_call_timestamp ON call_logs(timestamp_ms DESC);
CREATE INDEX idx_call_number ON call_logs(normalized_number);
CREATE INDEX idx_call_sync ON call_logs(is_synced);

CREATE TABLE sync_metadata (
    key TEXT PRIMARY KEY,                 -- e.g., 'last_device_read_ms', 'last_drive_sync_ms'
    value TEXT NOT NULL
);
```

Also create a Room **FTS4** table indexed on `phone_number`, `normalized_number`, `contact_name`, `user_note`, and `tags` so search stays instant across 100,000+ rows.

## Key Engineering Flows & Edge Cases
1. **Incremental Device Ingestion (`CallLogReader`):**
   - Query `CallLog.Calls.CONTENT_URI` where `DATE > last_device_read_ms` ordered by `DATE ASC`.
   - Handle null/empty numbers (private/unknown callers), null `CACHED_NAME`, and dual-SIM `PHONE_ACCOUNT_ID`.
   - Insert with `OnConflictStrategy.IGNORE` using `dedup_hash` so duplicate entries never appear even after switching phones or restoring backups.
2. **Incremental Drive Sync (`DriveSyncManager`):**
   - Group dirty records (`is_synced = 0`) by year-month into compressed JSON chunks (`calls_YYYY_MM.json.gz`) in Drive `appDataFolder`.
   - When pulling from Drive on a new device/reinstall: download all chunks, decompress, and merge by `dedup_hash`. If a record already exists, keep whichever has the newer `updated_at_ms` (preserving edited notes/tags).
   - Remember: files in `appDataFolder` cannot be shared, trashed, or moved to My Drive. Support overwriting existing monthly chunk files via `files().update(...)` rather than creating duplicate files with the same name.
   - Store `last_drive_sync_ms` and sync status/error state cleanly for the UI.
   - Editing a call's note or tags must set `is_synced = 0` and bump `updated_at_ms`.
3. **Restore to Native Dialer (`CallLogRestorer`):**
   - Located in Settings → Restore to Phone.
   - Let the user pick a date range before writing.
   - Check existing `CallLog.Calls` entries in that same range before calling `contentResolver.insert(CallLog.Calls.CONTENT_URI, values)` to avoid creating duplicates in the phone's native dialer.
   - Request `WRITE_CALL_LOG` ONLY when the user explicitly taps Restore (not during onboarding).
4. **Play Store Permission UX:**
   - Show a clear **Prominent Disclosure screen/dialog** explaining why Call Log access is needed and stating data goes only to the user's personal Google Drive *before* launching Android's system permission dialog for `READ_CALL_LOG`.
   - Gracefully handle permission denial and "Don't ask again" states (link to App Info settings).
5. **UI Screens (Keep MVP Focused):**
   - **Onboarding / Disclosure:** Short value prop → Prominent Disclosure → `READ_CALL_LOG` permission → Optional Google Drive sign-in.
   - **Home (Call History Feed):** Paging 3 list grouped by date (Today, Yesterday, Month/Year), call type icon, contact name/number, duration, SIM badge, note indicator, quick search bar, and filter chips (All / Missed / Incoming / Outgoing / Has Notes).
   - **Call Detail Sheet / Screen:** Full metadata, add/edit note & tags, call back button (`ACTION_DIAL` — no `CALL_PHONE` permission needed).
   - **Settings:** Google account connect/disconnect, Sync Now button + last synced timestamp + total archived calls count, auto-sync toggle/interval, Export CSV (SAF), and **Restore to Phone**.

## How We Should Build This (Step-by-Step)
Do NOT generate the entire app in one giant dump. Work through these phases one at a time, confirm each compiles cleanly (run `./gradlew assembleDebug` when ready), and pause for my approval between phases:

1. **Phase 1 — Project Setup & Data Layer:** Gradle version catalog (`libs.versions.toml`), dependencies, manifest permissions, Room entities/DAOs/FTS4/database, `dedup_hash` utility, and phone normalizer. Include unit tests for hashing and normalization.
2. **Phase 2 — CallLog Reader & Restorer:** `CallLogReader` (incremental ingestion into Room) and `CallLogRestorer` (deduplicated write-back with date range).
3. **Phase 3 — Google Auth & Drive Sync:** Credential Manager + `AuthorizationClient` helper, `DriveSyncManager` (monthly `.json.gz` upload/merge), `WorkManager` periodic worker, and R8/ProGuard rules. Leave clear `TODO` placeholders for my Google Cloud Console package name / SHA-1 setup.
4. **Phase 4 — Compose UI:** Onboarding + Prominent Disclosure, Home feed with Paging 3 + FTS search + filters, Call Detail note/tag editor, and Settings (Sync status, Disconnect, CSV Export via SAF, Restore to Phone).

Start by inspecting the workspace (or confirming if it's empty), proposing the folder/package structure, and creating **Phase 1**. Ask me for my preferred package name (e.g., `com.yourname.callarchive`) before hardcoding it.