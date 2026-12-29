package com.prem.callarchive.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "call_logs",
    indices = [
        Index(value = ["dedupHash"], unique = true),
        Index(value = ["timestampMs"]),
        Index(value = ["normalizedNumber"]),
        Index(value = ["isSynced"])
    ]
)
data class CallLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dedupHash: String,
    val phoneNumber: String,
    val normalizedNumber: String,
    val contactName: String?,
    val callType: Int,
    val timestampMs: Long,
    val durationSec: Long,
    val simSlot: String?,
    val userNote: String?,
    val tags: String?,
    val isSynced: Boolean,
    val updatedAtMs: Long
)
