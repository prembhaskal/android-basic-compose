package dev.personal.excalidroid

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

interface BridgeHost {
    fun launchOpenPicker(onResult: (Uri?) -> Unit)
    fun launchCreatePicker(suggestedName: String, mimeType: String, onResult: (Uri?) -> Unit)
    fun shareBytes(fileName: String, mimeType: String, bytes: ByteArray)
    fun openExternalUrl(url: String)
    fun applyKeepScreenOn(enabled: Boolean)
    fun exitApp()
    fun hasPersistedPermission(uri: Uri): Boolean
    fun persistUriPermission(uri: Uri)
    fun consumePendingIncomingIntent(): Pair<Uri, String>?
}

/**
 * Single-entry-point JavascriptInterface (`window.AndroidBridge.call(id, method, argsJson)`).
 * File I/O runs on a serialized single-thread executor; UI/picker calls run on the main thread.
 */
class AndroidBridge(
    private val webView: WebView,
    private val host: BridgeHost,
    private val docIo: AndroidDocumentIO,
    private val fileStore: FileStore,
    private val recentsStore: RecentsStore,
    private val prefsStore: PrefsStore,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "excalidroid-io").apply { isDaemon = true }
    }

    // Security boundary: only URIs granted via SAF pickers, intents, or persisted permissions.
    private val allowedUris = ConcurrentHashMap.newKeySet<String>()

    // One-time in-memory blob store for large payloads (> INLINE_LIMIT_BYTES) served via WebViewAssetLoader.
    private val blobs = ConcurrentHashMap<String, ByteArray>()

    fun allowUri(uri: Uri) {
        allowedUris.add(uri.toString())
    }

    fun consumeBlob(token: String): ByteArray? = blobs.remove(token)

    fun emitEvent(name: String, payload: JSONObject = JSONObject()) {
        val nameJson = JSONObject.quote(name)
        val payloadJson = JSONObject.quote(payload.toString())
        mainHandler.post {
            webView.evaluateJavascript(
                "window.__bridgeEvent && window.__bridgeEvent($nameJson, $payloadJson);",
                null,
            )
        }
    }

    fun shutdown() {
        ioExecutor.shutdownNow()
        blobs.clear()
    }

    @JavascriptInterface
    fun call(id: String, method: String, argsJson: String) {
        val args = try {
            if (argsJson.isBlank()) JSONObject() else JSONObject(argsJson)
        } catch (e: Exception) {
            reject(id, "UNKNOWN", "Malformed arguments JSON")
            return
        }

        when (method) {
            "pickOpen" -> handlePickOpen(id)
            "pickCreate" -> handlePickCreate(id, args)
            "read" -> ioExecutor.execute { handleRead(id, args) }
            "fingerprint" -> ioExecutor.execute { handleFingerprint(id, args) }
            "write" -> ioExecutor.execute { handleWrite(id, args) }
            "listRecents" -> ioExecutor.execute { handleListRecents(id) }
            "removeRecent" -> ioExecutor.execute { handleRemoveRecent(id, args) }
            "exportFile" -> handleExportFile(id, args)
            "shareFile" -> handleShareFile(id, args)
            "loadLibrary" -> ioExecutor.execute { handleLoadLibrary(id) }
            "saveLibrary" -> ioExecutor.execute { handleSaveLibrary(id, args) }
            "pickLibrary" -> handlePickLibrary(id)
            "openExternal" -> handleOpenExternal(id, args)
            "getPrefs" -> ioExecutor.execute { handleGetPrefs(id) }
            "setPref" -> ioExecutor.execute { handleSetPref(id, args) }
            "getIncomingIntent" -> handleGetIncomingIntent(id)
            "confirmExit" -> {
                resolve(id, JSONObject())
                mainHandler.post { host.exitApp() }
            }
            else -> reject(id, "UNKNOWN", "Unknown bridge method: $method")
        }
    }

    private fun isUriAuthorized(uriString: String): Boolean {
        if (allowedUris.contains(uriString)) return true
        val uri = try {
            Uri.parse(uriString)
        } catch (_: Exception) {
            return false
        }
        if (host.hasPersistedPermission(uri)) {
            allowedUris.add(uriString)
            return true
        }
        return false
    }

    private fun handlePickOpen(id: String) {
        mainHandler.post {
            host.launchOpenPicker { uri ->
                if (uri == null) {
                    reject(id, "CANCELLED", "Open cancelled")
                    return@launchOpenPicker
                }
                allowUri(uri)
                ioExecutor.execute { readAndRespond(id, uri, checkExtension = true) }
            }
        }
    }

    private fun handlePickCreate(id: String, args: JSONObject) {
        val suggestedName = SceneValidator.stripDiagramExtension(
            args.optString("suggestedName", "Untitled"),
        )
        val data = args.optString("data", "")
        val bytes = data.toByteArray(Charsets.UTF_8)
        try {
            SceneValidator.validateScene(bytes)
        } catch (e: InvalidSceneException) {
            reject(id, "INVALID_SCENE", e.message ?: "Not an Excalidraw scene")
            return
        }

        mainHandler.post {
            host.launchCreatePicker(suggestedName, "application/octet-stream") { uri ->
                if (uri == null) {
                    reject(id, "CANCELLED", "Save cancelled")
                    return@launchCreatePicker
                }
                allowUri(uri)
                ioExecutor.execute {
                    try {
                        var targetUri = uri
                        var meta = docIo.queryMetadata(targetUri)
                        val desiredName = SceneValidator.ensureExcalidrawExtension(meta.name)
                        if (desiredName != meta.name) {
                            val renamed = docIo.renameDocument(targetUri, desiredName)
                            if (renamed != null) {
                                host.persistUriPermission(renamed)
                                allowUri(renamed)
                                targetUri = renamed
                                meta = docIo.queryMetadata(targetUri)
                            }
                        }

                        val outcome = fileStore.safeWrite(
                            targetUri.toString(),
                            bytes,
                            WriteOptions(expectedBaseHash = null, force = true, allowDataLoss = true),
                        )
                        val hash = (outcome as WriteOutcome.Saved).hash
                        recentsStore.note(targetUri.toString(), meta.name)
                        resolve(
                            id,
                            JSONObject()
                                .put("uri", targetUri.toString())
                                .put("name", meta.name)
                                .put("hash", hash),
                        )
                    } catch (e: VerifyFailedException) {
                        reject(id, "VERIFY_FAILED", e.message ?: "Read-back verification failed")
                    } catch (e: SecurityException) {
                        reject(id, "PERMISSION_LOST", e.message ?: "Permission denied")
                    } catch (e: Exception) {
                        reject(id, "IO_ERROR", e.message ?: "Failed to create file")
                    }
                }
            }
        }
    }

    private fun handleRead(id: String, args: JSONObject) {
        val uriString = args.optString("uri", "")
        if (uriString.isEmpty() || !isUriAuthorized(uriString)) {
            reject(id, "UNAUTHORIZED_URI", "URI is not authorized")
            return
        }
        readAndRespond(id, Uri.parse(uriString), checkExtension = false)
    }

    private fun readAndRespond(id: String, uri: Uri, checkExtension: Boolean) {
        try {
            val meta = docIo.queryMetadata(uri)
            if (checkExtension && !SceneValidator.isAcceptedDiagramName(meta.name)) {
                reject(
                    id,
                    "INVALID_FILE_TYPE",
                    "Selected file “${meta.name}” is not an .excalidraw or .json file",
                )
                return
            }
            val bytes = docIo.readBytes(uri.toString())
            SceneValidator.validateScene(bytes)
            val hash = FileStore.sha256Hex(bytes)
            recentsStore.note(uri.toString(), meta.name)

            val payload = JSONObject()
                .put("uri", uri.toString())
                .put("name", meta.name)
                .put("lastModified", meta.lastModified)
                .put("hash", hash)

            if (bytes.size > INLINE_LIMIT_BYTES) {
                val token = UUID.randomUUID().toString()
                blobs[token] = bytes
                payload.put("blobToken", token)
            } else {
                payload.put("data", bytes.toString(Charsets.UTF_8))
            }
            resolve(id, payload)
        } catch (e: InvalidSceneException) {
            reject(id, "INVALID_SCENE", e.message ?: "File is not an Excalidraw scene")
        } catch (e: SecurityException) {
            reject(id, "PERMISSION_LOST", e.message ?: "Read permission lost")
        } catch (e: FileNotFoundException) {
            reject(id, "NOT_FOUND", e.message ?: "File not found")
        } catch (e: Exception) {
            reject(id, "IO_ERROR", e.message ?: "Failed to read file")
        }
    }

    private fun handleFingerprint(id: String, args: JSONObject) {
        val uriString = args.optString("uri", "")
        if (uriString.isEmpty() || !isUriAuthorized(uriString)) {
            reject(id, "UNAUTHORIZED_URI", "URI is not authorized")
            return
        }
        try {
            val bytes = docIo.readBytes(uriString)
            resolve(id, JSONObject().put("hash", FileStore.sha256Hex(bytes)))
        } catch (_: Exception) {
            resolve(id, JSONObject().put("hash", JSONObject.NULL))
        }
    }

    private fun handleWrite(id: String, args: JSONObject) {
        val uriString = args.optString("uri", "")
        if (uriString.isEmpty() || !isUriAuthorized(uriString)) {
            reject(id, "UNAUTHORIZED_URI", "URI is not authorized")
            return
        }
        val data = args.optString("data", "")
        val expectedBaseHash = if (args.isNull("expectedBaseHash")) {
            null
        } else {
            args.optString("expectedBaseHash", "").takeIf { it.isNotEmpty() }
        }
        val force = args.optBoolean("force", false)
        val allowDataLoss = args.optBoolean("allowDataLoss", false)

        try {
            val outcome = fileStore.safeWrite(
                uriString,
                data.toByteArray(Charsets.UTF_8),
                WriteOptions(
                    expectedBaseHash = expectedBaseHash,
                    force = force,
                    allowDataLoss = allowDataLoss,
                ),
            )
            when (outcome) {
                is WriteOutcome.Saved -> {
                    val meta = docIo.queryMetadata(Uri.parse(uriString))
                    recentsStore.note(uriString, meta.name)
                    resolve(id, JSONObject().put("hash", outcome.hash))
                }
                is WriteOutcome.Conflict -> {
                    val details = JSONObject().put(
                        "currentHash",
                        outcome.currentHash ?: JSONObject.NULL,
                    )
                    reject(id, "CONFLICT", "File changed on disk", details)
                }
                is WriteOutcome.NeedsConfirmation -> {
                    val problemsArr = JSONArray(outcome.problems)
                    val details = JSONObject().put("problems", problemsArr)
                    reject(id, "DATA_LOSS", outcome.problems.joinToString("\n"), details)
                }
            }
        } catch (e: InvalidSceneException) {
            reject(id, "INVALID_SCENE", e.message ?: "Not an Excalidraw scene")
        } catch (e: VerifyFailedException) {
            reject(id, "VERIFY_FAILED", e.message ?: "Read-back verification failed")
        } catch (e: SecurityException) {
            reject(id, "PERMISSION_LOST", e.message ?: "Write permission lost")
        } catch (e: FileNotFoundException) {
            reject(id, "NOT_FOUND", e.message ?: "File not found")
        } catch (e: Exception) {
            reject(id, "IO_ERROR", e.message ?: "Write failed")
        }
    }

    private fun handleListRecents(id: String) {
        val entries = recentsStore.list()
        val arr = JSONArray()
        for (entry in entries) {
            val uri = try {
                Uri.parse(entry.uri)
            } catch (_: Exception) {
                null
            }
            val available = uri != null &&
                (host.hasPersistedPermission(uri) || allowedUris.contains(entry.uri)) &&
                docIo.exists(entry.uri)
            if (available) {
                allowedUris.add(entry.uri)
            }
            arr.put(
                JSONObject()
                    .put("uri", entry.uri)
                    .put("name", entry.name)
                    .put("lastOpened", entry.lastOpened)
                    .put("available", available),
            )
        }
        resolve(id, JSONObject().put("items", arr))
    }

    private fun handleRemoveRecent(id: String, args: JSONObject) {
        val uriString = args.optString("uri", "")
        if (uriString.isNotEmpty()) {
            recentsStore.remove(uriString)
        }
        resolve(id, JSONObject())
    }

    private fun handleExportFile(id: String, args: JSONObject) {
        val suggestedName = args.optString("suggestedName", "diagram.png")
        val mimeType = args.optString("mimeType", "application/octet-stream")
        val data = args.optString("data", "")
        val isBase64 = args.optBoolean("isBase64", false)
        val bytes = try {
            if (isBase64) Base64.decode(data, Base64.DEFAULT) else data.toByteArray(Charsets.UTF_8)
        } catch (e: Exception) {
            reject(id, "IO_ERROR", "Invalid export data")
            return
        }

        mainHandler.post {
            host.launchCreatePicker(suggestedName, mimeType) { uri ->
                if (uri == null) {
                    reject(id, "CANCELLED", "Export cancelled")
                    return@launchCreatePicker
                }
                ioExecutor.execute {
                    try {
                        docIo.writeBytesTruncate(uri.toString(), bytes)
                        resolve(id, JSONObject().put("uri", uri.toString()))
                    } catch (e: Exception) {
                        reject(id, "IO_ERROR", e.message ?: "Export write failed")
                    }
                }
            }
        }
    }

    private fun handleShareFile(id: String, args: JSONObject) {
        val fileName = args.optString("fileName", "diagram.png")
        val mimeType = args.optString("mimeType", "application/octet-stream")
        val data = args.optString("data", "")
        val isBase64 = args.optBoolean("isBase64", false)
        val bytes = try {
            if (isBase64) Base64.decode(data, Base64.DEFAULT) else data.toByteArray(Charsets.UTF_8)
        } catch (e: Exception) {
            reject(id, "IO_ERROR", "Invalid share data")
            return
        }
        mainHandler.post {
            try {
                host.shareBytes(fileName, mimeType, bytes)
                resolve(id, JSONObject())
            } catch (e: Exception) {
                reject(id, "IO_ERROR", e.message ?: "Share failed")
            }
        }
    }

    private fun handleLoadLibrary(id: String) {
        val content = prefsStore.loadLibrary()
        resolve(id, JSONObject().put("content", content ?: JSONObject.NULL))
    }

    private fun handleSaveLibrary(id: String, args: JSONObject) {
        try {
            prefsStore.saveLibrary(args.optString("content", ""))
            resolve(id, JSONObject())
        } catch (e: Exception) {
            reject(id, "IO_ERROR", e.message ?: "Failed to save library")
        }
    }

    private fun handlePickLibrary(id: String) {
        mainHandler.post {
            host.launchOpenPicker { uri ->
                if (uri == null) {
                    reject(id, "CANCELLED", "Library import cancelled")
                    return@launchOpenPicker
                }
                ioExecutor.execute {
                    try {
                        val meta = docIo.queryMetadata(uri)
                        val bytes = docIo.readBytes(uri.toString())
                        val payload = JSONObject().put("name", meta.name)
                        if (bytes.size > INLINE_LIMIT_BYTES) {
                            val token = UUID.randomUUID().toString()
                            blobs[token] = bytes
                            payload.put("blobToken", token)
                        } else {
                            payload.put("data", bytes.toString(Charsets.UTF_8))
                        }
                        resolve(id, payload)
                    } catch (e: SecurityException) {
                        reject(id, "PERMISSION_LOST", e.message ?: "Permission denied")
                    } catch (e: Exception) {
                        reject(id, "IO_ERROR", e.message ?: "Failed to read library file")
                    }
                }
            }
        }
    }

    private fun handleOpenExternal(id: String, args: JSONObject) {
        val url = args.optString("url", "")
        if (!url.startsWith("https://")) {
            reject(id, "UNKNOWN", "Only https:// URLs can be opened externally")
            return
        }
        mainHandler.post {
            try {
                host.openExternalUrl(url)
                resolve(id, JSONObject())
            } catch (e: Exception) {
                reject(id, "IO_ERROR", e.message ?: "No browser available")
            }
        }
    }

    private fun handleGetPrefs(id: String) {
        val prefs = prefsStore.loadPrefs()
        resolve(
            id,
            JSONObject()
                .put("theme", prefs.theme)
                .put("autosave", prefs.autosave)
                .put("keepScreenOn", prefs.keepScreenOn),
        )
    }

    private fun handleSetPref(id: String, args: JSONObject) {
        val key = args.optString("key", "")
        val value = args.opt("value")
        val updated = prefsStore.updatePref(key, value)
        if (key == "keepScreenOn") {
            mainHandler.post { host.applyKeepScreenOn(updated.keepScreenOn) }
        }
        resolve(id, JSONObject())
    }

    private fun handleGetIncomingIntent(id: String) {
        mainHandler.post {
            val pending = host.consumePendingIncomingIntent()
            if (pending == null) {
                resolve(id, JSONObject())
            } else {
                allowUri(pending.first)
                resolve(
                    id,
                    JSONObject()
                        .put("uri", pending.first.toString())
                        .put("name", pending.second),
                )
            }
        }
    }

    private fun resolve(id: String, result: JSONObject) {
        val idJson = JSONObject.quote(id)
        val resultJson = JSONObject.quote(result.toString())
        mainHandler.post {
            webView.evaluateJavascript(
                "window.__bridgeResolve && window.__bridgeResolve($idJson, $resultJson);",
                null,
            )
        }
    }

    private fun reject(id: String, code: String, message: String, details: JSONObject? = null) {
        val err = JSONObject()
            .put("code", code)
            .put("message", message)
        if (details != null) err.put("details", details)
        val idJson = JSONObject.quote(id)
        val errJson = JSONObject.quote(err.toString())
        mainHandler.post {
            webView.evaluateJavascript(
                "window.__bridgeReject && window.__bridgeReject($idJson, $errJson);",
                null,
            )
        }
    }

    companion object {
        private const val INLINE_LIMIT_BYTES = 512 * 1024
    }
}
