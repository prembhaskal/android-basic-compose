package com.prem.callarchive.domain

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil

class PhoneNormalizer(private val defaultRegion: String) {

    private val util: PhoneNumberUtil = PhoneNumberUtil.getInstance()

    /**
     * E.164 when the number parses for [defaultRegion]; trimmed raw otherwise.
     * Null/blank (private/unknown callers) maps to "".
     */
    fun normalize(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return try {
            val parsed = util.parse(trimmed, defaultRegion.uppercase())
            if (util.isPossibleNumber(parsed)) {
                util.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
            } else {
                trimmed
            }
        } catch (e: NumberParseException) {
            trimmed
        }
    }
}
