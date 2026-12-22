package com.amc.autopilot.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopWindowPreferencesTest {
    @Test
    fun `the window preferences stay under the node installed copies already use`() {
        assertEquals("com/jagdeep/autopilot/window", WINDOW_PREFERENCES_NODE)
    }
}
