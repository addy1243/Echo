package dev.echo.app.account

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.echo.app.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class SocialStageUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun stageProfileSetup() {
        val existing = runBlocking { SocialApiClient().getMe("stage-bob").optString("username").isNotBlank() }
        compose.waitForIdle()
        if (compose.onAllNodesWithText("Skip").fetchSemanticsNodes().isNotEmpty()) compose.onNodeWithText("Skip").performClick()
        compose.onNodeWithText("Profile", useUnmergedTree = true).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Stage identity: bob", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Stage identity: bob", useUnmergedTree = true).assertExists()
        if (!existing) {
            compose.onNodeWithText("Username (3–24 letters, numbers or underscores)").performScrollTo().performTextInput("stage_bob")
            compose.onNodeWithText("Profile name (up to 40 characters)").performScrollTo().performTextInput("Stage Bob")
            compose.onNodeWithText("Set up social profile", useUnmergedTree = true).performScrollTo().performClick()
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Edit profile", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Edit profile", useUnmergedTree = true).assertExists()
        if (!existing) {
            compose.onNodeWithContentDescription("Share when online", useUnmergedTree = true).assertIsOn()
            compose.onNodeWithContentDescription("Share current song", useUnmergedTree = true).assertIsOn()
        }
    }
}

