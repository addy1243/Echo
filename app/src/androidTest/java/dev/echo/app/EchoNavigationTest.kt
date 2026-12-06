package dev.echo.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import org.junit.Rule
import org.junit.Test

class EchoNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun libraryAndSearchRemainAccessibleWithoutAccount() {
        compose.onNodeWithText("Library", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Your collection").assertIsDisplayed()
        compose.onNodeWithText("Import public playlist link").assertIsDisplayed()
        compose.onNodeWithText("Import Spotify data file").assertIsDisplayed()
        compose.onNodeWithText("Import Spotify data file").assertIsEnabled()
        compose.onNodeWithText("New playlist").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Search", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Find your next favorite").assertIsDisplayed()
        compose.onNodeWithText("Search YouTube songs").assertIsDisplayed()
        compose.onNodeWithText("No API key needed", substring = true).assertIsDisplayed()
        compose.onNodeWithText("YouTube Data API key").assertDoesNotExist()
        compose.onNodeWithText("Licensed audio").performClick()
        compose.onNodeWithText("Search licensed audio").assertIsDisplayed()
    }
}
