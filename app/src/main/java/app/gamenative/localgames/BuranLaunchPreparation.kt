package app.gamenative.localgames

import android.content.Context
import android.content.Intent
import app.gamenative.PluviaApp
import app.gamenative.R
import app.gamenative.data.GameSource
import app.gamenative.utils.ContainerComponentPreparation
import app.gamenative.utils.LaunchDependencies
import app.gamenative.utils.launchdependencies.LaunchDependencyCallbacks
import com.winlator.container.Container
import com.winlator.core.DefaultVersion
import com.winlator.inputcontrols.InputControlsManager
import com.winlator.xenvironment.ImageFSLegacyMigrator
import com.winlator.xenvironment.ImageFs
import java.io.Closeable
import org.json.JSONObject

/** Resolve packages before Cloud. Open the prefix and session resources only after sync succeeds. */
internal class BuranLaunchPreparation(
    private val context: Context,
    private val appId: String,
    private val container: Container?,
    private val intent: Intent,
    private val requiresSteamClient: Boolean,
    private val callbacks: LaunchDependencyCallbacks,
) {
    private val headless = requiresSteamClient && container?.let(app.gamenative.service.HeadlessSteam::enabled) == true

    suspend fun prepare(gameSource: GameSource, gameId: Int): BuranInstalledProton.Selection? {
        val controlsManager = PluviaApp.inputControlsManager
            ?: InputControlsManager(context)
        val controllerProfile = buranControllerProfile(controlsManager, container)
        val touchSensitivity = controllerProfile?.cursorSpeed?.takeIf { it.isFinite() && it > 0f } ?: 1f
        val usesBnl = BuranGameLaunch.selection(context, appId) == BuranGameLaunch.Runtime.BNL
        if (usesBnl) {
            intent.putExtra("bnlLaunch", true)
        }
        intent.putExtra("touchSensitivity", touchSensitivity)
        intent.putExtra(BURAN_CONTROLLER_INPUT, buranControllerInput(container))
        buranControllerBindings(controllerProfile)?.let { intent.putExtra(BURAN_PHYSICAL_CONTROLLER, it) }
        val configured = BuranInstalledProton.configuredVersion(container)
        if (usesBnl || configured != null || requiresSteamClient) {
            check(ImageFSLegacyMigrator.migrateLegacyDirsIfNeeded(
                context, ImageFs.getDefaultRootDir(context), configured ?: DefaultVersion.BIONIC_WINE_VERSION,
            )) { context.getString(R.string.install_failed_message) }
        }
        val version = when {
            configured != null -> configured
            usesBnl -> BuranInstalledProton.installedFallback(context)?.version ?: DefaultVersion.BIONIC_WINE_VERSION
            headless -> DefaultVersion.BIONIC_WINE_VERSION
            requiresSteamClient -> BuranInstalledProton.STEAM_CLIENT_PROTON
            else -> null
        }
        // Resolve WoWBox64 against the Proton actually being launched, even for an old glibc profile.
        if (container != null || version != null) {
            val config = JSONObject(container?.containerJson ?: "{}")
            if (version != null) {
                config.put("containerVariant", Container.BIONIC)
                config.put("wineVersion", version)
                config.put("emulator", container?.emulator ?: Container.DEFAULT_EMULATOR)
                container?.let { config.put("box64Version", it.box64Version) }
            }
            ContainerComponentPreparation.ensureInstalled(
                context, config.toString(), callbacks.setLoadingMessage, callbacks.setLoadingProgress,
            )
        }
        val runtimeContainer = if (version != null && configured == null) {
            Container(appId).apply {
                containerVariant = Container.BIONIC
                wineVersion = version
                putExtra("hybridX64", container?.getExtra("hybridX64", "false") ?: "false")
            }
        } else container
        if (runtimeContainer != null) {
            LaunchDependencies().ensureLaunchDependencies(
                context, runtimeContainer, gameSource, gameId, callbacks.setLoadingMessage, callbacks.setLoadingProgress,
                prepareSteamAssets = false,
            )
            if (version != null) {
                check(ContainerComponentPreparation.ensureImage(
                    context, runtimeContainer, callbacks.setLoadingMessage, callbacks.setLoadingProgress,
                )) { context.getString(R.string.install_failed_message) }
            }
        }
        if (version == null) BuranCpuPackages.attach(context, container, intent)
        BuranGraphicsPackages.attach(context, container, intent)
        return version?.let { BuranInstalledProton.requireSelection(context, it) }
    }

    suspend fun start(proton: BuranInstalledProton.Selection?): Closeable? {
        var host: Closeable? = null
        try {
            if (headless) {
                BuranInstalledProton.attach(context, "$appId-headless-${app.gamenative.PrefManager.steamUserSteamId64}", container, intent, checkNotNull(proton))
                BuranHeadlessSteam.prepare(context, intent, callbacks)
            } else if (requiresSteamClient) {
                callbacks.setLoadingMessage(context.getString(R.string.connecting_to_steam))
                callbacks.setLoadingProgress(-1f)
                host = BuranSteamClientHost.start(context, intent, container, callbacks, checkNotNull(proton))
                val prefix = checkNotNull(intent.getBundleExtra("steamBionicRuntime")?.getString("prefix"))
                val target = Container(appId).apply {
                    rootDir = checkNotNull(java.io.File(prefix).parentFile)
                    isLaunchBionicSteam = true
                }
                val helper = app.gamenative.service.StoreLaunch.prepare(context, target, GameSource.STEAM,
                    intent.getIntExtra("steamAppId", 0), callbacks.setLoadingMessage, callbacks.setLoadingProgress)
                if (helper != null) {
                    if (helper == app.gamenative.service.ubisoft.UbisoftHelperDeployment.EXECUTABLE) {
                        val folder = java.io.File(checkNotNull(intent.getStringExtra("gameDirectory"))).name
                        val original = app.gamenative.launch.SteamLaunchCommand(
                            folder, checkNotNull(intent.getStringExtra("executable")), intent.getStringExtra("workingDirectory").orEmpty(),
                        )
                        val arguments = original.ubisoftArguments(intent.getStringArrayListExtra("gameArguments").orEmpty())
                        intent.putStringArrayListExtra("gameArguments", ArrayList(arguments))
                    }
                    intent.removeExtra("workingDirectory")
                    intent.putExtra("executable", helper)
                }
            } else if (proton != null) {
                BuranInstalledProton.attach(context, appId, container, intent, proton)
                host = BuranInstalledProton.attachCasefoldProjection(context, intent)
            }
            host = combine(host, BuranSysVShm.start(context, intent))
            return combine(host, BuranPulseAudio.start(context, intent, container))
        } catch (error: Throwable) {
            host?.close()
            throw error
        }
    }

    private fun combine(previous: Closeable?, next: Closeable?): Closeable? {
        if (next == null) return previous
        return Closeable {
            try {
                previous?.close()
            } finally {
                next.close()
            }
        }
    }
}
