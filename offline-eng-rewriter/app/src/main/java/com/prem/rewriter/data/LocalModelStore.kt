package com.prem.rewriter.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

interface LocalModelStore {
    fun findModelFile(): File?
    fun externalModelsDirHint(): String
    suspend fun importModel(
        uri: Uri,
        onProgress: (bytesCopied: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): File
}

class AndroidLocalModelStore(
    context: Context,
) : LocalModelStore {

    private val appContext = context.applicationContext

    private val internalModelsDir: File
        get() = File(appContext.filesDir, MODELS_DIR).apply { mkdirs() }

    private val externalModelsDir: File?
        get() = appContext.getExternalFilesDir(MODELS_DIR)?.apply { mkdirs() }

    override fun findModelFile(): File? {
        val candidates = buildList {
            internalModelsDir.listFiles()?.let(::addAll)
            externalModelsDir?.listFiles()?.let(::addAll)
        }.filter { file ->
            file.isFile &&
                file.length() > 0L &&
                SUPPORTED_EXTENSIONS.any { ext -> file.name.endsWith(ext, ignoreCase = true) } &&
                hasValidModelHeader(file)
        }
        return candidates.maxByOrNull { it.lastModified() }
    }

    private fun hasValidModelHeader(file: File): Boolean {
        return try {
            val header = ByteArray(8)
            val read = file.inputStream().use { it.read(header) }
            if (read < 4) return false
            if (file.name.endsWith(".litertlm", ignoreCase = true)) {
                read == 8 && header.decodeToString() == LITERTLM_MAGIC
            } else {
                // .task bundles are ZIP archives starting with PK\x03\x04
                header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    override fun externalModelsDirHint(): String {
        return externalModelsDir?.absolutePath
            ?: "/sdcard/Android/data/${appContext.packageName}/files/$MODELS_DIR"
    }

    override suspend fun importModel(
        uri: Uri,
        onProgress: (bytesCopied: Long, totalBytes: Long?) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        var displayName: String? = null
        var totalBytes: Long? = null

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        totalBytes = cursor.getLong(sizeIdx).takeIf { it > 0L }
                    }
                }
            }

        val safeName = (displayName ?: "model.litertlm")
            .substringAfterLast('/')
            .ifBlank { "model.litertlm" }
            .let { name ->
                if (SUPPORTED_EXTENSIONS.any { name.endsWith(it, ignoreCase = true) }) {
                    name
                } else {
                    "$name.litertlm"
                }
            }

        val targetDir = internalModelsDir
        val tempFile = File(targetDir, "$safeName.part")
        val finalFile = File(targetDir, safeName)

        try {
            val input = resolver.openInputStream(uri)
                ?: throw RewriteEngineException("Unable to open selected model file.")
            input.use { inStream ->
                tempFile.outputStream().use { outStream ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    var copied = 0L
                    var lastReported = 0L
                    while (true) {
                        val read = inStream.read(buffer)
                        if (read < 0) break
                        outStream.write(buffer, 0, read)
                        copied += read
                        if (copied - lastReported >= PROGRESS_STEP_BYTES) {
                            lastReported = copied
                            onProgress(copied, totalBytes)
                        }
                    }
                    outStream.flush()
                    onProgress(copied, totalBytes ?: copied)
                }
            }

            if (!hasValidModelHeader(tempFile)) {
                throw RewriteEngineException(
                    "Selected file is not a valid .litertlm or .task model."
                )
            }

            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!tempFile.renameTo(finalFile)) {
                throw RewriteEngineException("Failed to save imported model into app storage.")
            }
            finalFile
        } catch (e: Exception) {
            tempFile.delete()
            if (e is RewriteEngineException) throw e
            throw RewriteEngineException(
                "Model import failed: ${e.localizedMessage ?: "unexpected error"}.",
                e,
            )
        }
    }

    companion object {
        private const val MODELS_DIR = "models"
        private const val LITERTLM_MAGIC = "LITERTLM"
        private const val COPY_BUFFER_BYTES = 256 * 1024
        private const val PROGRESS_STEP_BYTES = 2L * 1024 * 1024
        private val SUPPORTED_EXTENSIONS = listOf(".litertlm", ".task")
    }
}
