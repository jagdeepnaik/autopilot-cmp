package com.amc.autopilot.di
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.amc.autopilot.TOP_LEVEL_ROUTES
import com.amc.autopilot.automation.HotKey
import com.amc.autopilot.navigation.TopLevel
import com.amc.autopilot.platform.readAppPreferences
import com.amc.autopilot.platform.writeAppPreferences
import com.amc.shared.preferences.AppPreferences
import com.amc.shared.preferences.ColorPalette
import com.amc.shared.preferences.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppWiringTest {
    @Test
    fun `given the app shell when listing destinations then routines come first`() {
        assertEquals(
            listOf(TopLevel.Home, TopLevel.Activity, TopLevel.Sync, TopLevel.Help, TopLevel.Settings),
            TOP_LEVEL_ROUTES,
        )
    }

    @Test
    fun `given preferences when written and read back then every field survives`() {
        val preferences = AppPreferences(
            themeMode = ThemeMode.Dark,
            colorPalette = ColorPalette.Ocean,
            toggleHotKey = HotKey.F9,
            captureHotKey = HotKey.F10,
            pageClickHotKey = HotKey.F11,
            pageScrollHotKey = HotKey.F12,
            stopWhenPointerMoves = false,
            stopAtScreenCorner = false,
            keepDisplayOn = true,
            keepDisplayOnWhileAppOpen = true,
            developerMode = true,
            assessmentSoundsEnabled = false,
            // Saved since 4 December 2026: without them the browser list was always empty.
            browserNames = mapOf("aaaaaaaa-1" to "Kedar - Chrome", "bbbbbbbb-2" to "Browser 2"),
            browserStartDelays = mapOf("aaaaaaaa-1" to 45, "bbbbbbbb-2" to 90),
            browserStartPicked = setOf("aaaaaaaa-1"),
        )
        val stored = mutablePreferencesOf()
        writeAppPreferences(preferences, stored)
        assertEquals(preferences, readAppPreferences(stored))
    }

    @Test
    fun `given the display setting when something runs then the display stays on and otherwise it sleeps as usual`() {
        assertTrue(
            shouldKeepDisplayAwake(
                routineEnabled = true,
                appEnabled = false,
                routineActive = true,
                pageHelperActive = false,
            ),
        )
        assertTrue(
            shouldKeepDisplayAwake(
                routineEnabled = true,
                appEnabled = false,
                routineActive = false,
                pageHelperActive = true,
            ),
        )
        assertFalse(
            shouldKeepDisplayAwake(
                routineEnabled = true,
                appEnabled = false,
                routineActive = false,
                pageHelperActive = false,
            ),
            "Idle",
        )
        assertFalse(
            shouldKeepDisplayAwake(
                routineEnabled = false,
                appEnabled = false,
                routineActive = true,
                pageHelperActive = true,
            ),
            "Both off",
        )
        assertTrue(
            shouldKeepDisplayAwake(
                routineEnabled = false,
                appEnabled = true,
                routineActive = false,
                pageHelperActive = false,
            ),
            "App open",
        )
        assertTrue(
            shouldKeepDisplayAwake(
                routineEnabled = true,
                appEnabled = true,
                routineActive = true,
                pageHelperActive = false,
            ),
            "Both on",
        )
    }

    @Test
    fun `explicit display off preference survives the enabled default`() {
        val stored = mutablePreferencesOf()
        writeAppPreferences(AppPreferences(keepDisplayOn = false), stored)
        assertFalse(readAppPreferences(stored).keepDisplayOn)
    }

    @Test
    fun `given nothing saved when read then the defaults apply`() {
        assertEquals(AppPreferences(), readAppPreferences(mutablePreferencesOf()))
        assertTrue(readAppPreferences(mutablePreferencesOf()).assessmentSoundsEnabled)
        assertFalse(readAppPreferences(mutablePreferencesOf()).keepDisplayOn)
        assertFalse(readAppPreferences(mutablePreferencesOf()).keepDisplayOnWhileAppOpen)
    }
}
