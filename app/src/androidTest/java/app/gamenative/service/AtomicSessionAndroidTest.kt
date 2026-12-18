package app.gamenative.service

import androidx.test.platform.app.InstrumentationRegistry
import app.gamenative.Crypto
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AtomicSessionAndroidTest {
    private fun session() = AtomicSessionStore<String>(
        encode = { Crypto.encrypt(it.toByteArray()) },
        decode = { String(Crypto.decrypt(it)) },
    )

    @Test fun encryptedRecordSurvivesReopenAndRejectsLateRefresh() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("session-test-", ".data", context.cacheDir)
        try {
            val writer = session()
            assertTrue(writer.commit(file, writer.version(), "synthetic-session"))
            assertFalse(String(file.readBytes()).contains("synthetic-session"))
            assertEquals("synthetic-session", session().load(file))
            val old = writer.version()
            assertTrue(writer.commit(file, old, "second"))
            assertEquals("second", session().load(file))
            val refresh = writer.version()
            writer.clear(file)
            assertFalse(writer.commit(file, refresh, "late"))
            assertNull(session().load(file))
        } finally { file.delete() }
    }
}
