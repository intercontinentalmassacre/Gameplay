package app.gamenative.service

import java.io.IOException
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtomicSessionStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun store() = AtomicSessionStore<String>({ it.toByteArray() }, { String(it) })

    @Test fun failedRenamePreservesFileAndCache() {
        val file = tmp.newFile().apply { writeText("old") }
        val subject = AtomicSessionStore<String>({ it.toByteArray() }, { String(it) }) { staged, target ->
            assertEquals("new", staged.readText())
            assertEquals("old", target.readText())
            throw IOException("simulated failure")
        }
        assertEquals("old", subject.load(file))
        assertThrows(IOException::class.java) { subject.commit(file, 0, "new") }
        assertEquals("old", subject.load(file))
        assertEquals("old", store().load(file))
        assertEquals(1, tmp.root.listFiles()!!.size)
    }

    @Test fun logoutInvalidatesLateNetworkResponse() {
        val subject = store()
        val file = tmp.root.resolve("account")
        assertTrue(subject.commit(file, 0, "one"))
        val version = subject.version()
        val reply = CountDownLatch(1)
        var accepted = true
        val refresh = thread { reply.await(); accepted = subject.commit(file, version, "late") }
        subject.clear(file)
        reply.countDown()
        refresh.join()
        assertFalse(accepted)
        assertFalse(file.exists())
        assertNull(subject.load(file))
        assertTrue(subject.commit(file, subject.version(), "two"))
        assertFalse(subject.clear(file, version))
        assertEquals("two", store().load(file))
    }
}
