package com.jagdeep.autopilot.platform

import com.jagdeep.home.domain.amc.RunLogOutbox
import com.jagdeep.shared.diagnostics.RunLog
import com.jagdeep.shared.diagnostics.RunLogFiles
import kotlinx.coroutines.flow.Flow

/**
 * The always-on routine run logs (desktop): the writer the routines use, the folder Settings shows,
 * the queue AMC uploads from, and a signal for each run that ends.
 */
internal class RunLogServices(
    val log: RunLog,
    val files: RunLogFiles,
    val outbox: RunLogOutbox,
    val finished: Flow<String>,
    val close: () -> Unit = {},
    /** A writer of its own for each further run in parallel, in the same folder (owner request, 4 December 2026). */
    val newLog: () -> com.jagdeep.shared.diagnostics.RunLog = { com.jagdeep.shared.diagnostics.NoRunLog },
)

internal expect fun createRunLogServices(): RunLogServices
