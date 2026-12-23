package dev.clearbrowser.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QuickDialStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `bare host normalizes to https and derives label`() {
        val file = tempFolder.newFile("quick_dial.json")
        val store = QuickDialStore(file)

        val item = store.add("github.com", "")
        assertEquals("https://github.com", item?.url)
        assertEquals("github.com", item?.title)
        assertEquals(1, store.items.value.size)

        store.flush()
        val reloaded = QuickDialStore(file)
        assertEquals("https://github.com", reloaded.items.value.first().url)
    }

    @Test
    fun `invalid inputs are rejected`() {
        val file = tempFolder.newFile("quick_dial_invalid.json")
        val store = QuickDialStore(file)

        assertNull(store.add("", "Blank"))
        assertNull(store.add("https://", "Empty host"))
        assertNull(store.add("not a url", "Spaces"))
        assertNull(store.add("singleword", "No dot"))
        assertEquals(0, store.items.value.size)
    }

    @Test
    fun `update and remove persist cleanly`() {
        val file = tempFolder.newFile("quick_dial_edit.json")
        val store = QuickDialStore(file)

        store.add("example.com", "Example")
        store.update("https://example.com", "https://example.org", "Org")
        assertEquals("https://example.org", store.items.value.single().url)
        assertEquals("Org", store.items.value.single().title)

        store.remove("https://example.org")
        assertEquals(0, store.items.value.size)
    }
}
