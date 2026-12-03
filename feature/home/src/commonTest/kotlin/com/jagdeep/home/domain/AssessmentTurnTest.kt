package com.jagdeep.home.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssessmentTurnTest {
    @Test fun one_run_gets_it_at_once_and_others_queue_first_come_first_served() {
        val turn = AssessmentTurn()
        assertTrue(turn.request("a"))
        assertTrue(turn.request("a"), "Asking again while holding it changes nothing")
        assertFalse(turn.request("b"))
        assertFalse(turn.request("c"))
        assertFalse(turn.request("b"), "No place twice in the queue")
        assertEquals(listOf("b", "c"), turn.state.value.queue)
        assertEquals(2, turn.place("c"))
        assertTrue(turn.busyFor("b"))
        assertFalse(turn.busyFor("a"))
        turn.release("c")
        assertEquals(listOf("b"), turn.state.value.queue, "Leaving the queue")
        turn.release("a")
        assertEquals("b", turn.state.value.holder)
        assertNull(turn.place("a"))
        turn.release("b")
        assertNull(turn.state.value.holder)
    }
}
