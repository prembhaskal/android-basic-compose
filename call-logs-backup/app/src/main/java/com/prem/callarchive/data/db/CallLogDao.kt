package com.prem.callarchive.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.prem.callarchive.data.model.CallFilter
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CallLogDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertAll(rows: List<CallLogEntity>): List<Long>

    @Update
    abstract suspend fun updateAll(rows: List<CallLogEntity>)

    @Query("SELECT * FROM call_logs WHERE id = :id")
    abstract suspend fun getById(id: Long): CallLogEntity?

    @Query(
        "SELECT * FROM call_logs " +
            "WHERE (:callType IS NULL OR callType = :callType) " +
            "AND (:hasNotesOnly = 0 OR userNote IS NOT NULL) " +
            "ORDER BY timestampMs DESC"
    )
    abstract fun pagedRaw(callType: Int?, hasNotesOnly: Boolean): PagingSource<Int, CallLogEntity>

    fun paged(filter: CallFilter): PagingSource<Int, CallLogEntity> =
        pagedRaw(filter.callType, filter == CallFilter.HAS_NOTES)

    @Query(
        "SELECT c.* FROM call_logs c " +
            "JOIN call_logs_fts fts ON c.rowid = fts.rowid " +
            "WHERE call_logs_fts MATCH :ftsQuery " +
            "AND (:callType IS NULL OR c.callType = :callType) " +
            "AND (:hasNotesOnly = 0 OR c.userNote IS NOT NULL) " +
            "ORDER BY c.timestampMs DESC"
    )
    abstract fun searchRaw(
        ftsQuery: String,
        callType: Int?,
        hasNotesOnly: Boolean
    ): PagingSource<Int, CallLogEntity>

    fun search(ftsQuery: String, filter: CallFilter): PagingSource<Int, CallLogEntity> =
        searchRaw(ftsQuery, filter.callType, filter == CallFilter.HAS_NOTES)

    @Query(
        "SELECT * FROM call_logs " +
            "WHERE (phoneNumber LIKE :pattern OR normalizedNumber LIKE :pattern) " +
            "AND (:callType IS NULL OR callType = :callType) " +
            "AND (:hasNotesOnly = 0 OR userNote IS NOT NULL) " +
            "ORDER BY timestampMs DESC"
    )
    abstract fun searchDigitsRaw(
        pattern: String,
        callType: Int?,
        hasNotesOnly: Boolean
    ): PagingSource<Int, CallLogEntity>

    fun searchDigits(digits: String, filter: CallFilter): PagingSource<Int, CallLogEntity> =
        searchDigitsRaw("%$digits%", filter.callType, filter == CallFilter.HAS_NOTES)

    @Query(
        "UPDATE call_logs SET userNote = :note, tags = :tags, isSynced = 0, " +
            "updatedAtMs = :now WHERE id = :id"
    )
    abstract suspend fun updateNoteTags(id: Long, note: String?, tags: String?, now: Long)

    @Query(
        "SELECT DISTINCT strftime('%Y-%m', timestampMs / 1000, 'unixepoch') AS month " +
            "FROM call_logs WHERE isSynced = 0 ORDER BY month ASC"
    )
    abstract suspend fun dirtyMonths(): List<String>

    @Query(
        "SELECT * FROM call_logs " +
            "WHERE strftime('%Y-%m', timestampMs / 1000, 'unixepoch') = :yyyyMm " +
            "ORDER BY timestampMs ASC"
    )
    abstract suspend fun byMonth(yyyyMm: String): List<CallLogEntity>

    @Query("UPDATE call_logs SET isSynced = 1 WHERE id IN (:ids)")
    abstract suspend fun markSyncedInternal(ids: List<Long>)

    suspend fun markSynced(ids: List<Long>) {
        if (ids.isNotEmpty()) markSyncedInternal(ids)
    }

    @Query("SELECT * FROM call_logs WHERE dedupHash IN (:hashes)")
    abstract suspend fun byHashInternal(hashes: List<String>): List<CallLogEntity>

    suspend fun byHash(hashes: List<String>): List<CallLogEntity> =
        if (hashes.isEmpty()) emptyList() else byHashInternal(hashes)

    /** Inserts new rows; for existing hashes keeps whichever row has the newer updatedAtMs. */
    @Transaction
    open suspend fun upsertNewer(rows: List<CallLogEntity>) {
        if (rows.isEmpty()) return
        val existing = byHash(rows.map { it.dedupHash }).associateBy { it.dedupHash }
        val toInsert = ArrayList<CallLogEntity>()
        val toUpdate = ArrayList<CallLogEntity>()
        for (row in rows) {
            val current = existing[row.dedupHash]
            when {
                current == null -> toInsert.add(row)
                row.updatedAtMs > current.updatedAtMs -> toUpdate.add(row.copy(id = current.id))
            }
        }
        if (toInsert.isNotEmpty()) insertAll(toInsert)
        if (toUpdate.isNotEmpty()) updateAll(toUpdate)
    }

    @Query(
        "SELECT * FROM call_logs WHERE timestampMs BETWEEN :fromMs AND :toMs " +
            "ORDER BY timestampMs ASC"
    )
    abstract suspend fun inRange(fromMs: Long, toMs: Long): List<CallLogEntity>

    @Query("SELECT COUNT(*) FROM call_logs")
    abstract fun count(): Flow<Int>
}
