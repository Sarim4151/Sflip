package com.sarim.frameoverlay

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a real Android Emulator in CI; this is UI smoke coverage, not device acceptance. */
@RunWith(AndroidJUnit4::class)
class MainActivityEmulatorSmokeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appLaunchesAndWorkspaceNavigationWorks() {
        composeRule.onNodeWithText("Sflip").assertExists()
        composeRule.onNodeWithText("Create").assertExists()
        composeRule.onNodeWithText("Assets").assertExists()
        composeRule.onNodeWithText("Audio").assertExists()
        composeRule.onNodeWithText("Editor").assertExists()

        composeRule.onNodeWithText("Assets").performClick()
        composeRule.onNodeWithText("Premade Character & Object Bank").assertExists()

        composeRule.onNodeWithText("Audio").performClick()
        composeRule.onNodeWithText("Background Music & Sound Effects").assertExists()

        composeRule.onNodeWithText("Create").performClick()
        composeRule.onNodeWithText("Create an animation").assertExists()
    }
}
