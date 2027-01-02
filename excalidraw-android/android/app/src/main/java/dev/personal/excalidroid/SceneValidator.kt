package dev.personal.excalidroid

import org.json.JSONArray
import org.json.JSONObject

class InvalidSceneException(message: String) : Exception(message)

object SceneValidator {

    /** Parse and minimally validate an Excalidraw scene. Throws [InvalidSceneException] otherwise. */
    fun validateScene(bytes: ByteArray): JSONObject {
        val text = try {
            bytes.toString(Charsets.UTF_8)
        } catch (e: Exception) {
            throw InvalidSceneException("Refusing to write: content is not valid UTF-8")
        }
        val obj = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw InvalidSceneException("Refusing to write: content is not valid JSON")
        }
        if (obj.optString("type", "") != "excalidraw") {
            throw InvalidSceneException("Refusing to write: content is not an Excalidraw scene")
        }
        if (obj.optJSONArray("elements") == null) {
            throw InvalidSceneException("Refusing to write: content is not an Excalidraw scene")
        }
        return obj
    }

    /**
     * Detect destructive saves:
     * - Emptying a diagram that currently has live elements on disk
     * - Dropping image data (`files[fileId].dataURL`) for image elements still present
     */
    fun findLossProblems(oldScene: JSONObject, newScene: JSONObject): List<String> {
        val problems = mutableListOf<String>()

        val oldLive = liveElements(oldScene)
        val newLive = liveElements(newScene)

        if (newLive.isEmpty() && oldLive.isNotEmpty()) {
            problems.add(
                "The diagram would be emptied (the file on disk has ${oldLive.size} elements).",
            )
        }

        val oldFiles = oldScene.optJSONObject("files")
        val newFiles = newScene.optJSONObject("files")
        var lostImages = 0
        for (el in newLive) {
            if (el.optString("type") != "image") continue
            val fileId = el.optString("fileId", "")
            if (fileId.isEmpty()) continue
            if (!hasFileData(newFiles?.optJSONObject(fileId)) &&
                hasFileData(oldFiles?.optJSONObject(fileId))
            ) {
                lostImages++
            }
        }
        if (lostImages > 0) {
            problems.add("$lostImages embedded image(s) would lose their image data.")
        }

        return problems
    }

    fun isAcceptedDiagramName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val lower = name.trim().lowercase()
        return lower.endsWith(".excalidraw") || lower.endsWith(".json")
    }

    fun stripDiagramExtension(name: String?): String {
        if (name.isNullOrBlank()) return "Untitled"
        val stripped = name.trim().replace(Regex("\\.(excalidraw|json)$", RegexOption.IGNORE_CASE), "")
        return stripped.ifBlank { "Untitled" }
    }

    fun ensureExcalidrawExtension(name: String): String {
        val trimmed = name.trim()
        return if (trimmed.lowercase().endsWith(".excalidraw")) {
            trimmed
        } else {
            "$trimmed.excalidraw"
        }
    }

    private fun liveElements(scene: JSONObject): List<JSONObject> {
        val arr: JSONArray = scene.optJSONArray("elements") ?: return emptyList()
        val result = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) {
            val el = arr.optJSONObject(i) ?: continue
            if (el.optBoolean("isDeleted", false)) continue
            result.add(el)
        }
        return result
    }

    private fun hasFileData(fileObj: JSONObject?): Boolean {
        if (fileObj == null) return false
        val dataUrl = fileObj.optString("dataURL", "")
        return dataUrl.isNotEmpty()
    }
}
