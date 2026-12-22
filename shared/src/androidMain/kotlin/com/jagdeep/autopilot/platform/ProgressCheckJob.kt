package com.jagdeep.autopilot.platform

// Shipped component name: this class stays in the old `com.jagdeep.autopilot.platform` package on purpose. Its fully
// qualified name is stored on people's phones (enabled accessibility service, scheduled jobs, pending intents) and in
// the manifest, so renaming the code package must not rename it. `./dev check` pins the names (check_android_components.py).

import android.app.job.JobParameters
import android.app.job.JobService
import com.amc.autopilot.di.AppServices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The phone's background check: the app's own services, so one AMC session is used, whether or not a screen is open. */
class ProgressCheckJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            runCatching { AppServices.get().progressAlerts?.checkInBackground() }
            jobFinished(params, false)
        }
        return true
    }

    /** The system stopped it (for example the network went): the next period checks again. */
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }
}
