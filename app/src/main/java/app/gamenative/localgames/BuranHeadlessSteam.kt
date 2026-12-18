package app.gamenative.localgames

import org.buran.runtime.files.deleteTreeNoFollow
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import app.gamenative.PrefManager
import app.gamenative.data.GameSource
import app.gamenative.service.HeadlessSteam
import app.gamenative.service.StoreLaunch
import app.gamenative.utils.SteamUtils
import app.gamenative.utils.launchdependencies.LaunchDependencyCallbacks
import com.winlator.container.Container
import com.winlator.core.TarCompressorUtils
import com.winlator.core.envvars.EnvVars
import java.io.File
import java.nio.file.Files

internal object BuranHeadlessSteam {
    suspend fun prepare(context: Context, intent: Intent, callbacks: LaunchDependencyCallbacks) {
        val runtime = checkNotNull(intent.getBundleExtra("steamBionicRuntime"))
        val prefix = File(checkNotNull(runtime.getString("prefix")))
        val id = intent.getIntExtra("steamAppId", 0)
        val account = PrefManager.steamUserSteamId64
        check(id > 0 && account != 0L)
        HeadlessSteam.ensure(context, callbacks.setLoadingProgress)
        val steam = prefix.resolve("drive_c/Program Files (x86)/Steam")
        val marker = steam.resolve(".gameplay-headless")
        if (!marker.isFile || marker.readText() != HeadlessSteam.ARCHIVE || !steam.resolve("steam.exe").isFile) {
            val temp = Files.createTempDirectory(context.cacheDir.toPath(), "headless-").toFile()
            try {
                check(TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context.filesDir.resolve(HeadlessSteam.ARCHIVE), temp))
                val source = temp.resolve("home/xuser/.wine/drive_c/Program Files (x86)/Steam")
                check(source.resolve("steam.exe").isFile)
                for (file in source.walkTopDown().filter { it.isFile }) {
                    val relative = file.relativeTo(source)
                    if (relative.path.substringBefore('/') in setOf("userdata", "steamapps")) continue
                    val dest = steam.resolve(relative)
                    require(dest.canonicalFile.toPath().startsWith(prefix.canonicalFile.toPath()))
                    file.copyTo(dest, overwrite = true)
                }
                marker.writeText(HeadlessSteam.ARCHIVE)
            } finally { temp.deleteTreeNoFollow() }
        }
        val dir = File(checkNotNull(intent.getStringExtra("gameDirectory")))
        val common = steam.resolve("steamapps/common").apply { mkdirs() }
        BuranPrivatePrefixFiles.replaceManagedLink(common.resolve(dir.name), dir)
        SteamUtils.linkBaseGame(id, common)
        val target = Container("STEAM_$id").apply {
            rootDir = checkNotNull(prefix.parentFile)
            isLaunchRealSteam = true
            putExtra("headlessSteam", "true")
        }
        val launcher = StoreLaunch.prepare(context, target, GameSource.STEAM, id,
            callbacks.setLoadingMessage, callbacks.setLoadingProgress)
        val exe = launcher ?: checkNotNull(intent.getStringExtra("executable"))
        val args = app.gamenative.launch.WindowsCommandLine.format(intent.getStringArrayListExtra("gameArguments").orEmpty())
        // Keep account material out of Intent extras and persisted activity state.
        val channel = object : Binder() {
            private val used = java.util.concurrent.atomic.AtomicBoolean()
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code != FIRST_CALL_TRANSACTION || reply == null || getCallingUid() != android.os.Process.myUid() ||
                    account != PrefManager.steamUserSteamId64 || !used.compareAndSet(false, true)) return false
                val env = EnvVars()
                HeadlessSteam.configure(env, context, id, dir.name, exe, args,
                    if (launcher == null) intent.getStringExtra("workingDirectory").orEmpty() else "", false)
                reply.writeBundle(Bundle().apply { env.forEach { key -> putString(key, env.get(key)) } })
                return true
            }
        }
        val graphics = runtime.getBundle("buranGraphics") ?: Bundle()
        graphics.putBinder("headlessSteam", channel)
        runtime.putBundle("buranGraphics", graphics)
    }
}
