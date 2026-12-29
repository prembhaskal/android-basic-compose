package com.prem.callarchive.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncMetadataDao {

    @Query("SELECT value FROM sync_metadata WHERE key = :key")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putInternal(entity: SyncMetadataEntity)

    suspend fun put(key: String, value: String) {
        putInternal(SyncMetadataEntity(key, value))
    }

    @Query("SELECT value FROM sync_metadata WHERE key = :key")
    fun observe(key: String): Flow<String?>
}
