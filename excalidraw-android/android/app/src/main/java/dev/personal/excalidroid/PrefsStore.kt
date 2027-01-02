package dev.personal.excalidroid

import org.json.JSONObject
import java.io.File

data class AppPreferences(
    val theme: String = "system",
    val autosave: Boolean = false,
    val keepScreenOn: Boolean = false,
)

class PrefsStore(
    private val prefsFile: File,
    private val libraryFile: File,
) {
    @Synchronized
    fun loadPrefs(): AppPreferences {
        if (!prefsFile.exists()) return AppPreferences()
        return try {
            val obj = JSONObject(prefsFile.readText(Charsets.UTF_8))
            val theme = obj.optString("theme", "system").let {
                if (it in setOf("system", "light", "dark")) it else "system"
            }
            AppPreferences(
                theme = theme,
                autosave = obj.optBoolean("autosave", false),
                keepScreenOn = obj.optBoolean("keepScreenOn", false),
            )
        } catch (_: Exception) {
            AppPreferences()
        }
    }

    @Synchronized
    fun updatePref(key: String, value: Any?): AppPreferences {
        val cur = loadPrefs()
        val next = when (key) {
            "theme" -> {
                val t = value?.toString() ?: "system"
                if (t in setOf("system", "light", "dark")) cur.copy(theme = t) else cur
            }
            "autosave" -> cur.copy(autosave = value as? Boolean ?: cur.autosave)
            "keepScreenOn" -> cur.copy(keepScreenOn = value as? Boolean ?: cur.keepScreenOn)
            else -> cur
        }
        prefsFile.parentFile?.mkdirs()
        val json = JSONObject()
            .put("theme", next.theme)
            .put("autosave", next.autosave)
            .put("keepScreenOn", next.keepScreenOn)
            .toString()
        val tmp = File(prefsFile.parentFile, ".${prefsFile.name}.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(prefsFile)) {
            prefsFile.writeText(json, Charsets.UTF_8)
            tmp.delete()
        }
        return next
    }

    @Synchronized
    fun loadLibrary(): String? {
        if (!libraryFile.exists()) return null
        return try {
            libraryFile.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun saveLibrary(content: String) {
        libraryFile.parentFile?.mkdirs()
        val tmp = File(libraryFile.parentFile, ".${libraryFile.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(libraryFile)) {
            libraryFile.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }
}
