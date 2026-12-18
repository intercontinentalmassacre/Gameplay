package app.gamenative.service

import android.content.Context
import app.gamenative.PrefManager
import app.gamenative.utils.SteamHostAuth
import app.gamenative.utils.UpdateInstaller
import com.winlator.container.Container
import com.winlator.core.envvars.EnvVars
import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object HeadlessSteam {
    const val ARCHIVE = "steamhost-20261214.tzst"
    private const val SHA = "6fb192bdbd8bf07ada25c8a5c92a8378ac5c579306cfc69380e759652313a321"
    private val lock = Mutex()

    fun enabled(container: Container) = container.isLaunchRealSteam && container.getExtra("headlessSteam").toBoolean()

    suspend fun ensure(context: Context, progress: (Float) -> Unit) = lock.withLock {
        val archive = File(context.filesDir, ARCHIVE)
        if (!archive.isFile || UpdateInstaller.sha256(archive) != SHA) {
            archive.delete()
            SteamService.fetchFileWithFallback(ARCHIVE, archive, context, progress)
            check(UpdateInstaller.sha256(archive) == SHA) { "Invalid Steam host archive" }
        }
    }

    fun configure(env: EnvVars, context: Context, id: Int, folder: String, exe: String,
                  args: String, workingDir: String, offline: Boolean) {
        val launch = app.gamenative.launch.SteamLaunchCommand(folder, exe, workingDir)
        env.put("PROTON_DISABLE_LSTEAMCLIENT", "1")
        env.put("PROTON_LIMIT_ADDRESS_SPACE", "1")
        if (offline) env.put("STEAMHOST_OFFLINE", "1")
        env.put("STEAMHOST_ACCOUNT", PrefManager.username)
        env.put("STEAMHOST_TOKEN", SteamHostAuth.seal(context.packageName, PrefManager.refreshToken))
        env.put("STEAMHOST_STEAMID64", PrefManager.steamUserSteamId64.toString())
        env.put("STEAMHOST_APPID", id.toString())
        env.put("STEAMHOST_GAME_CMD", launch.command(args))
        env.put("STEAMHOST_INSTALL_DIR", launch.root)
        env.put("STEAMHOST_GAME_DIR", launch.directory)
        env.put("STEAMHOST_GAMEPAD_KEYBOARD", "1")
    }
}
