package com.prem.callarchive.data.db

import androidx.room.Entity
import androidx.room.Fts4

@Fts4(contentEntity = CallLogEntity::class)
@Entity(tableName = "call_logs_fts")
data class CallLogFts(
    val phoneNumber: String?,
    val normalizedNumber: String?,
    val contactName: String?,
    val userNote: String?,
    val tags: String?
)
