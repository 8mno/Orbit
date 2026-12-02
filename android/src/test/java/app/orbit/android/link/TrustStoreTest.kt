package app.orbit.android.link

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrustStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun desktop(id: String, fingerprint: String) = PairedDesktop(id, "desktop $id", fingerprint)

    @Test
    fun roundtrip() {
        val file = File(folder.root, "trusted.json")
        val store = TrustStore(file)
        assertTrue(store.all().isEmpty())
        assertFalse(store.isTrusted("aa"))

        store.add(desktop("one", "aa"))
        store.add(desktop("two", "bb"))

        val reloaded = TrustStore(file)
        assertTrue(reloaded.isTrusted("aa"))
        assertTrue(reloaded.isTrusted("bb"))
        assertFalse(reloaded.isTrusted("cc"))
        assertEquals(2, reloaded.all().size)
    }

    @Test
    fun addReplacesSameDeviceId() {
        val store = TrustStore(File(folder.root, "trusted.json"))
        store.add(desktop("one", "aa"))
        store.add(desktop("one", "aa2"))
        assertFalse(store.isTrusted("aa"))
        assertTrue(store.isTrusted("aa2"))
        assertEquals(1, store.all().size)
    }

    @Test
    fun removeReportsWhetherAnythingWasRemoved() {
        val file = File(folder.root, "trusted.json")
        val store = TrustStore(file)
        store.add(desktop("one", "aa"))
        assertTrue(store.remove("one"))
        assertFalse(store.remove("one"))
        assertTrue(TrustStore(file).all().isEmpty())
    }

    @Test
    fun corruptFileIsTreatedAsEmpty() {
        val file = File(folder.root, "trusted.json")
        file.writeText("not json")
        assertTrue(TrustStore(file).all().isEmpty())
    }
}
