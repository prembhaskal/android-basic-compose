package com.prem.callarchive.data.device

import android.content.ContentResolver
import android.provider.CallLog
import com.prem.callarchive.data.db.CallLogDao
import com.prem.callarchive.data.db.CallLogEntity
import com.prem.callarchive.data.db.SyncMetadataDao
import com.prem.callarchive.domain.PhoneNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class CallLogReader @Inject constructor(
    private val resolver: ContentResolver,
    private val dao: CallLogDao,
    private val meta: SyncMetadataDao,
    private val normalizer: PhoneNormalizer
) {
    suspend fun ingest(nowMs: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        val lastRead = meta.get(KEY_LAST_DEVICE_READ_MS)?.toLongOrNull() ?: 0L
        val sinceMs = if (lastRead > 0L) (lastRead - OVERLAP_MS).coerceAtLeast(0L) else 0L

        val selection = "${CallLog.Calls.DATE} > ?"
        val selectionArgs = arrayOf(sinceMs.toString())
        val sortOrder = "${CallLog.Calls.DATE} ASC"

        val rows = ArrayList<CallLogEntity>()
        var maxTimestamp = lastRead

        resolver.query(
            CallLog.Calls.CONTENT_URI,
            PROJECTION,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val entity = cursor.toEntity(normalizer, nowMs)
                rows.add(entity)
                if (entity.timestampMs > maxTimestamp) {
                    maxTimestamp = entity.timestampMs
                }
            }
        }

        if (rows.isEmpty()) return@withContext 0

        var inserted = 0
        for (batch in rows.chunked(BATCH_SIZE)) {
            inserted += dao.insertAll(batch).count { it != -1L }
        }
        if (maxTimestamp > lastRead) {
            meta.put(KEY_LAST_DEVICE_READ_MS, maxTimestamp.toString())
        }
        inserted
    }

    companion object {
        const val KEY_LAST_DEVICE_READ_MS = "last_device_read_ms"
        val OVERLAP_MS: Long = TimeUnit.HOURS.toMillis(24)
        private const val BATCH_SIZE = 500
        private val PROJECTION = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.PHONE_ACCOUNT_ID
        )
    }
}
