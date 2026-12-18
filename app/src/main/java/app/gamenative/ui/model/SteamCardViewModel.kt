package app.gamenative.ui.model

import android.content.Context
import androidx.lifecycle.ViewModel
import app.gamenative.data.LibraryItem
import app.gamenative.data.SteamApp
import app.gamenative.db.dao.AppInfoDao
import app.gamenative.db.dao.DownloadingAppInfoDao
import app.gamenative.db.dao.SteamAppDao
import app.gamenative.enums.Marker
import app.gamenative.service.SteamService
import app.gamenative.utils.AndroidGameLauncher
import app.gamenative.utils.GameImageUtils
import app.gamenative.utils.MarkerUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal data class SteamCard(
    val app: SteamApp,
    val location: String?,
    val modified: Long?,
    val hero: String?,
    val icon: String?,
    val logo: String?,
    val capsule: String?,
    val header: String?,
)

@HiltViewModel
class SteamCardViewModel @Inject constructor(
    private val dao: SteamAppDao,
    private val installs: AppInfoDao,
    private val downloads: DownloadingAppInfoDao,
) : ViewModel() {
    internal data class InstallFlags(val installed: Boolean, val downloadable: Boolean, val partial: Boolean, val leftover: Boolean)

    internal suspend fun flags(context: Context, id: Int): InstallFlags = withContext(Dispatchers.IO) {
        val app = dao.findApp(id)
        val record = installs.getInstalledApp(id)
        val path = SteamService.resolveAppDirPath(app, record)
        val complete = MarkerUtils.hasMarker(path, Marker.DOWNLOAD_COMPLETE_MARKER)
        val installed = complete && (!SteamService.isAndroidPlatform(id) || AndroidGameLauncher.isGameInstalled(context, id))
        val partial = SteamService.workshopPaused(id) || downloads.getDownloadingApp(id) != null || MarkerUtils.hasPartialInstall(path)
        InstallFlags(installed, !app?.depots.isNullOrEmpty(), partial, record != null && !complete)
    }

    fun downloading(id: Int) = dao.observeDownloadPresent(id).distinctUntilChanged().flowOn(Dispatchers.IO)

    fun observeApp(id: Int) = dao.observeApp(id).distinctUntilChanged().flowOn(Dispatchers.IO)

    internal fun card(item: LibraryItem): Flow<SteamCard?> = observeApp(item.gameId).map { app ->
        if (app == null) return@map null
        val path = SteamService.resolveAppDirPath(app, installs.getInstalledApp(item.gameId))
        val location = path.takeIf { MarkerUtils.hasMarker(it, Marker.DOWNLOAD_COMPLETE_MARKER) }
        fun image(type: String, url: String?) = GameImageUtils.getGameImage(item, type, url)
        SteamCard(
            app, location, location?.let { File(it).lastModified().takeIf { time -> time > 0 } },
            image("grid_hero", app.getHeroUrl()),
            image("icon", if (app.clientIconHash.isNotEmpty()) app.clientIconUrl else app.iconUrl),
            image("logo", app.getLogoUrl()),
            image("grid_capsule", app.getCapsuleUrl()),
            image("header", app.getHeaderImageUrl()),
        )
    }.flowOn(Dispatchers.IO)
}
