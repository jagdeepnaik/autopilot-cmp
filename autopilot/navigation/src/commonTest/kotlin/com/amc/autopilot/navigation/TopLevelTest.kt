package com.amc.autopilot.navigation

import com.amc.ui.navigation.RouteStart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TopLevelTest {
    @Test
    fun `given the destinations then only Home is the start destination`() {
        assertTrue(TopLevel.Home is RouteStart)
        assertFalse(listOf(TopLevel.Activity, TopLevel.Sync, TopLevel.Help, TopLevel.Settings).any { it is RouteStart })
    }

    @Test
    fun `given the destinations then each has its own value`() {
        assertEquals(5, setOf(TopLevel.Home, TopLevel.Activity, TopLevel.Sync, TopLevel.Help, TopLevel.Settings).size)
    }
}
