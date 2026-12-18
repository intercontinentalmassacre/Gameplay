package app.gamenative.launch

internal object WindowsCommandLine {
    /**
     * Formats launch arguments for a Windows command line. Arguments containing
     * whitespace or quotes are quoted, and embedded quotes are escaped, so an
     * `.itch.toml` action such as `args = ["--save-dir", "My Saves"]` survives.
     */
    fun format(args: List<String>): String =
        args.joinToString(" ") { argument ->
            val needsQuotes = argument.isEmpty() || argument.startsWith('\'') || argument.endsWith('\\') ||
                argument.any { it.isWhitespace() || it == '"' }
            if (!needsQuotes) return@joinToString argument
            buildString {
                append('"')
                var backslashes = 0
                for (ch in argument) {
                    if (ch == '\\') {
                        backslashes++
                        continue
                    }
                    // Before a literal quote, double the backslashes and escape the quote itself.
                    repeat(if (ch == '"') 2 * backslashes + 1 else backslashes) { append('\\') }
                    backslashes = 0
                    append(ch)
                }
                repeat(2 * backslashes) { append('\\') }
                append('"')
            }
        }
}
