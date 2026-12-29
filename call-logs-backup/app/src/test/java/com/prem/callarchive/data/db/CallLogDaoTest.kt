package com.prem.callarchive.data.db

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.prem.callarchive.data.model.CallFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CallLogDaoTest {

    private lateinit var db: CallArchiveDatabase
    private lateinit var dao: CallLogDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CallArchiveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.callLogDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun row(
        dedupHash: String = "hash-1",
        userNote: String? = null,
        updatedAtMs: Long = 100L,
        isSynced: Boolean = false
    ) = CallLogEntity(
        dedupHash = dedupHash,
        phoneNumber = "5550100",
        normalizedNumber = "+15550100",
        contactName = "Alice",
        callType = 1,
        timestampMs = 1_700_000_000_000L,
        durationSec = 42,
        simSlot = null,
        userNote = userNote,
        tags = null,
        isSynced = isSynced,
        updatedAtMs = updatedAtMs
    )

    private suspend fun PagingSource<Int, CallLogEntity>.loadAll(): List<CallLogEntity> {
        val result = load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 10, placeholdersEnabled = false)
        )
        return (result as PagingSource.LoadResult.Page).data
    }

    @Test
    fun duplicateHashIsIgnored() = runTest {
        val first = dao.insertAll(listOf(row()))
        assertTrue(first[0] > 0)

        val second = dao.insertAll(listOf(row()))
        assertEquals(-1L, second[0])
        assertEquals(1, dao.count().first())
    }

    @Test
    fun ftsFindsNoteText() = runTest {
        dao.insertAll(listOf(row(userNote = "urgent lunch meeting")))

        val results = dao.search("urgent*", CallFilter.ALL).loadAll()

        assertEquals(1, results.size)
        assertEquals("urgent lunch meeting", results[0].userNote)
    }

    @Test
    fun updateNoteTagsMarksDirtyAndBumpsUpdatedAt() = runTest {
        val insertedId = dao.insertAll(listOf(row(isSynced = true, updatedAtMs = 100L)))[0]

        dao.updateNoteTags(insertedId, "hello", "family", now = 999L)

        val after = dao.getById(insertedId)!!
        assertEquals("hello", after.userNote)
        assertEquals("family", after.tags)
        assertFalse(after.isSynced)
        assertEquals(999L, after.updatedAtMs)
    }

    @Test
    fun upsertNewerKeepsNewerRow() = runTest {
        dao.insertAll(listOf(row(userNote = "old", updatedAtMs = 100L)))

        dao.upsertNewer(listOf(row(userNote = "newer", updatedAtMs = 200L)))
        assertEquals("newer", dao.getById(1L)?.userNote)

        dao.upsertNewer(listOf(row(userNote = "older", updatedAtMs = 50L)))
        assertEquals("newer", dao.getById(1L)?.userNote)
        assertEquals(1, dao.count().first())
    }

    @Test
    fun possibleDuplicatesFlagged() = runTest {
        val first = row(dedupHash = "dup-a")
        val nearCopy = first.copy(
            dedupHash = "dup-b",
            timestampMs = first.timestampMs + 1_000L,
            durationSec = first.durationSec + 1L
        )
        val distinct = first.copy(dedupHash = "other", timestampMs = first.timestampMs + 10_000_000L)
        val ids = dao.insertAll(listOf(first, nearCopy, distinct))

        val flagged = dao.possibleDuplicateIds().first().toSet()

        assertTrue(ids[0] in flagged)
        assertTrue(ids[1] in flagged)
        assertFalse(ids[2] in flagged)
    }
}
