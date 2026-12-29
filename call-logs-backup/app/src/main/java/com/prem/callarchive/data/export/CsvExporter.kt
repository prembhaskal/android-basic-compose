package com.prem.callarchive.data.export

import android.content.ContentResolver
import android.net.Uri
import com.prem.callarchive.data.db.CallLogDao
import com.prem.callarchive.data.model.DateRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

class CsvExporter @Inject constructor(
    private val resolver: ContentResolver,
    private val dao: CallLogDao
) {
    private val formatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.systemDefault())

    suspend fun export(uri: Uri, range: DateRange): Int = withContext(Dispatchers.IO) {
        val rows = dao.inRange(range.fromMs, range.toMs)
        resolver.openOutputStream(uri)?.use { stream ->
            BufferedWriter(OutputStreamWriter(stream, Charsets.UTF_8)).use { writer ->
                writer.appendLine("timestamp_iso,phone_number,normalized_number,contact_name,call_type,duration_sec,sim_slot,user_note,tags")
                for (row in rows) {
                    val iso = formatter.format(Instant.ofEpochMilli(row.timestampMs))
                    writer.appendLine(
                        listOf(
                            iso,
                            row.phoneNumber,
                            row.normalizedNumber,
                            row.contactName.orEmpty(),
                            row.callType.toString(),
                            row.durationSec.toString(),
                            row.simSlot.orEmpty(),
                            row.userNote.orEmpty(),
                            row.tags.orEmpty()
                        ).joinToString(",") { escapeCsv(it) }
                    )
                }
            }
        } ?: return@withContext 0
        rows.size
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
    }
}
