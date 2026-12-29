package com.prem.callarchive.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DedupHasherTest {

    @Test
    fun hashMatchesKnownVector() {
        assertEquals(
            "ce941ddc08aa67bcf15d40a9889e2ed529036c159068077013c28409bcec6139",
            DedupHasher.hash("+15550100", 1_700_000_000_000L, 42L, 1)
        )
    }

    @Test
    fun emptyNumberVector() {
        assertEquals(
            "dc54a310efa7b0d66ca79946425838ea4f925ca3a436c42b4a162080fc565f69",
            DedupHasher.hash("", 1_700_000_000_000L, 0L, 3)
        )
    }

    @Test
    fun anyFieldChangeChangesHash() {
        val base = DedupHasher.hash("+15550100", 1_700_000_000_000L, 42L, 1)
        assertNotEquals(base, DedupHasher.hash("+15550101", 1_700_000_000_000L, 42L, 1))
        assertNotEquals(base, DedupHasher.hash("+15550100", 1_700_000_000_001L, 42L, 1))
        assertNotEquals(base, DedupHasher.hash("+15550100", 1_700_000_000_000L, 43L, 1))
        assertNotEquals(base, DedupHasher.hash("+15550100", 1_700_000_000_000L, 42L, 2))
    }
}
