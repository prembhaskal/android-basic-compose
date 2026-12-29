# TASKS — Unlimited Call History Archive

Package: `com.prem.callarchive`. Paths below are relative to `app/src/main/java/com/prem/callarchive/` unless they start with `app/`, `gradle/` or `test:` (= `app/src/test/java/com/prem/callarchive/`).

Each task ends with `./gradlew assembleDebug testDebugUnitTest` green. Pause for approval between tasks.

---

## T1 — Project setup
| File | Contents |
|---|---|
| `settings.gradle.kts`, `build.gradle.kts` | Plugins: AGP, Kotlin, Compose, KSP, Hilt, kotlinx-serialization |
| `gradle/libs.versions.toml` | Compose BOM, Material3, Navigation, Lifecycle, Room 2.8.x, Paging 3, WorkManager, Hilt, play-services-auth (21.4+), libphonenumber, kotlinx-serialization, OkHttp, DataStore |
| `app/build.gradle.kts` | `compileSdk=36`, `targetSdk=36`, `minSdk=26`, KSP args `room.schemaLocation` |
| `app/src/main/AndroidManifest.xml` | `READ_CALL_LOG`, `WRITE_CALL_LOG`, `INTERNET`, `ACCESS_NETWORK_STATE`; `<queries>` for `ACTION_DIAL`; WorkManager default initializer removed (Hilt worker factory) |
| `CallArchiveApp.kt` | `@HiltAndroidApp class CallArchiveApp : Application()` (gains `Configuration.Provider` in T6 for the Hilt worker factory) |
| `MainActivity.kt` | `@AndroidEntryPoint class MainActivity : ComponentActivity()` — `enableEdgeToEdge()` + `setContent {}` |

**AC:** Empty app installs on API 26 and API 36 emulators, draws edge-to-edge, predictive back works.

## T2 — Room data layer
| File | Signature |
|---|---|
| `data/db/CallLogEntity.kt` | `@Entity("call_logs", indices=[dedup_hash unique, timestamp_ms, normalized_number, is_synced]) data class CallLogEntity(...)` (fields per SPEC) |
| `data/db/CallLogFts.kt` | `@Fts4(contentEntity = CallLogEntity::class) @Entity("call_logs_fts") data class CallLogFts(phoneNumber, normalizedNumber, contactName, userNote, tags)` |
| `data/db/SyncMetadataEntity.kt` | `@Entity("sync_metadata") data class SyncMetadataEntity(@PrimaryKey val key: String, val value: String)` |
| `data/db/CallLogDao.kt` | `suspend fun insertAll(rows: List<CallLogEntity>): List<Long>` (IGNORE) · `fun paged(filter: CallFilter): PagingSource<Int, CallLogEntity>` · `fun search(ftsQuery: String, filter: CallFilter): PagingSource<Int, CallLogEntity>` · `fun searchDigits(digits: String, filter: CallFilter): PagingSource<Int, CallLogEntity>` (`LIKE '%digits%'` on number columns, used for digit-only queries) · `suspend fun getById(id: Long): CallLogEntity?` · `suspend fun updateNoteTags(id: Long, note: String?, tags: String?, now: Long)` (sets `is_synced=0`) · `suspend fun dirtyMonths(): List<String>` · `suspend fun byMonth(yyyyMm: String): List<CallLogEntity>` · `suspend fun markSynced(ids: List<Long>)` · `suspend fun byHash(hashes: List<String>): List<CallLogEntity>` · `suspend fun upsertNewer(rows: List<CallLogEntity>)` · `suspend fun inRange(fromMs: Long, toMs: Long): List<CallLogEntity>` · `fun count(): Flow<Int>` |
| `data/db/SyncMetadataDao.kt` | `suspend fun get(key: String): String?` · `suspend fun put(key: String, value: String)` · `fun observe(key: String): Flow<String?>` |
| `data/db/CallArchiveDatabase.kt` | `@Database(entities=[CallLogEntity, CallLogFts, SyncMetadataEntity], version=1, exportSchema=true)` |
| `data/model/CallFilter.kt` | `enum class CallFilter { ALL, MISSED, INCOMING, OUTGOING, HAS_NOTES }` |
| `di/DatabaseModule.kt` | `@Provides` DB + DAOs |

**AC:** `test:data/db/CallLogDaoTest.kt` (Robolectric, in-memory) — duplicate hash ignored, FTS finds note text, note edit flips `is_synced` to 0 and bumps `updated_at_ms`.

## T3 — Hashing & phone normalization
| File | Signature |
|---|---|
| `domain/DedupHasher.kt` | `object DedupHasher { fun hash(normalizedNumber: String, timestampMs: Long, durationSec: Long, callType: Int): String }` (SHA-256 hex of `n\|t\|d\|c`) |
| `domain/PhoneNormalizer.kt` | `class PhoneNormalizer(private val defaultRegion: String) { fun normalize(raw: String?): String }` — E.164 or trimmed raw; `""` for null/private |
| `domain/RegionProvider.kt` | `fun resolveRegion(context: Context): String` — SIM ISO → network ISO → `Locale.getDefault().country` |

**AC:** `test:domain/DedupHasherTest.kt` + `test:domain/PhoneNormalizerTest.kt` pass (stable hash, local/intl/short-code/private cases).

## T4 — CallLogReader & CallLogRestorer
| File | Signature |
|---|---|
| `data/device/CallLogReader.kt` | `class CallLogReader @Inject constructor(resolver: ContentResolver, dao: CallLogDao, meta: SyncMetadataDao, normalizer: PhoneNormalizer) { suspend fun ingest(): Int }` — returns rows inserted; queries `DATE > last_device_read_ms - OVERLAP_MS` (24 h), duplicates dropped by hash |
| `data/device/CallLogCursorMapper.kt` | `fun Cursor.toEntity(normalizer: PhoneNormalizer, now: Long): CallLogEntity` (pure, testable) |
| `data/device/CallLogRestorer.kt` | `class CallLogRestorer @Inject constructor(resolver: ContentResolver, dao: CallLogDao) { suspend fun restore(range: DateRange): RestoreResult }` |
| `data/model/DateRange.kt` | `data class DateRange(val fromMs: Long, val toMs: Long)` + `companion fun last(days: Int)`, `ALL` |
| `data/model/RestoreResult.kt` | `data class RestoreResult(val inserted: Int, val skipped: Int)` |

**AC:** Running `ingest()` twice inserts 0 rows the second time; `restore()` twice inserts 0 rows the second time (Robolectric fake provider).

## T5 — Google auth
| File | Signature |
|---|---|
| `data/auth/GoogleAuthManager.kt` | `AuthorizationClient` only (no Credential Manager): `suspend fun authorizeDrive(): AuthResult` (scopes `drive.appdata` + `email`) · `suspend fun accessTokenOrNull(): String?` (silent, for worker) · `suspend fun disconnect()` (`revokeAccess`) · `val account: StateFlow<String?>` |
| `data/auth/AuthResult.kt` | `sealed interface AuthResult { data class Granted(val token: String); data class NeedsConsent(val intent: PendingIntent); data class Error(val t: Throwable) }` |
| `app/src/main/res/values/google.xml` | `TODO` placeholder `web_client_id`; README note for package name + SHA-1 |

**AC:** On device, connect → consent → `accessTokenOrNull()` non-null; disconnect → null and account cleared.

## T6 — Drive sync + WorkManager
| File | Signature |
|---|---|
| `data/drive/DriveApi.kt` | Direct REST via OkHttp + bearer token (no Drive Java client): `suspend fun list(token): List<DriveFile>` · `suspend fun download(token, id): ByteArray` · `suspend fun create(token, name, bytes): String` · `suspend fun update(token, id, bytes)` (spaces=`appDataFolder`) |
| `data/drive/ChunkCodec.kt` | `fun encode(rows: List<CallLogEntity>): ByteArray` / `fun decode(bytes: ByteArray): List<CallLogDto>` (JSON + GZIP) |
| `data/drive/CallLogDto.kt` | `@Serializable data class CallLogDto(...)` + `toEntity()` / `toDto()` |
| `data/drive/DriveSyncManager.kt` | `suspend fun sync(): SyncResult` (pull → merge newer `updated_at_ms` → push dirty months) · `val status: StateFlow<SyncStatus>` |
| `data/drive/SyncStatus.kt` | `sealed interface SyncStatus { Idle; Running; Success(atMs); Error(msg); NotSignedIn }` |
| `work/SyncWorker.kt` | `@HiltWorker class SyncWorker : CoroutineWorker` — `ingest()` then `sync()` |
| `work/SyncScheduler.kt` | `fun schedulePeriodic(hours: Long)` · `fun cancelPeriodic()` · `fun syncNow()` |
| `data/prefs/UserPreferences.kt` | DataStore: `val autoSync: Flow<AutoSyncSettings>` · `suspend fun setAutoSync(enabled: Boolean, intervalHours: Long)`; `data class AutoSyncSettings(val enabled: Boolean, val intervalHours: Long)` |
| `app/proguard-rules.pro` | keep `@Serializable` DTOs |

**AC:** `test:data/drive/ChunkCodecTest.kt` round-trips; `test:data/drive/MergeTest.kt` keeps newer note; `assembleRelease` (minified) syncs successfully on device.

## T7 — Compose UI
| File | Signature |
|---|---|
| `ui/nav/AppNavHost.kt` | `@Composable fun AppNavHost(navController: NavHostController, startOnboarding: Boolean)` |
| `ui/onboarding/OnboardingScreen.kt` + `OnboardingViewModel.kt` | value prop → `DisclosureDialog` → `READ_CALL_LOG` request → optional Drive connect; denial → App Info link |
| `ui/home/HomeScreen.kt` + `HomeViewModel.kt` | `val items: Flow<PagingData<HomeItem>>` (date headers via `insertSeparators`); `fun onQuery(q: String)`; `fun onFilter(f: CallFilter)` |
| `ui/detail/CallDetailSheet.kt` + `CallDetailViewModel.kt` | `fun save(note: String?, tags: List<String>)`; call back via `ACTION_DIAL` |
| `ui/settings/SettingsScreen.kt` + `SettingsViewModel.kt` | connect/disconnect, Sync Now, last-sync + count, auto-sync toggle/interval, Export CSV, Restore to Phone (range picker → confirmation dialog showing count/range & ~500-row cap warning → second confirmation requiring user to type `Restore` to enable action → `WRITE_CALL_LOG` request at final confirm) |
| `data/export/CsvExporter.kt` | `suspend fun export(uri: Uri, range: DateRange): Int` (SAF `CreateDocument("text/csv")`, streamed) |

**AC:** Fresh install → onboarding → feed shows calls; search/filter/note edit/sync/CSV/restore all work manually on device.

---

## Decisions
- **Restore UX:** warn about the ~500-row system cap, default range "Last 30 days", set `NEW=0` and `IS_READ=1` on inserted rows, and require two confirmations (the second one makes the user type `Restore`).
- **Cross-device duplicates:** accepted. The hash stays as in SPEC. A "possible duplicate" label may come later.
- **Ingestion overlap:** re-read the last 24 hours on each run; the hash drops duplicates.
- **Drive:** direct REST calls with OkHttp, not the Drive Java client. A dirty month is rebuilt from all local rows for that month, and the app pulls and merges before each push.
- **Sign-in:** `AuthorizationClient` only, no Credential Manager. Disconnect uses `revokeAccess`.
- **Number search:** digit-only queries use `LIKE`; other queries use FTS4.

## Open notes
- **DataStore for preferences.** Auto-sync toggle and interval live in DataStore; `sync_metadata` keeps the sync cursors only.
- **Play policy risk.** `READ_CALL_LOG` and `WRITE_CALL_LOG` need the Permissions Declaration Form under the "device backup/restore" exception. Approval is not guaranteed. Plan for sideloading or internal testing first.
