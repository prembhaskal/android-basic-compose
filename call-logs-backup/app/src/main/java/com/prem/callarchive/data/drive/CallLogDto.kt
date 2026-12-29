package com.prem.callarchive.data.drive

import com.prem.callarchive.data.db.CallLogEntity
import kotlinx.serialization.Serializable

@Serializable
data class CallLogDto(
    val dedupHash: String,
    val phoneNumber: String,
    val normalizedNumber: String,
    val contactName: String? = null,
    val callType: Int,
    val timestampMs: Long,
    val durationSec: Long,
    val simSlot: String? = null,
    val userNote: String? = null,
    val tags: String? = null,
    val updatedAtMs: Long
)

fun CallLogEntity.toDto(): CallLogDto = CallLogDto(
    dedupHash = dedupHash,
    phoneNumber = phoneNumber,
    normalizedNumber = normalizedNumber,
    contactName = contactName,
    callType = callType,
    timestampMs = timestampMs,
    durationSec = durationSec,
    simSlot = simSlot,
    userNote = userNote,
    tags = tags,
    updatedAtMs = updatedAtMs
)

fun CallLogDto.toEntity(isSynced: Boolean = true): CallLogEntity = CallLogEntity(
    dedupHash = dedupHash,
    phoneNumber = phoneNumber,
    normalizedNumber = normalizedNumber,
    contactName = contactName,
    callType = callType,
    timestampMs = timestampMs,
    durationSec = durationSec,
    simSlot = simSlot,
    userNote = userNote,
    tags = tags,
    isSynced = isSynced,
    updatedAtMs = updatedAtMs
)
