package io.github.mangi.eta.agent.spaces

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceStoreTest {

    private fun newStore(): SpaceStore =
        SpaceStore(Files.createTempDirectory("spaces-test").toFile())

    @Test
    fun createUpdateRollbackAndDelete() {
        val store = newStore()
        val meta = store.create("计数器", "<html>v1</html>")
        assertEquals(1, meta.currentVersion)
        assertEquals("<html>v1</html>", store.currentHtml(meta.id))

        val updated = store.update(meta.id, "<html>v2</html>")!!
        assertEquals(2, updated.currentVersion)
        assertEquals(listOf(1, 2), store.versions(meta.id))
        assertEquals("<html>v2</html>", store.currentHtml(meta.id))

        val rolled = store.rollback(meta.id, 1)!!
        assertEquals(1, rolled.currentVersion)
        assertEquals("<html>v1</html>", store.currentHtml(meta.id))
        // 回滚后更新仍生成新版本，不覆盖历史
        val updatedAgain = store.update(meta.id, "<html>v3</html>")!!
        assertEquals(3, updatedAgain.currentVersion)

        assertTrue(store.delete(meta.id))
        assertNull(store.get(meta.id))
        assertFalse(store.delete(meta.id))
    }

    @Test
    fun renameAndList() {
        val store = newStore()
        val a = store.create("甲", "<html>a</html>")
        store.create("乙", "<html>b</html>")
        store.rename(a.id, "甲改名")
        val titles = store.list().map { it.title }.toSet()
        assertEquals(setOf("甲改名", "乙"), titles)
    }

    @Test
    fun stateIsIsolatedPerSpace() {
        val store = newStore()
        val a = store.create("甲", "<html>a</html>")
        val b = store.create("乙", "<html>b</html>")
        assertTrue(store.writeState(a.id, """{"count":3}"""))
        assertEquals("""{"count":3}""", store.readState(a.id))
        assertEquals("{}", store.readState(b.id))
        assertFalse(store.writeState("space_notexist123", "{}"))
    }

    @Test
    fun invalidIdIsRejected() {
        val store = newStore()
        assertNull(store.get("../etc"))
        assertNull(store.currentHtml("space_../../x"))
    }
}
