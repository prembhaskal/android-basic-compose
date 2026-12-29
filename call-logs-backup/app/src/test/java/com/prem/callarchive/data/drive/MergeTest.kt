package com.prem.callarchive.data.drive

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.prem.callarchive.data.db.CallArchiveDatabase
import com.prem.callarchive.data.db.CallLogEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MergeTest {

    private lateinit var db: CallArchiveDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CallArchiveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun mergeKeepsNewerNoteAcrossLocalAndRemote() = runTest {
        val dao = db.callLogDao()
        val local = CallLogEntity(
            dedupHash = "h1",
            phoneNumber = "5550100",
            normalizedNumber = "+15550100",
            contactName = "Alice",
            callType = 1,
            timestampMs = 1_700_000_000_000L,
            durationSec = 42L,
            simSlot = null,
            userNote = "local note",
            tags = "v1",
            isSynced = true,
            updatedAtMs = 100L
        )
        dao.insertAll(listOf(local))

        val remoteNewer = CallLogDto(
            dedupHash = "h1",
            phoneNumber = "5550100",
            normalizedNumber = "+15550100",
            contactName = "Alice",
            callType = 1,
            timestampMs = 1_700_000_000_000L,
            durationSec = 42L,
            userNote = "remote newer note",
            tags = "v2",
            updatedAtMs = 200L
        ).toEntity(isSynced = true)

        dao.upsertNewer(listOf(remoteNewer))
        assertEquals("remote newer note", dao.byHash(listOf("h1")).single().userNote)

        val remoteStale = remoteNewer.copy(userNote = "stale note", updatedAtMs = 150L)
        dao.upsertNewer(listOf(remoteStale))
        assertEquals("remote newer note", dao.byHash(listOf("h1")).single().userNote)
    }
}
