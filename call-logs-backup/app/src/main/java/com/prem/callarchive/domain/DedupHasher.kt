package com.prem.callarchive.domain

import java.security.MessageDigest

object DedupHasher {

    /** SHA-256 hex of "normalizedNumber|timestampMs|durationSec|callType". */
    fun hash(normalizedNumber: String, timestampMs: Long, durationSec: Long, callType: Int): String {
        val payload = "$normalizedNumber|$timestampMs|$durationSec|$callType"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
    }
}
