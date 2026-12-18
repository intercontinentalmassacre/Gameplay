package app.gamenative.ui.component.dialog

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.gamenative.R
import app.gamenative.ui.theme.PluviaTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ru-port")
class InstallContainerSectionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun collapsedSectionShowsTheCurrentSelectionAndKeepsOverrides() {
        val activity = compose.activity
        val options = InstallContainerOptions(activity, "STEAM_123").apply {
            ready = true
            versions = listOf("2.7")
            canChooseStorage = true
        }
        val title = activity.getString(R.string.download_container_title)
        val profile = activity.getString(R.string.game_install_profile)
        compose.setContent { PluviaTheme { Column { InstallContainerSection(options) } } }
        compose.onNodeWithText(activity.getString(R.string.download_container_auto)).assertExists()
        compose.onNodeWithText(profile).assertDoesNotExist()
        compose.onNodeWithText(title).performClick()
        compose.onNodeWithText(profile).assertExists()
        compose.onNodeWithText(activity.getString(R.string.download_container_shared)).assertExists()
        compose.runOnIdle { options.dxvk = "2.7" }
        compose.onNodeWithText(title).performClick()
        compose.onNodeWithText("DXVK 2.7", substring = true).assertExists()
    }
}
