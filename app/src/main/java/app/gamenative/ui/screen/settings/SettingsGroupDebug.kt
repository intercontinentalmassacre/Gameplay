package app.gamenative.ui.screen.settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import app.gamenative.CrashHandler
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import app.gamenative.R
import app.gamenative.service.SteamService
import app.gamenative.ui.component.dialog.CrashLogDialog
import app.gamenative.ui.theme.settingsTileColors
import app.gamenative.ui.theme.settingsTileColorsDebug
import com.alorma.compose.settings.ui.SettingsGroup
import app.gamenative.ui.component.settings.SettingsMenuLink
import app.gamenative.ui.component.settings.SettingsSwitch
import app.gamenative.BuildConfig
import app.gamenative.PrefManager
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.ui.theme.settingsTileColorsAlt
import com.winlator.PrefManager as WinlatorPrefManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import app.gamenative.ui.component.dialog.WineDebugChannelsDialog

@Suppress("UnnecessaryOptInAnnotation") // ExperimentalFoundationApi
@OptIn(ExperimentalCoilApi::class, ExperimentalFoundationApi::class)
@Composable
fun SettingsGroupDebug() {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    if (!isPreview) {
        PrefManager.init(context)
        WinlatorPrefManager.init(context)
    }

    // Load Wine debug channels and prepare selection state
    var allWineChannels by remember { mutableStateOf<List<String>>(emptyList()) }
    var showChannelsDialog by remember { mutableStateOf(false) }
    var selectedWineChannels by remember { mutableStateOf(
        if (isPreview) emptyList() else PrefManager.wineDebugChannels.split(",")
    ) }
    LaunchedEffect(Unit) {
        // Read the list of channels from assets
        val json = context.assets.open("wine_debug_channels.json").bufferedReader().use { it.readText() }
        allWineChannels = Json.decodeFromString(json)
    }

    // Dialog for selecting channels
    WineDebugChannelsDialog(
        openDialog = showChannelsDialog,
        allChannels = allWineChannels,
        currentSelection = selectedWineChannels,
        onSave = { newSelection ->
            selectedWineChannels = newSelection
            if (!isPreview) {
                PrefManager.wineDebugChannels = newSelection.joinToString(",")
            }
            showChannelsDialog = false
        },
        onDismiss = { showChannelsDialog = false }
    )

    /* Crash Log stuff */
    var showLogcatDialog by rememberSaveable { mutableStateOf(false) }
    // states for debug toggles
    var enableWineDebugPref by rememberSaveable {
        mutableStateOf(if (isPreview) false else PrefManager.enableWineDebug)
    }
    var enableBox86Logs by rememberSaveable { mutableStateOf(
        if (isPreview) false else WinlatorPrefManager.getBoolean("enable_box86_64_logs", false)
    ) }
    var latestCrashFile: File? by rememberSaveable { mutableStateOf(null) }
    val scope = rememberCoroutineScope()
    var bnlRunning by remember { mutableStateOf(false) }
    var bnlText by remember { mutableStateOf("") }
    var showBnlDialog by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val crashDir = File(context.getExternalFilesDir(null), "crash_logs")
        latestCrashFile = crashDir.listFiles()
            ?.filter { it.name.startsWith("pluvia_crash_") }
            ?.maxByOrNull { it.lastModified() }
    }

    /* Save crash log */
    val saveResultContract = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { resultUri ->
        try {
            resultUri?.let { uri ->
                context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                    latestCrashFile?.inputStream()?.use { inputStream ->
                        inputStream.copyTo(outputStream)
                    }
                }
            }
        } catch (e: Exception) {
            SnackbarManager.show("Failed to save logcat to destination")
        }
    }

    /* Save log cat */
    val saveLogCat = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { resultUri ->
        try {
            resultUri?.let {
                val logs = CrashHandler.getAppLogs(1000)
                context.contentResolver.openOutputStream(resultUri)?.use { outputStream ->
                    outputStream.write(logs.toByteArray())
                }
            }
        } catch (e: Exception) {
            SnackbarManager.show(context.getString(R.string.toast_failed_log_save))
        }
    }

    if (showLogcatDialog && latestCrashFile != null) {
        val crashText by produceState("Loading...", latestCrashFile) {
            value = withContext(Dispatchers.IO) { readTail(latestCrashFile) }
        }
        CrashLogDialog(
            visible = true,
            fileName = latestCrashFile?.name ?: "No Filename",
            fileText = crashText,
            onSave = { latestCrashFile?.let { file -> saveResultContract.launch(file.name) } },
            onDismissRequest = { showLogcatDialog = false },
        )
    }

    val saveBnlReport = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { resultUri ->
        try {
            resultUri?.let { uri ->
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(bnlText.toByteArray())
                }
            }
        } catch (e: Exception) {
            SnackbarManager.show("Failed to save the BNL report")
        }
    }

    if (showBnlDialog) {
        CrashLogDialog(
            visible = true,
            fileName = "bnl-stage1-report.json",
            fileText = bnlText,
            onSave = { saveBnlReport.launch("bnl-stage1-report.json") },
            onDismissRequest = { showBnlDialog = false },
        )
    }

    /* Wine Debug Log export setup */
    var showWineLogDialog by rememberSaveable { mutableStateOf(false) }
    var latestWineLogFile: File? by rememberSaveable { mutableStateOf(null) }
    LaunchedEffect(Unit) {
        val wineLogDir = File(context.getExternalFilesDir(null), "wine_logs")
        wineLogDir.mkdirs()
        latestWineLogFile = wineLogDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("wine_") && it.extension == "log" }
            ?.maxByOrNull { it.lastModified() }
    }
    val saveWineLogContract = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { resultUri ->
        try {
            resultUri?.let { uri ->
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    latestWineLogFile?.inputStream()?.use { input -> input.copyTo(output) }
                }
            }
        } catch (e: Exception) {
            SnackbarManager.show("Failed to save Wine log to destination")
        }
    }

    if (showWineLogDialog && latestWineLogFile != null) {
        val wineText by produceState("Loading...", latestWineLogFile) {
            value = withContext(Dispatchers.IO) { readTail(latestWineLogFile) }
        }
        CrashLogDialog(
            visible = true,
            fileName = latestWineLogFile?.name ?: "wine_debug.log",
            fileText = wineText,
            onSave = { latestWineLogFile?.let { file -> saveWineLogContract.launch(file.name) } },
            onDismissRequest = { showWineLogDialog = false },
        )
    }

    SettingsGroup(title = { Text(stringResource(R.string.logs)) }) {
        SettingsMenuLink(
            colors = settingsTileColors(),
            title = { Text(text = stringResource(R.string.settings_save_logcat_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_save_logcat_subtitle)) },
            onClick = { saveLogCat.launch("app_logs_${CrashHandler.timestamp}.txt") },
        )
        SettingsMenuLink(
            colors = settingsTileColors(),
            title = { Text(text = stringResource(R.string.settings_debug_view_crash_title)) },
            subtitle = {
                Text(
                    text = if (latestCrashFile != null)
                        stringResource(R.string.settings_debug_view_crash_subtitle)
                    else
                        stringResource(R.string.settings_debug_no_crash_logs)
                )
            },
            enabled = latestCrashFile != null,
            onClick = { showLogcatDialog = true },
        )

        SettingsMenuLink(
            colors = settingsTileColors(),
            title = { Text(text = stringResource(R.string.settings_debug_view_log_title)) },
            subtitle = {
                Text(
                    text = if (latestWineLogFile != null)
                        stringResource(R.string.settings_debug_view_log_subtitle)
                    else
                        stringResource(R.string.settings_debug_no_wine_logs)
                )
            },
            enabled = latestWineLogFile != null,
            onClick = { showWineLogDialog = true },
        )
    }

    SettingsGroup(title = { Text(stringResource(R.string.settings_debug_capture_group)) }) {
        val channelCount = selectedWineChannels.count { it.isNotBlank() }
        SettingsMenuLink(
            colors = settingsTileColors(),
            title = { Text(text = stringResource(R.string.settings_debug_wine_channels_title)) },
            subtitle = {
                Text(
                    text = if (channelCount > 0)
                        stringResource(R.string.settings_debug_channel_count, channelCount)
                    else
                        stringResource(R.string.settings_debug_no_channels_selected)
                )
            },
            onClick = { showChannelsDialog = true },
        )
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            state = enableWineDebugPref,
            title = { Text(text = stringResource(R.string.settings_debug_wine_logs_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_debug_wine_logs_subtitle)) },
            onCheckedChange = {
                enableWineDebugPref = it
                if (!isPreview) {
                    PrefManager.enableWineDebug = it
                }
            },
        )
        SettingsSwitch(
            colors = settingsTileColorsAlt(),
            state = enableBox86Logs,
            title = { Text(text = stringResource(R.string.settings_debug_box_logs_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_debug_box_logs_subtitle)) },
            onCheckedChange = {
                enableBox86Logs = it
                if (!isPreview) {
                    WinlatorPrefManager.putBoolean("enable_box86_64_logs", it)
                }
            },
        )
    }

    if (BuildConfig.MODERN_ANDROID) SettingsGroup(title = { Text("Buran Native Loader") }) {
        val bnlReport = if (isPreview) null else BnlDebugBridge.reportFile(context)
        SettingsMenuLink(
            colors = settingsTileColors(),
            title = { Text("Run stage 1 probe") },
            subtitle = {
                Text(
                    text = if (bnlRunning) {
                        "Running Bionic control and glibc probes…"
                    } else {
                        "Bionic control + glibc process without PRoot (internal experiment)"
                    },
                )
            },
            enabled = !bnlRunning,
            onClick = {
                bnlRunning = true
                scope.launch {
                    try {
                        bnlText = withContext(Dispatchers.IO) { BnlDebugBridge.run(context) }
                        showBnlDialog = true
                    } catch (error: Exception) {
                        bnlText = "BNL diagnostic failed: " +
                            (error.message ?: error.javaClass.simpleName)
                        showBnlDialog = true
                    } finally {
                        bnlRunning = false
                    }
                }
            },
        )
        if (bnlRunning) {
            SettingsMenuLink(
                colors = settingsTileColorsDebug(),
                title = { Text("Cancel BNL run") },
                subtitle = { Text("Stop the probe and its child") },
                onClick = { BnlDebugBridge.cancel() },
            )
        }
        SettingsMenuLink(
            colors = settingsTileColors(),
            title = { Text("View last BNL report") },
            subtitle = { Text(bnlReport?.path ?: "Unavailable in this build") },
            enabled = bnlReport?.isFile == true,
            onClick = {
                bnlText = runCatching { bnlReport?.readText() }
                    .getOrNull() ?: "BNL report is unavailable"
                showBnlDialog = true
            },
        )
    }

    SettingsGroup(title = { Text(stringResource(R.string.settings_debug_maintenance_group)) }) {
        SettingsMenuLink(
            modifier = Modifier.combinedClickable(
                onLongClick = {
                    SteamService.logOut()
                    (context as ComponentActivity).finishAffinity()
                },
                onClick = {
                    SnackbarManager.show("Long click to activate")
                },
            ),
            colors = settingsTileColorsDebug(),
            title = { Text(text = stringResource(R.string.settings_debug_clear_prefs_title)) },
            subtitle = { Text(stringResource(R.string.settings_debug_clear_prefs_subtitle)) },
            onClick = {},
        )

        SettingsMenuLink(
            modifier = Modifier.combinedClickable(
                onLongClick = {
                    SteamService.stop()
                    SteamService.clearDatabase()
                    (context as ComponentActivity).finishAffinity()
                },
                onClick = {
                    SnackbarManager.show("Long click to activate")
                },
            ),
            colors = settingsTileColorsDebug(),
            title = { Text(text = stringResource(R.string.settings_debug_clear_db_title)) },
            subtitle = { Text(stringResource(R.string.settings_debug_clear_db_subtitle)) },
            onClick = {},
        )

        SettingsMenuLink(
            modifier = Modifier.combinedClickable(
                onLongClick = {
                    context.imageLoader.diskCache?.clear()
                    context.imageLoader.memoryCache?.clear()
                },
                onClick = {
                    SnackbarManager.show("Long click to activate")
                },
            ),
            colors = settingsTileColorsDebug(),
            title = { Text(text = stringResource(R.string.settings_debug_clear_cache_title)) },
            subtitle = { Text(text = stringResource(R.string.settings_debug_clear_cache_subtitle)) },
            onClick = {},
        )
    }
}

/** Keeps the Buran-only diagnostic out of legacy variants that do not link :buran. */
private object BnlDebugBridge {
    private fun probe(): Any? = runCatching {
        val type = Class.forName("org.buran.runtime.BnlProbe")
        type.getField("INSTANCE").get(null)
    }.getOrNull()

    fun reportFile(context: android.content.Context): File? = runCatching {
        val type = Class.forName("org.buran.runtime.BnlProbe")
        val instance = probe() ?: return null
        type.getMethod("reportFile", android.content.Context::class.java)
            .invoke(instance, context) as? File
    }.getOrNull()

    fun run(context: android.content.Context): String {
        val type = Class.forName("org.buran.runtime.BnlProbe")
        val instance = type.getField("INSTANCE").get(null)
        val result = type.getMethod("run", android.content.Context::class.java)
            .invoke(instance, context)
        return result.javaClass.getMethod("getSummary").invoke(result) as String
    }

    fun cancel() {
        runCatching {
            val type = Class.forName("org.buran.runtime.BnlProbe")
            val instance = type.getField("INSTANCE").get(null)
            type.getMethod("cancel").invoke(instance)
        }
    }
}

// readTail allocates ByteArray of this size, so must fit in Int
private const val MAX_LOG_DISPLAY_BYTES = 256 * 1024L // 256 KB

private fun readTail(file: File?): String {
    check(MAX_LOG_DISPLAY_BYTES <= Int.MAX_VALUE) { "MAX_LOG_DISPLAY_BYTES exceeds Int.MAX_VALUE" }
    if (file == null || !file.exists()) return "File not found: ${file?.name ?: "null"}"
    return try {
        val len = file.length()
        if (len <= MAX_LOG_DISPLAY_BYTES) {
            file.readText(Charsets.UTF_8)
        } else {
            val start = maxOf(0L, len - MAX_LOG_DISPLAY_BYTES)
            java.io.RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val bytes = ByteArray((len - start).toInt())
                raf.readFully(bytes)
                val text = bytes.toString(Charsets.UTF_8)
                // drop partial first line
                val idx = text.indexOf('\n')
                val trimmed = if (idx >= 0) text.substring(idx + 1) else text
                "... (${(len + 1023) / 1024}KB, showing last ${MAX_LOG_DISPLAY_BYTES / 1024}KB) ...\n$trimmed"
            }
        }
    } catch (e: Exception) {
        "Failed to read file: ${e.message ?: e.javaClass.simpleName}"
    }
}
