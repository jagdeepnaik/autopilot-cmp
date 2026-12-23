package com.amc.autopilot.platform

import com.amc.autopilot.data.FileRunLog
import com.amc.autopilot.data.FileRunLogOutbox
import com.amc.home.domain.amc.NoRunLogOutbox
import com.amc.logger.Log
import com.amc.shared.diagnostics.NoRunLog
import com.amc.shared.diagnostics.NoRunLogFiles
import com.amc.shared.diagnostics.RunLogFiles
import com.amc.shared.diagnostics.RunLogSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import java.awt.Desktop

internal actual fun createRunLogServices(): RunLogServices {
    // Without a writable folder the app still runs; it just keeps no run logs.
    val folder = runCatching { desktopDataPaths.runLogs() }.getOrNull()
        ?: return RunLogServices(NoRunLog, NoRunLogFiles, NoRunLogOutbox, emptyFlow())
    // 30-day local retention, at start-up and off the start-up path.
    Thread({
        runCatching { FileRunLog.prune(folder, System.currentTimeMillis()) }
            .onSuccess { if (it > 0) Log.i("Removed $it old run-log folder(s)", "RunLog") }
    }, "run-log-retention").apply { isDaemon = true }.start()
    val home = System.getProperty("user.home").orEmpty()
    val user = System.getProperty("user.name").orEmpty()
    val finished = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 16)
    val writers = java.util.concurrent.CopyOnWriteArrayList<FileRunLog>()
    fun newWriter() = FileRunLog(
        folder,
        appBuildIdentity,
        FileRunLog.osDescription(),
        RunLogSanitizer(listOf(home, user)),
        alsoFinished = finished,
    ).also(writers::add)
    val writer = newWriter()
    val files = object : RunLogFiles {
        override val isAvailable = true
        override suspend fun openFolder(): String? = withContext(Dispatchers.IO) {
            folder.mkdirs()
            if (runCatching { Desktop.getDesktop().open(folder) }.isSuccess) {
                null
            } else {
                "Couldn't open the logs folder. It's the logs/runs folder inside .autopilot in your home folder."
            }
        }
    }
    // No log still being written is offered for upload, whichever run writes it.
    return RunLogServices(
        writer,
        files,
        FileRunLogOutbox(folder) { writers.map { it.activeRunId }.toSet() },
        finished,
        { writers.forEach(FileRunLog::close) },
        ::newWriter,
    )
}
