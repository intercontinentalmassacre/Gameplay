package app.gamenative.service.epic

import app.gamenative.utils.FileUtils
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

data class EpicInstallState(
    val buildVersion: String,
    val language: String,
    val prereqIds: List<String> = emptyList(),
    val prereqName: String = "",
    val prereqPath: String = "",
    val launchExe: String? = null,
    val launchCommand: String = "",
    val dlcVersions: Map<String, String> = emptyMap(),
) {
    /**
     * The program the manifest says to start, relative to [installDir], when it is installed.
     * The Epic launcher starts this one; it can be a script that prepares the game first.
     * A null [launchExe] means the record was written before the manifest's launch fields were kept.
     */
    fun launchExecutable(installDir: File): String? =
        launchExe?.replace('\\', '/')?.takeIf { path ->
            path.isNotBlank() && ':' !in path && !path.startsWith('/') && ".." !in path.split('/')
        }?.let { path ->
            runCatching {
                val root = installDir.canonicalFile
                FileUtils.resolveCaseInsensitive(root, path).canonicalFile
                    .takeIf { it.isFile && it.toPath().startsWith(root.toPath()) }?.relativeTo(root)?.path
            }.getOrNull()
        }

    companion object {
        private const val STATE_FILE_NAME = ".gamenative_epic_install.json"

        private fun stateFile(installPath: String): File = File(installPath, STATE_FILE_NAME)

        fun read(installPath: String): EpicInstallState? {
            if (installPath.isEmpty()) return null
            val file = stateFile(installPath)
            if (!file.isFile) return null
            return try {
                val json = JSONObject(file.readText())
                EpicInstallState(
                    buildVersion = json.optString("buildVersion", ""),
                    language = json.optString("language", ""),
                    prereqIds = json.optJSONArray("prereqIds")
                        ?.let { ids -> List(ids.length()) { ids.optString(it) } }
                        .orEmpty(),
                    prereqName = json.optString("prereqName", ""),
                    prereqPath = json.optString("prereqPath", ""),
                    launchExe = if (json.has("launchExe")) json.optString("launchExe") else null,
                    launchCommand = json.optString("launchCommand", ""),
                    dlcVersions = json.optJSONObject("dlcVersions")
                        ?.let { obj -> obj.keys().asSequence().associateWith { obj.optString(it) } }
                        .orEmpty(),
                )
            } catch (e: Exception) {
                Timber.tag("Epic").w(e, "Could not read install state at $installPath")
                null
            }
        }

        fun write(installPath: String, state: EpicInstallState) {
            if (installPath.isEmpty()) return
            try {
                val json = JSONObject()
                    .put("buildVersion", state.buildVersion)
                    .put("language", state.language)
                    .put("prereqIds", JSONArray(state.prereqIds))
                    .put("prereqName", state.prereqName)
                    .put("prereqPath", state.prereqPath)
                    .put("launchExe", state.launchExe)
                    .put("launchCommand", state.launchCommand)
                    .put("dlcVersions", JSONObject(state.dlcVersions))
                val dir = File(installPath)
                val temp = File.createTempFile(".epic-", ".tmp", dir)
                try {
                    temp.writeText(json.toString())
                    java.nio.file.Files.move(temp.toPath(), stateFile(installPath).toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    temp.delete()
                }
            } catch (e: Exception) {
                Timber.tag("Epic").w(e, "Could not write install state at $installPath")
            }
        }
    }
}
