package com.prem.callarchive.data.drive

import com.prem.callarchive.data.db.CallLogEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkCodecTest {

    @Test
    fun encodeAndDecodeRoundTrips() {
        val rows = listOf(
            CallLogEntity(
                id = 1L,
                dedupHash = "h1",
                phoneNumber = "5550100",
                normalizedNumber = "+15550100",
                contactName = "Alice",
                callType = 1,
                timestampMs = 1_700_000_000_000L,
                durationSec = 42L,
                simSlot = "sim1",
                userNote = "follow up",
                tags = "work,urgent",
                isSynced = false,
                updatedAtMs = 1_700_000_001_000L
            ),
            CallLogEntity(
                id = 2L,
                dedupHash = "h2",
                phoneNumber = "",
                normalizedNumber = "",
                contactName = null,
                callType = 3,
                timestampMs = 1_700_000_050_000L,
                durationSec = 0L,
                simSlot = null,
                userNote = null,
                tags = null,
                isSynced = true,
                updatedAtMs = 1_700_000_050_000L
            )
        )

        val bytes = ChunkCodec.encode(rows)
        assertTrue(bytes.isNotEmpty())

        val decoded = ChunkCodec.decode(bytes)
        assertEquals(2, decoded.size)
        assertEquals(rows[0].toDto(), decoded[0])
        assertEquals(rows[1].toDto(), decoded[1])
    }
}
