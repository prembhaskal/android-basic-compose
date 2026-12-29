package com.prem.callarchive.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [CallLogEntity::class, CallLogFts::class, SyncMetadataEntity::class],
    version = 1,
    exportSchema = true
)
abstract class CallArchiveDatabase : RoomDatabase() {
    abstract fun callLogDao(): CallLogDao
    abstract fun syncMetadataDao(): SyncMetadataDao
}
