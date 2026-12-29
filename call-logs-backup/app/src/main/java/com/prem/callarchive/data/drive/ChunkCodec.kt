package com.prem.callarchive.data.drive

import com.prem.callarchive.data.db.CallLogEntity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

object ChunkCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun encode(rows: List<CallLogEntity>): ByteArray {
        val payload = json.encodeToString(rows.map { it.toDto() })
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gzip ->
            gzip.write(payload.toByteArray(Charsets.UTF_8))
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): List<CallLogDto> {
        val text = GZIPInputStream(ByteArrayInputStream(bytes)).use { gzip ->
            gzip.readBytes().toString(Charsets.UTF_8)
        }
        return json.decodeFromString(text)
    }
}
