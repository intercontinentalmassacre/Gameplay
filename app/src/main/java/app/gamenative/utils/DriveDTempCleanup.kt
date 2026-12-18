package app.gamenative.utils

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import android.os.Environment
import timber.log.Timber
import java.io.File

/**
 * Sweeps vcredist/DirectX self-extractor leftovers from the public Downloads
 * directory. Windows redistributable installers unpack into random hex-named
 * folders at the drive root; with drive D: mapped to Downloads those pile up
 * as empty (or installer-payload-only) directories after a game session.
 */
object DriveDTempCleanup {

    private val HEX_DIR_NAME = Regex("^[0-9a-fA-F]{16,32}$")
    private val INSTALLER_PAYLOAD = Regex(
        """(?:vc_?redist[._-](?:x86|x64|arm64)\.exe|vcredist(?:_x86|_x64)?\.(?:msi|cab)|dxsetup\.exe|dsetup(?:32)?\.dll|dxupdate\.cab)""",
        RegexOption.IGNORE_CASE,
    )

    /** Public Downloads is shared. Only unlink files individually identified as installer payloads. */
    fun sweep(downloadsDir: File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)): Int {
        var deleted = 0
        for (dir in downloadsDir.listFiles() ?: return 0) {
            if (!HEX_DIR_NAME.matches(dir.name) || !Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS)) continue
            val files = dir.listFiles() ?: continue
            if (files.any { !INSTALLER_PAYLOAD.matches(it.name) || !Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }) continue
            // A new file appearing after the check must prevent directory removal.
            if (files.all { it.delete() } && dir.delete()) {
                deleted++
                Timber.d("Removed redist temp dir %s", dir.absolutePath)
            }
        }
        return deleted
    }
}
