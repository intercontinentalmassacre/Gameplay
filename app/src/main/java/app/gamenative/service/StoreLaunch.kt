package app.gamenative.service

import android.content.Context
import app.gamenative.data.GameSource
import app.gamenative.service.rockstar.RockstarHelperArchive
import app.gamenative.service.rockstar.RockstarHelperDeployment
import app.gamenative.service.rockstar.RockstarLaunchSupport
import app.gamenative.service.ubisoft.UbisoftHelperArchive
import app.gamenative.service.ubisoft.UbisoftHelperDeployment
import app.gamenative.service.ubisoft.UbisoftLaunchSupport
import app.gamenative.service.ubisoft.UbisoftLoginGate
import com.winlator.container.Container
import java.io.File

internal object StoreLaunch {
    suspend fun prepare(context: Context, container: Container, source: GameSource, id: Int,
                        message: (String) -> Unit, progress: (Float) -> Unit): String? {
        if (source == GameSource.EPIC && RockstarLaunchSupport.epicCopyNeedsHelper(id)) {
            RockstarHelperArchive.downloadAndExtract(context, progress)
        }
        RockstarLaunchSupport.servedLaunch(context.filesDir, container, source, id)?.let { (dir, store) ->
            val failure = RockstarLaunchSupport.prepareLaunch(context, dir, File(container.rootDir, ".wine/drive_c"),
                store, message, progress)
            if (failure != null) error(failure)
            return RockstarHelperDeployment.executable(dir)
        }
        if (source != GameSource.STEAM) return null
        val dir = File(SteamService.getAppDirPath(id))
        if (!UbisoftLaunchSupport.servesLaunch(container, dir)) return null
        message("Ubisoft Connect")
        UbisoftHelperArchive.downloadAndExtract(context, progress)
        UbisoftLoginGate.ensureSignedIn(context).getOrThrow()
        UbisoftLaunchSupport.prepare(context, container, id, dir, progress)
        return UbisoftHelperDeployment.EXECUTABLE.takeIf { container.isLaunchBionicSteam }
    }
}
