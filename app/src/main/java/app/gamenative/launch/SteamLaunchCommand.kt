package app.gamenative.launch

import com.winlator.core.ProcessHelper

/** Windows paths shared by Steam Host, Bionic Steam and Buran. */
internal class SteamLaunchCommand(folder: String, executable: String, workingDir: String = "") {
    val root = "C:\\Program Files (x86)\\Steam\\steamapps\\common\\$folder"
    val relativeExe = relative(executable)
    val exe = "$root\\$relativeExe"
    val relativeDir = if (workingDir.isBlank()) relativeExe.substringBeforeLast('\\', "") else relative(workingDir)
    val directory = if (relativeDir.isEmpty()) root else "$root\\$relativeDir"

    fun command(args: String): String = "\"$exe\"" + if (args.isBlank()) "" else " $args"

    fun ubisoftArguments(args: List<String>): List<String> = listOf("--workdir=$directory", exe) + args

    companion object {
        private fun relative(value: String): String {
            val parts = value.trim().removeSurrounding("\"").replace('/', '\\').split('\\')
                .filterNot { it.isEmpty() || it == "." }
            require(parts.none { it == ".." || ':' in it || '"' in it || '\u0000' in it }) { "Invalid Steam path" }
            return parts.joinToString("\\")
        }

        fun arguments(steam: String, extra: String = ""): List<String> =
            ProcessHelper.splitCommand(steam).toList() + ProcessHelper.splitCommand(extra)
    }
}
