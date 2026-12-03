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
}
