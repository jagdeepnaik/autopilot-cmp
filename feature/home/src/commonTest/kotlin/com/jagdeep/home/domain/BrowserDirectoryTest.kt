package com.jagdeep.home.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class BrowserDirectoryTest {
    @Test fun browsers_are_named_in_turn_keep_their_names_and_can_be_renamed() = runTest {
        val online = MutableStateFlow(setOf("a1"))
        val names = MutableStateFlow(emptyMap<String, String>())
        val directory = BrowserDirectory(online, names, { names.value = it }, backgroundScope)
        runCurrent()
        assertEquals(mapOf("a1" to "Browser 1"), names.value)
        online.value = setOf("a1", "b2"); runCurrent()
        assertEquals("Browser 2", names.value["b2"])
        directory.rename("a1", "  Office – Ravi  "); runCurrent()
        directory.observeUser("a1", "Ravi Kumar"); runCurrent()
        online.value = setOf("b2"); runCurrent()
        val shown = directory.browsers.value
        assertEquals(listOf("Browser 2", "Office – Ravi"), shown.map { it.name }, "Connected first")
        assertEquals("Ravi Kumar", shown.last().smyUser)
        assertEquals(false, shown.last().connected)
        online.value = setOf("c3"); runCurrent()
        assertEquals("Browser 1", names.value["c3"], "A name freed by renaming is used again; Browser 2 is taken")
    }

    @Test fun each_browser_remembers_its_own_start_delay() = runTest {
        val names = MutableStateFlow(emptyMap<String, String>())
        val delays = MutableStateFlow(emptyMap<String, Int>())
        val directory = BrowserDirectory(MutableStateFlow(setOf("a1", "b2")), names, { names.value = it }, backgroundScope,
            delays, { delays.value = it })
        runCurrent()
        directory.rememberDelay("a1", 45); directory.rememberDelay("b2", 90); runCurrent()
        assertEquals(mapOf("a1" to 45, "b2" to 90), delays.value)
        assertEquals(mapOf("Browser 1" to 45, "Browser 2" to 90), directory.browsers.value.associate { it.name to it.startDelayMinutes })
    }
}
