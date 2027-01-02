package dev.personal.excalidroid

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class RecentEntry(
    val uri: String,
    val name: String,
    val lastOpened: Long,
)

class RecentsStore(
    private val file: File,
    private val maxItems: Int = 20,
) {
    @Synchronized
    fun list(): List<RecentEntry> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val uri = obj.optString("uri", "")
                    val name = obj.optString("name", "")
                    val ts = obj.optLong("lastOpened", 0L)
                    if (uri.isNotEmpty()) add(RecentEntry(uri, name, ts))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun note(uri: String, name: String, nowMs: Long = System.currentTimeMillis()): List<RecentEntry> {
        val updated = listOf(RecentEntry(uri, name, nowMs)) +
            list().filter { it.uri != uri }
        val trimmed = updated.take(maxItems)
        persist(trimmed)
        return trimmed
    }

    @Synchronized
    fun remove(uri: String): List<RecentEntry> {
        val updated = list().filter { it.uri != uri }
        persist(updated)
        return updated
    }

    private fun persist(items: List<RecentEntry>) {
        file.parentFile?.mkdirs()
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject()
                    .put("uri", item.uri)
                    .put("name", item.name)
                    .put("lastOpened", item.lastOpened),
            )
        }
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(arr.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
