package dev.personal.excalidroid

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileNotFoundException

class FileStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeDocumentIO : DocumentIO {
        val files = LinkedHashMap<String, ByteArray>()
        var corruptNextWrite = false
        var failNextReadBack = false
        private var writeCount = 0

        override fun exists(uriKey: String): Boolean = files.containsKey(uriKey)

        override fun readBytes(uriKey: String): ByteArray {
            if (failNextReadBack && writeCount > 0) {
                failNextReadBack = false
                throw java.io.IOException("Simulated read-back failure")
            }
            return files[uriKey]?.copyOf() ?: throw FileNotFoundException(uriKey)
        }

        override fun writeBytesTruncate(uriKey: String, data: ByteArray) {
            writeCount++
            if (corruptNextWrite) {
                corruptNextWrite = false
                files[uriKey] = data.copyOf(maxOf(0, data.size - 5))
            } else {
                files[uriKey] = data.copyOf()
            }
        }
    }

    private fun sceneBytes(
        elements: List<JSONObject> = emptyList(),
        files: JSONObject = JSONObject(),
    ): ByteArray {
        val arr = JSONArray()
        elements.forEach { arr.put(it) }
        return JSONObject()
            .put("type", "excalidraw")
            .put("version", 2)
            .put("elements", arr)
            .put("appState", JSONObject())
            .put("files", files)
            .toString()
            .toByteArray(Charsets.UTF_8)
    }

    private fun rect(id: String, deleted: Boolean = false) = JSONObject()
        .put("id", id)
        .put("type", "rectangle")
        .put("isDeleted", deleted)

    private fun image(id: String, fileId: String) = JSONObject()
        .put("id", id)
        .put("type", "image")
        .put("fileId", fileId)
        .put("isDeleted", false)

    @Test
    fun rejectsNonScenesWithoutTouchingTarget() {
        val io = FakeDocumentIO()
        val uri = "content://doc/1"
        val good = sceneBytes(listOf(rect("r1")))
        io.files[uri] = good
        val store = FileStore(io, tempFolder.newFolder("backups"))

        for (bad in listOf("", "{", "[]", """{"type":"excalidrawlib","elements":[]}""", """{"type":"excalidraw"}""")) {
            try {
                store.safeWrite(uri, bad.toByteArray(), WriteOptions(force = true))
                fail("Expected InvalidSceneException for $bad")
            } catch (_: InvalidSceneException) {
                // expected
            }
        }
        assertArrayEquals(good, io.files[uri])
    }

    @Test
    fun savesOverExpectedVersionAndCreatesBackup() {
        val io = FakeDocumentIO()
        val uri = "content://doc/2"
        val v1 = sceneBytes(listOf(rect("r1")))
        val v2 = sceneBytes(listOf(rect("r1"), rect("r2")))
        io.files[uri] = v1
        val fp1 = FileStore.sha256Hex(v1)
        val store = FileStore(io, tempFolder.newFolder("backups"))

        val outcome = store.safeWrite(uri, v2, WriteOptions(expectedBaseHash = fp1))
        assertTrue(outcome is WriteOutcome.Saved)
        val saved = outcome as WriteOutcome.Saved
        assertEquals(FileStore.sha256Hex(v2), saved.hash)
        assertNotNull(saved.backupFile)
        assertArrayEquals(v1, saved.backupFile!!.readBytes())
        assertArrayEquals(v2, io.files[uri])
    }

    @Test
    fun detectsConflictWhenFileChangedExternallyAndAllowsForceOverwrite() {
        val io = FakeDocumentIO()
        val uri = "content://doc/3"
        val v1 = sceneBytes(listOf(rect("a")))
        val remote = sceneBytes(listOf(rect("remote")))
        val mine = sceneBytes(listOf(rect("mine")))
        val fp1 = FileStore.sha256Hex(v1)
        io.files[uri] = remote
        val store = FileStore(io, tempFolder.newFolder("backups"))

        val conflict = store.safeWrite(uri, mine, WriteOptions(expectedBaseHash = fp1))
        assertTrue(conflict is WriteOutcome.Conflict)
        assertEquals(FileStore.sha256Hex(remote), (conflict as WriteOutcome.Conflict).currentHash)
        assertArrayEquals(remote, io.files[uri])

        val forced = store.safeWrite(uri, mine, WriteOptions(expectedBaseHash = fp1, force = true))
        assertTrue(forced is WriteOutcome.Saved)
        assertArrayEquals(mine, io.files[uri])
    }

    @Test
    fun deletedFileIsConflictWithNullCurrentHash() {
        val io = FakeDocumentIO()
        val uri = "content://doc/deleted"
        val v1 = sceneBytes(listOf(rect("r1")))
        val store = FileStore(io, tempFolder.newFolder("backups"))

        val res = store.safeWrite(uri, v1, WriteOptions(expectedBaseHash = FileStore.sha256Hex(v1)))
        assertTrue(res is WriteOutcome.Conflict)
        assertNull((res as WriteOutcome.Conflict).currentHash)
    }

    @Test
    fun emptyingDiagramNeedsConfirmation() {
        val io = FakeDocumentIO()
        val uri = "content://doc/4"
        val v1 = sceneBytes(listOf(rect("a"), rect("b")))
        val empty = sceneBytes(listOf(rect("a", deleted = true)))
        io.files[uri] = v1
        val fp1 = FileStore.sha256Hex(v1)
        val store = FileStore(io, tempFolder.newFolder("backups"))

        val res = store.safeWrite(uri, empty, WriteOptions(expectedBaseHash = fp1))
        assertTrue(res is WriteOutcome.NeedsConfirmation)
        val problems = (res as WriteOutcome.NeedsConfirmation).problems
        assertEquals(1, problems.size)
        assertTrue(problems[0].contains("emptied"))

        val allowed = store.safeWrite(
            uri,
            empty,
            WriteOptions(expectedBaseHash = fp1, allowDataLoss = true),
        )
        assertTrue(allowed is WriteOutcome.Saved)
    }

    @Test
    fun droppingImageDataNeedsConfirmation() {
        val io = FakeDocumentIO()
        val uri = "content://doc/5"
        val fileEntry = JSONObject()
            .put("id", "f1")
            .put("mimeType", "image/png")
            .put("dataURL", "data:image/png;base64,AAAA")
        val v1 = sceneBytes(listOf(image("i1", "f1")), JSONObject().put("f1", fileEntry))
        val lostData = sceneBytes(listOf(image("i1", "f1")), JSONObject())
        val removedImage = sceneBytes(listOf(rect("r1")), JSONObject())
        io.files[uri] = v1
        val fp1 = FileStore.sha256Hex(v1)
        val store = FileStore(io, tempFolder.newFolder("backups"))

        val res = store.safeWrite(uri, lostData, WriteOptions(expectedBaseHash = fp1))
        assertTrue(res is WriteOutcome.NeedsConfirmation)
        assertTrue((res as WriteOutcome.NeedsConfirmation).problems[0].contains("image"))

        // Removing the image element intentionally is allowed.
        val ok = store.safeWrite(uri, removedImage, WriteOptions(expectedBaseHash = fp1))
        assertTrue(ok is WriteOutcome.Saved)
    }

    @Test
    fun identicalSaveIsNoOpWithoutBackup() {
        val io = FakeDocumentIO()
        val uri = "content://doc/6"
        val v1 = sceneBytes(listOf(rect("r1")))
        io.files[uri] = v1
        val fp1 = FileStore.sha256Hex(v1)
        val store = FileStore(io, tempFolder.newFolder("backups"))

        val res = store.safeWrite(uri, v1, WriteOptions(expectedBaseHash = fp1))
        assertTrue(res is WriteOutcome.Saved)
        assertNull((res as WriteOutcome.Saved).backupFile)
    }

    @Test
    fun prunesBackupsKeepingLastMaxPerFile() {
        val io = FakeDocumentIO()
        val uri = "content://doc/7"
        var cur = sceneBytes(listOf(rect("r0")))
        io.files[uri] = cur
        var tick = 1_700_000_000_000L
        val store = FileStore(
            io = io,
            backupRoot = tempFolder.newFolder("backups"),
            maxBackupsPerFile = 3,
            clock = { tick += 1000L; tick },
        )

        for (i in 1..6) {
            val next = sceneBytes(listOf(rect("r$i")))
            val r = store.safeWrite(uri, next, WriteOptions(expectedBaseHash = FileStore.sha256Hex(cur)))
            assertTrue(r is WriteOutcome.Saved)
            cur = next
        }

        val backups = store.backupDirFor(uri).listFiles()?.filter { it.name.endsWith(".excalidraw") }
        assertEquals(3, backups?.size)
    }

    @Test
    fun restoresFromBackupWhenReadBackMismatches() {
        val io = FakeDocumentIO()
        val uri = "content://doc/8"
        val v1 = sceneBytes(listOf(rect("original")))
        val v2 = sceneBytes(listOf(rect("updated"), rect("second")))
        io.files[uri] = v1
        io.corruptNextWrite = true
        val store = FileStore(io, tempFolder.newFolder("backups"))

        try {
            store.safeWrite(uri, v2, WriteOptions(expectedBaseHash = FileStore.sha256Hex(v1)))
            fail("Expected VerifyFailedException")
        } catch (e: VerifyFailedException) {
            assertTrue(e.restoredFromBackup)
            assertNotNull(e.backupPath)
        }

        // Target file should have been restored to v1.
        assertArrayEquals(v1, io.files[uri])
    }

    @Test
    fun stripsAndRestoresExcalidrawExtension() {
        assertEquals("Untitled", SceneValidator.stripDiagramExtension("Untitled.excalidraw"))
        assertEquals("arch", SceneValidator.stripDiagramExtension("arch.EXCALIDRAW"))
        assertEquals("arch", SceneValidator.stripDiagramExtension("arch.json"))
        assertEquals("Untitled", SceneValidator.stripDiagramExtension(""))

        assertEquals("arch.excalidraw", SceneValidator.ensureExcalidrawExtension("arch"))
        assertEquals("arch.excalidraw", SceneValidator.ensureExcalidrawExtension("arch.excalidraw"))
        assertEquals("arch.EXCALIDRAW", SceneValidator.ensureExcalidrawExtension("arch.EXCALIDRAW"))
    }
}
