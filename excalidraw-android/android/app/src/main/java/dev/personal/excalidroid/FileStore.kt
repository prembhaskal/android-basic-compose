package dev.personal.excalidroid

import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

interface DocumentIO {
    fun exists(uriKey: String): Boolean
    fun readBytes(uriKey: String): ByteArray
    fun writeBytesTruncate(uriKey: String, data: ByteArray)
}

class VerifyFailedException(
    message: String,
    val restoredFromBackup: Boolean,
    val backupPath: String?,
) : Exception(message)

data class WriteOptions(
    val expectedBaseHash: String? = null,
    val force: Boolean = false,
    val allowDataLoss: Boolean = false,
)

sealed class WriteOutcome {
    data class Saved(val hash: String, val backupFile: File?) : WriteOutcome()
    data class Conflict(val currentHash: String?) : WriteOutcome()
    data class NeedsConfirmation(val problems: List<String>) : WriteOutcome()
}

/**
 * Safe-save engine ported from excaliweb/internal/store/store.go for Android SAF:
 * 1. Refuse non-scenes.
 * 2. Conflict check against expectedBaseHash (SHA-256).
 * 3. Data-loss guard (emptying diagram or dropping embedded image data).
 * 4. Backup previous bytes to app-private storage (keep last 20 per URI).
 * 5. Truncate-write ("wt") + read-back verify; restore from backup on mismatch.
 */
class FileStore(
    private val io: DocumentIO,
    private val backupRoot: File,
    private val maxBackupsPerFile: Int = 20,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    fun safeWrite(uriKey: String, data: ByteArray, options: WriteOptions = WriteOptions()): WriteOutcome {
        val newScene = SceneValidator.validateScene(data)

        var existing: ByteArray? = null
        var backupFile: File? = null

        val targetExists = io.exists(uriKey)
        if (targetExists) {
            existing = try {
                io.readBytes(uriKey)
            } catch (_: FileNotFoundException) {
                null
            }
        }

        if (existing != null) {
            val currentHash = sha256Hex(existing)
            if (options.expectedBaseHash != null && currentHash != options.expectedBaseHash && !options.force) {
                return WriteOutcome.Conflict(currentHash)
            }
            if (!options.allowDataLoss) {
                val oldScene = try {
                    SceneValidator.validateScene(existing)
                } catch (_: InvalidSceneException) {
                    null
                }
                if (oldScene != null) {
                    val problems = SceneValidator.findLossProblems(oldScene, newScene)
                    if (problems.isNotEmpty()) {
                        return WriteOutcome.NeedsConfirmation(problems)
                    }
                }
            }
            if (existing.contentEquals(data)) {
                return WriteOutcome.Saved(hash = currentHash, backupFile = null)
            }
            backupFile = createBackup(uriKey, existing)
        } else if (options.expectedBaseHash != null && !options.force) {
            return WriteOutcome.Conflict(currentHash = null)
        }

        io.writeBytesTruncate(uriKey, data)

        val expectedHash = sha256Hex(data)
        val readBack = try {
            io.readBytes(uriKey)
        } catch (e: Exception) {
            val restored = restoreBackupBestEffort(uriKey, backupFile)
            throw VerifyFailedException(
                "Wrote file but failed to read back for verification (${e.message})." +
                    if (restored) " Previous version was restored from backup." else " Backup kept in app storage.",
                restoredFromBackup = restored,
                backupPath = backupFile?.absolutePath,
            )
        }

        if (!readBack.contentEquals(data) || sha256Hex(readBack) != expectedHash) {
            val restored = restoreBackupBestEffort(uriKey, backupFile)
            throw VerifyFailedException(
                "Wrote file but read-back bytes did not match." +
                    if (restored) " Previous version was restored from backup." else " Backup kept in app storage.",
                restoredFromBackup = restored,
                backupPath = backupFile?.absolutePath,
            )
        }

        return WriteOutcome.Saved(hash = expectedHash, backupFile = backupFile)
    }

    fun backupDirFor(uriKey: String): File {
        val uriHash = sha256Hex(uriKey.toByteArray(Charsets.UTF_8))
        return File(backupRoot, uriHash)
    }

    private fun createBackup(uriKey: String, previousBytes: ByteArray): File {
        val dir = backupDirFor(uriKey)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("Could not create backup directory: ${dir.absolutePath}")
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date(clock()))
        var target = File(dir, "$stamp.excalidraw")
        var suffix = 2
        while (target.exists()) {
            target = File(dir, "$stamp-$suffix.excalidraw")
            suffix++
        }
        val tmp = File(dir, ".${target.name}.tmp")
        tmp.writeBytes(previousBytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(previousBytes)
            tmp.delete()
        }
        pruneBackups(dir)
        return target
    }

    private fun pruneBackups(dir: File) {
        val backups = dir.listFiles { f -> f.isFile && f.name.endsWith(".excalidraw") }
            ?.sortedByDescending { it.name }
            ?: return
        if (backups.size > maxBackupsPerFile) {
            for (stale in backups.drop(maxBackupsPerFile)) {
                stale.delete()
            }
        }
    }

    private fun restoreBackupBestEffort(uriKey: String, backupFile: File?): Boolean {
        if (backupFile == null || !backupFile.exists()) return false
        return try {
            io.writeBytesTruncate(uriKey, backupFile.readBytes())
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = StringBuilder(digest.size * 2)
            for (b in digest) {
                hex.append(String.format(Locale.US, "%02x", b))
            }
            return hex.toString()
        }
    }
}
