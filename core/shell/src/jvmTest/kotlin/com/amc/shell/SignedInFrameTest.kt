package com.amc.shell

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.amc.ui.components.AppBarTop
import com.amc.ui.layout.LayoutClass
import com.amc.ui.layout.ProvideLayoutClass
import com.amc.ui.navigation.MainNavigationItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The frame of a phone and a tablet: which navigation shows, and that the tablet's top bar stays. */
@OptIn(ExperimentalTestApi::class)
class SignedInFrameTest {
    private object Page : NavKey

    private val items: Map<NavKey, MainNavigationItem> = mapOf(Page to MainNavigationItem("Pages", Icons.Default.Home))

    @Test
    fun `given a tablet when the page scrolls then the top bar collapses and keeps title and back`() =
        runDesktopComposeUiTest(800, 1280) {
            setContent {
                MaterialTheme {
                    ProvideLayoutClass(LayoutClass.Tablet) {
                        SignedInFrame(Page, items, {}, topBar = { AppBarTop("Title", Page, {}, {}, {}) }) { padding ->
                            LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("list")) {
                                items(100) { Text("Row $it", Modifier.padding(16.dp)) }
                            }
                        }
                    }
                }
            }
            val atRest = onNodeWithTag("list").getUnclippedBoundsInRoot().top
            onNodeWithTag("list").performTouchInput { swipeUp() }
            waitForIdle()
            val scrolled = onNodeWithTag("list").getUnclippedBoundsInRoot().top
            assertTrue(scrolled < atRest, "the bar did not collapse: $atRest then $scrolled")
            assertTrue(scrolled > 0.dp, "the bar was removed")
            onNodeWithText("Title").assertIsDisplayed()
            onNodeWithContentDescription("Back").assertIsDisplayed()
            onNodeWithText("Pages").assertIsDisplayed()
        }

    @Test
    fun `given a foldable when it opens then the page keeps its state`() = runDesktopComposeUiTest(800, 900) {
        var layout by mutableStateOf(LayoutClass.Phone)
        var created = 0
        setContent {
            MaterialTheme {
                ProvideLayoutClass(layout) {
                    SignedInFrame(Page, items, {}, topBar = {}) { padding ->
                        remember { ++created }
                        Text("Page", Modifier.padding(padding))
                    }
                }
            }
        }
        waitForIdle()
        layout = LayoutClass.Tablet
        waitForIdle()
        onNodeWithText("Page").assertIsDisplayed()
        assertEquals(1, created)
    }
}
