package com.amc.home.ui.components

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.amc.autopilot.database.room.learning.LearningAccount
import com.amc.home.domain.ProgressProfileRequest
import com.amc.ui.themes.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class CourseProgressUiTest {
    @Test fun `choose a saved profile or enter a separate profile without a website username`() = runDesktopComposeUiTest {
        var confirmed: String? = null
        val profiles =
            listOf(
                LearningAccount("sagarmeinyog:recent", "Recent user", 10),
                LearningAccount("sagarmeinyog:older", "Older user", 20),
            )
        setContent {
            AppTheme {
                CourseProgressPanel(ProgressProfileRequest("token", profiles = profiles), null) { token, name ->
                    assertEquals("token", token)
                    confirmed =
                        name
                }
            }
        }
        onNodeWithText("Choose profile").assertIsDisplayed()
        onNodeWithText("Recent user").assertExists()
        runOnIdle { assertNull(confirmed) }
        onNodeWithText("Continue").performClick()
        runOnIdle { assertEquals("sagarmeinyog:recent", confirmed) }
        onNodeWithText("Recent user").performClick()
        onNodeWithText("Older user").performClick()
        onNodeWithText("Continue").performClick()
        runOnIdle { assertEquals("sagarmeinyog:older", confirmed) }
    }

    @Test fun `profile found on the page is offered before manual entry`() = runDesktopComposeUiTest {
        var confirmed: String? = null
        setContent {
            AppTheme {
                CourseProgressPanel(ProgressProfileRequest("token", detectedProfileName = "Jagdeep Naik"), null) {
                        _,
                        name,
                    ->
                    confirmed =
                        name
                }
            }
        }
        onNodeWithText("Found on page: Jagdeep Naik").assertIsDisplayed()
        onNodeWithText("Continue").performClick()
        runOnIdle { assertEquals("Jagdeep Naik", confirmed) }
    }
}
