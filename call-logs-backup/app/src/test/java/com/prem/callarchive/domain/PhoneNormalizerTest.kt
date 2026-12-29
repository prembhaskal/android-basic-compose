package com.prem.callarchive.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneNormalizerTest {

    private val india = PhoneNormalizer("IN")
    private val us = PhoneNormalizer("US")

    @Test
    fun nullAndBlankBecomeEmpty() {
        assertEquals("", india.normalize(null))
        assertEquals("", india.normalize("   "))
    }

    @Test
    fun internationalNumberBecomesE164() {
        assertEquals("+919845012345", india.normalize("+91 98450 12345"))
    }

    @Test
    fun localNumberGetsRegionCountryCode() {
        assertEquals("+919845012345", india.normalize("09845012345"))
        assertEquals("+15550101234", us.normalize("(555) 010-1234"))
    }

    @Test
    fun unparseableKeepsTrimmedRaw() {
        assertEquals("12345", india.normalize(" 12345 "))
        assertEquals("-1", india.normalize("-1"))
    }
}
