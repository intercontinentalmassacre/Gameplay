package app.gamenative.service

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** One instance per provider in the application process. Network requests run outside the lock. */
internal class AtomicSessionStore<T : Any>(
    private val encode: (T) -> ByteArray,
    private val decode: (ByteArray) -> T,
    private val publish: (File, File) -> Unit = { stage, target ->
        Files.move(stage.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    },
) {
    private var revision = 0L
    private var cached: T? = null

    @Synchronized fun version() = revision

    @Synchronized fun load(file: File): T? {
        cached?.let { return it }
        if (!file.isFile) return null
        return decode(file.readBytes()).also { cached = it }
    }

    /** Reject a late refresh, sign-in or rejection after another operation changed the session. */
    @Synchronized fun commit(file: File, expected: Long, value: T): Boolean {
        if (expected != revision) return false
        val bytes = encode(value)
        val stage = File.createTempFile(".session-", ".tmp", checkNotNull(file.parentFile))
        try {
            FileOutputStream(stage).use { it.write(bytes); it.fd.sync() }
            publish(stage, file)
            cached = value
            revision++
            return true
        } finally {
            stage.delete()
        }
    }

    @Synchronized fun clear(file: File, expected: Long? = null): Boolean {
        if (expected != null && expected != revision) return false
        Files.deleteIfExists(file.toPath())
        cached = null
        revision++
        return true
    }
}
