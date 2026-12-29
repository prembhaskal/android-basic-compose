package com.prem.callarchive.data.drive

import com.prem.callarchive.data.auth.GoogleAuthManager
import com.prem.callarchive.data.db.CallLogDao
import com.prem.callarchive.data.db.SyncMetadataDao
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DriveSyncManager @Inject constructor(
    private val auth: GoogleAuthManager,
    private val api: DriveApi,
    private val dao: CallLogDao,
    private val meta: SyncMetadataDao
) {
    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    suspend fun sync(nowMs: Long = System.currentTimeMillis()): SyncResult {
        val token = auth.accessTokenOrNull()
        if (token == null) {
            _status.value = SyncStatus.NotSignedIn
            return SyncResult(0, 0, error = "Not signed in to Google Drive")
        }

        _status.value = SyncStatus.Running
        return try {
            val remoteFiles = api.list(token)
                .filter { it.name.startsWith(CHUNK_PREFIX) && it.name.endsWith(CHUNK_SUFFIX) }
                .associateBy { it.name }

            var pulled = 0
            for (file in remoteFiles.values) {
                val bytes = api.download(token, file.id)
                if (bytes.isEmpty()) continue
                val remoteRows = ChunkCodec.decode(bytes).map { it.toEntity(isSynced = true) }
                if (remoteRows.isNotEmpty()) {
                    dao.upsertNewer(remoteRows)
                    pulled += remoteRows.size
                }
            }

            val dirtyMonths = dao.dirtyMonths()
            var pushedMonths = 0
            for (yyyyMm in dirtyMonths) {
                val fullMonth = dao.byMonth(yyyyMm)
                if (fullMonth.isEmpty()) continue
                val payload = ChunkCodec.encode(fullMonth)
                val fileName = chunkFileName(yyyyMm)
                val existing = remoteFiles[fileName]
                if (existing != null) {
                    api.update(token, existing.id, payload)
                } else {
                    api.create(token, fileName, payload)
                }
                dao.markSynced(fullMonth.map { it.id })
                pushedMonths++
            }

            meta.put(KEY_LAST_DRIVE_SYNC_MS, nowMs.toString())
            _status.value = SyncStatus.Success(nowMs)
            SyncResult(pulled = pulled, pushedMonths = pushedMonths)
        } catch (t: Throwable) {
            val msg = t.message ?: t::class.java.simpleName
            _status.value = SyncStatus.Error(msg)
            SyncResult(0, 0, error = msg)
        }
    }

    companion object {
        const val KEY_LAST_DRIVE_SYNC_MS = "last_drive_sync_ms"
        private const val CHUNK_PREFIX = "calls_"
        private const val CHUNK_SUFFIX = ".json.gz"

        fun chunkFileName(yyyyMm: String): String =
            "$CHUNK_PREFIX${yyyyMm.replace('-', '_')}$CHUNK_SUFFIX"
    }
}
