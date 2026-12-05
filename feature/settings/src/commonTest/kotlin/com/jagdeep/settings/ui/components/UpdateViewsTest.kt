package com.jagdeep.settings.ui.components

import com.jagdeep.shared.update.AppUpdate
import com.jagdeep.shared.update.UpdateInstall
import kotlin.test.Test
import kotlin.test.assertEquals

class UpdateViewsTest {
    private val update = AppUpdate("1.23.4", 309, "https://amc.example/downloads")

    @Test
    fun `given each stage of the update, when labelled, then the sidebar says where it is`() {
        assertEquals("Update 1.23.4", updateLabel(update, UpdateInstall.None))
        assertEquals("Downloading…", updateLabel(update, UpdateInstall.Downloading(update, 0, 0)))
        assertEquals("Downloading 42%", updateLabel(update, UpdateInstall.Downloading(update, 42, 100)))
        assertEquals("Install 1.23.4", updateLabel(update, UpdateInstall.Downloaded(update)))
        assertEquals("Installs when idle", updateLabel(update, UpdateInstall.Downloaded(update, waiting = true)))
        assertEquals("Installing…", updateLabel(update, UpdateInstall.Installing(update)))
        assertEquals("Update failed", updateLabel(update, UpdateInstall.Failed(update, "Offline")))
    }
}
