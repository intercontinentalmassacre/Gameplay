package app.gamenative.ui.screen.library.appscreen

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import app.gamenative.R
import app.gamenative.localgames.BuranGameLaunch
import app.gamenative.localgames.BuranGameLaunch.Runtime
import app.gamenative.ui.component.dialog.SingleChoiceDialog
import app.gamenative.ui.component.settings.SettingsSwitch
import app.gamenative.ui.data.AppMenuOption
import app.gamenative.ui.enums.AppOptionMenuType

@Composable
internal fun gameRuntimeOption(context: Context, appId: String): AppMenuOption? {
    if (!BuranGameLaunch.isAvailable()) return null
    var showDialog by remember(appId) { mutableStateOf(false) }
    var selection by remember(appId) { mutableStateOf(BuranGameLaunch.selection(context, appId)) }
    if (showDialog) {
        var wineDesktop by remember(appId, selection) {
            mutableStateOf(BuranGameLaunch.wineDesktop(context, appId))
        }
        val options = listOf(Runtime.WINLATOR, Runtime.BURAN, Runtime.BNL)
        val labels = listOf(
            stringResource(R.string.local_runtime_default),
            stringResource(R.string.local_runtime_buran),
            stringResource(R.string.local_runtime_bnl),
        )
        SingleChoiceDialog(
            openDialog = true,
            title = stringResource(R.string.local_runtime_title),
            items = labels,
            currentItem = options.indexOf(selection).coerceAtLeast(0),
            onSelected = { index ->
                selection = options[index]
                BuranGameLaunch.select(context, appId, selection)
                if (selection == Runtime.WINLATOR) showDialog = false
            },
            onDismiss = { showDialog = false },
            additionalContent = {
                if (selection != Runtime.WINLATOR) {
                    SettingsSwitch(
                        state = wineDesktop,
                        title = { Text(stringResource(R.string.buran_wine_desktop)) },
                        onCheckedChange = { enabled ->
                            wineDesktop = enabled
                            BuranGameLaunch.setWineDesktop(context, appId, enabled)
                        },
                    )
                }
            },
        )
    }
    return AppMenuOption(AppOptionMenuType.GameRuntime) { showDialog = true }
}
