package com.amc.home.domain

import com.amc.autopilot.localbridge.LocalBridge
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ScopedBridgeTest {
    private class Link : LocalBridge {
        override val connected = MutableStateFlow(true)
        override val problem = MutableStateFlow<String?>(null)
        override val incoming = MutableSharedFlow<String>(extraBufferCapacity = 16)
        override val browsers = MutableStateFlow(setOf(A, B))
        var shared: String? = null
        val own = mutableMapOf<String, String>()
        override fun publish(stateJson: String) {
            shared = stateJson
        }
        override fun publishTo(browser: String, stateJson: String?) {
            if (stateJson ==
                null
            ) {
                own.remove(browser)
            } else {
                own[browser] = stateJson
            }
        }
        override fun close() = Unit
    }

    private companion object {
        const val A = "aaaaaaaa-0000-0000-0000-000000000001"
        const val B = "bbbbbbbb-0000-0000-0000-000000000002"
    }

    private fun event(browser: String?) =
        """{"type":"courseChunk","chunk":"{\"browser\":\"zzzzzzzzzz\"}"${browser?.let {
            ""","browser":"$it""""
        }.orEmpty()}}"""

    @Test fun unbound_it_is_the_link_and_bound_runs_each_hear_only_their_browser() = runTest {
        val link = Link()
        val claims = BrowserClaims()
        val first = ScopedBridge(link, claims, backgroundScope)
        val second = ScopedBridge(link, claims, backgroundScope)
        val heardFirst = mutableListOf<String>()
        val heardSecond = mutableListOf<String>()
        backgroundScope.launch { first.incoming.collect { heardFirst += it } }
        backgroundScope.launch { second.incoming.collect { heardSecond += it } }
        runCurrent()

        first.publish("one")
        assertEquals("one", link.shared, "Unbound: exactly the single-browser way")
        link.incoming.emit(event(null))
        link.incoming.emit(event(A))
        runCurrent()
        assertEquals(2, heardFirst.size)

        assertTrue(second.bind(B))
        assertFalse(first.bind(B), "A browser belongs to one run")
        assertEquals(ScopedBridge.IDLE, link.shared, "Browsers without a run are told there's nothing to do")
        second.publish("two")
        assertEquals("two", link.own[B])
        heardFirst.clear()
        heardSecond.clear()
        link.incoming.emit(event(B))
        link.incoming.emit(event(A))
        link.incoming.emit(event(null))
        runCurrent()
        assertEquals(listOf(event(B)), heardSecond, "The escaped browser inside a chunk isn't mistaken for the sender")
        assertEquals(
            listOf(event(A), event(null)),
            heardFirst,
            "The unbound run doesn't hear a browser another run has",
        )

        second.close()
        assertNull(link.own[B])
        assertTrue(first.bind(B))
    }

    @Test fun a_bound_run_is_connected_only_while_its_browser_checks_in() = runTest {
        val link = Link()
        val run = ScopedBridge(link, BrowserClaims(), backgroundScope)
        run.bind(A)
        runCurrent()
        assertTrue(run.connected.value)
        link.browsers.value = setOf(B)
        runCurrent()
        assertFalse(run.connected.value)
    }

    @Test fun a_run_started_without_a_browser_takes_the_first_page_that_answers_and_ignores_the_other() = runTest {
        val link = Link()
        val run = ScopedBridge(link, BrowserClaims(), backgroundScope)
        val heard = mutableListOf<String>()
        backgroundScope.launch { run.incoming.collect { heard += it } }
        runCurrent()
        run.publish("go")
        run.bindToFirstPage()
        link.incoming.emit("""{"type":"extensionVersion","version":"1.19.3","browser":"$B"}""")
        runCurrent()
        assertNull(run.browser.value, "A hello from Page Helper says nothing about the page")
        link.incoming.emit(event(A))
        runCurrent()
        assertEquals(A, run.browser.value)
        assertEquals("go", link.own[A], "The bound browser gets the run's state at once")
        assertEquals(ScopedBridge.IDLE, link.shared, "The other browser is told there's nothing to do")
        heard.clear()
        link.incoming.emit(event(B))
        link.incoming.emit(event(A))
        runCurrent()
        assertEquals(listOf(event(A)), heard)
        run.close()
        assertNull(run.browser.value)
        link.incoming.emit(event(B))
        runCurrent()
        assertNull(run.browser.value, "Stopped: no longer binding")
    }

    @Test fun an_unbound_run_never_takes_an_out_of_date_browser() = runTest {
        val link = Link()
        val run = ScopedBridge(link, BrowserClaims(), backgroundScope, usable = { it != B })
        val heard = mutableListOf<String>()
        backgroundScope.launch { run.incoming.collect { heard += it } }
        runCurrent()
        run.bindToFirstPage()
        link.incoming.emit(event(B))
        runCurrent()
        assertNull(run.browser.value)
        assertTrue(heard.isEmpty(), "The old browser's page doesn't drive the run")
        link.incoming.emit(event(A))
        runCurrent()
        assertEquals(A, run.browser.value)
    }
}
