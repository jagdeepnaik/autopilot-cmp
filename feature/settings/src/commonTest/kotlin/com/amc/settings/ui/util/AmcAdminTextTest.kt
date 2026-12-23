package com.amc.settings.ui.util

import com.amc.shared.amc.AmcAdminMachine
import com.amc.shared.amc.AmcMachineStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AmcAdminTextTest {
    @Test
    fun `given a reported app version, when a machine is summarised, then its version and build show`() {
        assertEquals("version 1.22.2 (297)", appVersionText("1.22.2+build.297.g6b7b851"))
        assertEquals("version 1.22.2", appVersionText("1.22.2"))
        assertEquals("version dev", appVersionText("dev"))
        val machine =
            AmcAdminMachine(
                "m_1", "AutoPilot on Windows", "windows", AmcMachineStatus.Approved,
                null, null, null, "a_1", "Asha", null, "1.23.0+build.300.gabc",
            )
        assertTrue("version 1.23.0 (300)" in machineSummary(machine, 0), machineSummary(machine, 0))
    }
}
