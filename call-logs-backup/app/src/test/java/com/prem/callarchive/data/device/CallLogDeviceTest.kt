package com.prem.callarchive.data.device

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CallLog
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.prem.callarchive.data.db.CallArchiveDatabase
import com.prem.callarchive.data.model.DateRange
import com.prem.callarchive.domain.PhoneNormalizer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CallLogDeviceTest {

    private lateinit var db: CallArchiveDatabase
    private lateinit var provider: FakeCallLogProvider
    private lateinit var reader: CallLogReader
    private lateinit var restorer: CallLogRestorer

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CallArchiveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        provider = Robolectric.setupContentProvider(FakeCallLogProvider::class.java, CallLog.AUTHORITY)
        val normalizer = PhoneNormalizer("US")
        reader = CallLogReader(context.contentResolver, db.callLogDao(), db.syncMetadataDao(), normalizer)
        restorer = CallLogRestorer(context.contentResolver, db.callLogDao(), normalizer)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun ingestTwiceInsertsZeroSecondTime() = runTest {
        provider.rows.add(
            FakeRow("(555) 010-1234", "Alice", CallLog.Calls.INCOMING_TYPE, 1_700_000_000_000L, 45L, "sim1")
        )
        provider.rows.add(
            FakeRow("", null, CallLog.Calls.MISSED_TYPE, 1_700_000_100_000L, 0L, null)
        )

        assertEquals(2, reader.ingest(nowMs = 1000L))
        assertEquals(0, reader.ingest(nowMs = 2000L))
        assertEquals(2, db.callLogDao().count().first())
    }

    @Test
    fun restoreTwiceInsertsZeroSecondTime() = runTest {
        provider.rows.add(
            FakeRow("+15550101234", "Bob", CallLog.Calls.OUTGOING_TYPE, 1_700_000_000_000L, 30L, "sim1")
        )
        assertEquals(1, reader.ingest(nowMs = 1000L))

        // Wipe device call log, then restore twice.
        provider.rows.clear()

        val first = restorer.restore(DateRange.ALL)
        assertEquals(1, first.inserted)
        assertEquals(0, first.skipped)
        assertEquals(1, provider.rows.size)

        val second = restorer.restore(DateRange.ALL)
        assertEquals(0, second.inserted)
        assertEquals(1, second.skipped)
        assertEquals(1, provider.rows.size)
    }

    data class FakeRow(
        val number: String?,
        val name: String?,
        val type: Int,
        val date: Long,
        val duration: Long,
        val sim: String?
    )

    class FakeCallLogProvider : ContentProvider() {
        val rows = mutableListOf<FakeRow>()
        private var nextId = 1L

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cols = arrayOf(
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION,
                CallLog.Calls.PHONE_ACCOUNT_ID
            )
            val cursor = MatrixCursor(cols)
            val filtered = rows.filter { row ->
                when {
                    selection?.contains("BETWEEN") == true && selectionArgs != null && selectionArgs.size == 2 ->
                        row.date in selectionArgs[0].toLong()..selectionArgs[1].toLong()
                    selection?.contains(">") == true && selectionArgs != null && selectionArgs.size == 1 ->
                        row.date > selectionArgs[0].toLong()
                    else -> true
                }
            }.sortedBy { it.date }

            for (r in filtered) {
                cursor.addRow(arrayOf(r.number, r.name, r.type, r.date, r.duration, r.sim))
            }
            return cursor
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? {
            if (values == null) return null
            rows.add(
                FakeRow(
                    number = values.getAsString(CallLog.Calls.NUMBER),
                    name = values.getAsString(CallLog.Calls.CACHED_NAME),
                    type = values.getAsInteger(CallLog.Calls.TYPE) ?: 1,
                    date = values.getAsLong(CallLog.Calls.DATE) ?: 0L,
                    duration = values.getAsLong(CallLog.Calls.DURATION) ?: 0L,
                    sim = values.getAsString(CallLog.Calls.PHONE_ACCOUNT_ID)
                )
            )
            return Uri.withAppendedPath(uri, (nextId++).toString())
        }

        override fun getType(uri: Uri): String? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }
}
