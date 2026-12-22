package com.amc.ui.layout

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class LayoutClassTest {
    @Test
    fun `given the desktop app then it is Desktop whatever the window size`() {
        assertEquals(LayoutClass.Desktop, layoutClassFor(360.dp, 640.dp, desktop = true))
        assertEquals(LayoutClass.Desktop, layoutClassFor(1440.dp, 900.dp, desktop = true))
    }

    @Test
    fun `given a narrow tall window then it is a Phone`() {
        assertEquals(LayoutClass.Phone, layoutClassFor(412.dp, 915.dp, desktop = false))
        assertEquals(LayoutClass.Phone, layoutClassFor(599.dp, 1000.dp, desktop = false))
    }

    @Test
    fun `given a window from 600 dp wide then it is a Tablet`() {
        assertEquals(LayoutClass.Tablet, layoutClassFor(600.dp, 1000.dp, desktop = false))
        assertEquals(LayoutClass.Tablet, layoutClassFor(800.dp, 1280.dp, desktop = false))
    }

    @Test
    fun `given a phone on its side then it is a Tablet`() {
        assertEquals(LayoutClass.Tablet, layoutClassFor(915.dp, 412.dp, desktop = false))
    }

    @Test
    fun `given a wide tablet then wide layouts are allowed but a phone never gets them`() {
        assertEquals(LayoutClass.Tablet, layoutClassFor(840.dp, 1000.dp, desktop = false))
        assertEquals(LayoutClass.Phone, layoutClassFor(412.dp, 915.dp, desktop = false))
    }
}
