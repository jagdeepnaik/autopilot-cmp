package com.jagdeep.ui.util

import kotlin.test.Test
import kotlin.test.assertEquals

class CountdownFormattingTest {
    @Test fun countsDownInMinutesAndHours() {
        assertEquals("29:58", countdownText(29 * 60_000L + 58_000))
        assertEquals("1:05:09", countdownText(3_909_000))
        assertEquals("0:01", countdownText(400))
        assertEquals("0:00", countdownText(-5_000))
    }
}
