package org.buran.runtime

import java.io.File
import java.io.RandomAccessFile

/** Keep the on-screen error bounded even when a game leaves a very large Wine log. */
internal fun wineFailure(program: String, exitCode: Int, log: File): String {
    val summary = "$program завершился с кодом $exitCode."
    val lines = runCatching {
        RandomAccessFile(log, "r").use { file ->
            val count = file.length().coerceAtMost(16_384).toInt()
            val start = file.length() - count
            file.seek(start)
            val buffer = ByteArray(count).also(file::readFully)
            val text = buffer.toString(Charsets.UTF_8)
            (if (start == 0L) text else text.substringAfter('\n', ""))
                .lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        }
    }.getOrDefault(emptyList())
    val kernelError = lines.lastOrNull { it.contains("could not load kernel32.dll", ignoreCase = true) }
    if (kernelError != null) {
        return "Wine не смог загрузить системную библиотеку kernel32.dll.\n$summary\n${kernelError.take(300)}"
    }
    // Wine uses error-level logging for recoverable diagnostics. Show only explicit failure messages.
    val diagnostic = lines.lastOrNull {
        it.startsWith("wine: Unhandled exception", ignoreCase = true) ||
            it.startsWith("Unhandled exception:", ignoreCase = true) ||
            it.startsWith("Trace/breakpoint trap", ignoreCase = true) ||
            it.startsWith("Fatal signal ", ignoreCase = true) ||
            (it.contains(":err:module:LdrInitializeThunk ", ignoreCase = true) &&
                it.contains("failed, status c0000135", ignoreCase = true))
    }
    return if (diagnostic == null) summary else "$summary\n${diagnostic.take(360)}"
}
