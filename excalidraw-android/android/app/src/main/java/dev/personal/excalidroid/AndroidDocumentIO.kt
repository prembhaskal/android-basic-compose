package dev.personal.excalidroid

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.io.IOException

data class DocumentMetadata(
    val name: String,
    val lastModified: Long,
)

class AndroidDocumentIO(private val contentResolver: ContentResolver) : DocumentIO {

    override fun exists(uriKey: String): Boolean {
        val uri = Uri.parse(uriKey)
        return try {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    override fun readBytes(uriKey: String): ByteArray {
        val uri = Uri.parse(uriKey)
        val stream = contentResolver.openInputStream(uri)
            ?: throw FileNotFoundException("Unable to open input stream for $uriKey")
        return stream.use { it.readBytes() }
    }

    override fun writeBytesTruncate(uriKey: String, data: ByteArray) {
        val uri = Uri.parse(uriKey)
        // SAF has no atomic rename; use "wt" (write + truncate) when supported, falling back to "w".
        val stream = try {
            contentResolver.openOutputStream(uri, "wt")
        } catch (_: Exception) {
            contentResolver.openOutputStream(uri, "w")
        } ?: throw IOException("Unable to open output stream for $uriKey")

        stream.use { out ->
            out.write(data)
            out.flush()
        }
    }

    fun queryMetadata(uri: Uri): DocumentMetadata {
        var displayName: String? = null
        var lastModified = 0L
        val projection = arrayOf(
            OpenableColumns.DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        try {
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                        lastModified = cursor.getLong(modIdx)
                    }
                }
            }
        } catch (_: Exception) {
            // Some providers only support OpenableColumns; retry name-only query.
            try {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst() && !cursor.isNull(0)) {
                            displayName = cursor.getString(0)
                        }
                    }
            } catch (_: Exception) {
                // Fall back to URI lastPathSegment below.
            }
        }
        val fallback = uri.lastPathSegment?.substringAfterLast('/') ?: "Untitled.excalidraw"
        return DocumentMetadata(
            name = displayName?.takeIf { it.isNotBlank() } ?: fallback,
            lastModified = lastModified,
        )
    }

    /**
     * Best-effort SAF rename (used after ACTION_CREATE_DOCUMENT to append `.excalidraw`
     * without showing the extension in the system save prompt). Returns the new URI if
     * renamed, or null if the provider does not support renaming.
     */
    fun renameDocument(uri: Uri, newDisplayName: String): Uri? {
        return try {
            DocumentsContract.renameDocument(contentResolver, uri, newDisplayName)
        } catch (_: Exception) {
            null
        }
    }
}
