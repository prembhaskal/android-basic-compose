package com.prem.callarchive.data.device

import android.content.ContentResolver
import android.content.ContentValues
import android.provider.CallLog
import com.prem.callarchive.data.db.CallLogDao
import com.prem.callarchive.data.model.DateRange
import com.prem.callarchive.data.model.RestoreResult
import com.prem.callarchive.domain.DedupHasher
import com.prem.callarchive.domain.PhoneNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

class CallLogRestorer @Inject constructor(
    private val resolver: ContentResolver,
    private val dao: CallLogDao,
    private val normalizer: PhoneNormalizer
) {
    suspend fun restore(range: DateRange): RestoreResult = withContext(Dispatchers.IO) {
        val archived = dao.inRange(range.fromMs, range.toMs)
        if (archived.isEmpty()) return@withContext RestoreResult(0, 0)

        val existingHashes = readExistingHashes(range)
        var inserted = 0
        var skipped = 0

        for (row in archived) {
            if (row.dedupHash in existingHashes) {
                skipped++
                continue
            }
            val values = ContentValues().apply {
                put(CallLog.Calls.NUMBER, row.phoneNumber)
                put(CallLog.Calls.TYPE, row.callType)
                put(CallLog.Calls.DATE, row.timestampMs)
                put(CallLog.Calls.DURATION, row.durationSec)
                put(CallLog.Calls.NEW, 0)
                put(CallLog.Calls.IS_READ, 1)
                if (!row.contactName.isNullOrBlank()) {
                    put(CallLog.Calls.CACHED_NAME, row.contactName)
                }
                if (!row.simSlot.isNullOrBlank()) {
                    put(CallLog.Calls.PHONE_ACCOUNT_ID, row.simSlot)
                }
            }
            val uri = resolver.insert(CallLog.Calls.CONTENT_URI, values)
            if (uri != null) {
                existingHashes.add(row.dedupHash)
                inserted++
            } else {
                skipped++
            }
        }
        RestoreResult(inserted = inserted, skipped = skipped)
    }

    private fun readExistingHashes(range: DateRange): MutableSet<String> {
        val hashes = HashSet<String>()
        val selection = "${CallLog.Calls.DATE} BETWEEN ? AND ?"
        val args = arrayOf(range.fromMs.toString(), range.toMs.toString())
        resolver.query(
            CallLog.Calls.CONTENT_URI,
            EXISTING_PROJECTION,
            selection,
            args,
            null
        )?.use { cursor ->
            val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
            val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
            val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
            val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
            while (cursor.moveToNext()) {
                val raw = if (numIdx >= 0 && !cursor.isNull(numIdx)) cursor.getString(numIdx) else ""
                val normalized = normalizer.normalize(raw)
                val date = if (dateIdx >= 0 && !cursor.isNull(dateIdx)) cursor.getLong(dateIdx) else 0L
                val dur = if (durIdx >= 0 && !cursor.isNull(durIdx)) cursor.getLong(durIdx) else 0L
                val type = if (typeIdx >= 0 && !cursor.isNull(typeIdx)) cursor.getInt(typeIdx) else 1
                hashes.add(DedupHasher.hash(normalized, date, dur, type))
            }
        }
        return hashes
    }

    companion object {
        private val EXISTING_PROJECTION = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.TYPE
        )
    }
}
