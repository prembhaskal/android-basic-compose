package com.prem.callarchive.data.device

import android.database.Cursor
import android.provider.CallLog
import com.prem.callarchive.data.db.CallLogEntity
import com.prem.callarchive.domain.DedupHasher
import com.prem.callarchive.domain.PhoneNormalizer

fun Cursor.toEntity(normalizer: PhoneNormalizer, now: Long): CallLogEntity {
    val rawNumber = getStringOrNull(CallLog.Calls.NUMBER).orEmpty()
    val normalized = normalizer.normalize(rawNumber)
    val contactName = getStringOrNull(CallLog.Calls.CACHED_NAME)?.takeIf { it.isNotBlank() }
    val callType = getIntOrDefault(CallLog.Calls.TYPE, CallLog.Calls.INCOMING_TYPE)
    val timestampMs = getLongOrDefault(CallLog.Calls.DATE, 0L)
    val durationSec = getLongOrDefault(CallLog.Calls.DURATION, 0L)
    val simSlot = getStringOrNull(CallLog.Calls.PHONE_ACCOUNT_ID)?.takeIf { it.isNotBlank() }
    val dedupHash = DedupHasher.hash(normalized, timestampMs, durationSec, callType)

    return CallLogEntity(
        dedupHash = dedupHash,
        phoneNumber = rawNumber,
        normalizedNumber = normalized,
        contactName = contactName,
        callType = callType,
        timestampMs = timestampMs,
        durationSec = durationSec,
        simSlot = simSlot,
        userNote = null,
        tags = null,
        isSynced = false,
        updatedAtMs = now
    )
}

private fun Cursor.getStringOrNull(column: String): String? {
    val idx = getColumnIndex(column)
    return if (idx >= 0 && !isNull(idx)) getString(idx) else null
}

private fun Cursor.getIntOrDefault(column: String, default: Int): Int {
    val idx = getColumnIndex(column)
    return if (idx >= 0 && !isNull(idx)) getInt(idx) else default
}

private fun Cursor.getLongOrDefault(column: String, default: Long): Long {
    val idx = getColumnIndex(column)
    return if (idx >= 0 && !isNull(idx)) getLong(idx) else default
}
