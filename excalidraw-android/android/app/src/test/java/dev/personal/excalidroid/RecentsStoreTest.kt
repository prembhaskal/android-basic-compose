package dev.personal.excalidroid

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecentsStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun upsertsAndEvictsPastMaxItems() {
        val store = RecentsStore(File(tempFolder.root, "recents.json"), maxItems = 20)
        for (i in 1..25) {
            store.note("content://doc/$i", "doc-$i.excalidraw", nowMs = i * 1000L)
        }
        val items = store.list()
        assertEquals(20, items.size)
        assertEquals("content://doc/25", items.first().uri)
        assertEquals("content://doc/6", items.last().uri)

        store.note("content://doc/10", "doc-10.excalidraw", nowMs = 99999L)
        val afterReopen = store.list()
        assertEquals(20, afterReopen.size)
        assertEquals("content://doc/10", afterReopen.first().uri)

        store.remove("content://doc/10")
        assertEquals(19, store.list().size)
    }
}
