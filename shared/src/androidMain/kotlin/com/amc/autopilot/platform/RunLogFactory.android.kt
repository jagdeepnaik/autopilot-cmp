package com.amc.autopilot.platform

import com.amc.home.domain.amc.NoRunLogOutbox
import com.amc.shared.diagnostics.NoRunLog
import com.amc.shared.diagnostics.NoRunLogFiles
import kotlinx.coroutines.flow.emptyFlow

// Run logs are written on desktop computers only for now.
internal actual fun createRunLogServices(): RunLogServices =
    RunLogServices(NoRunLog, NoRunLogFiles, NoRunLogOutbox, emptyFlow())
