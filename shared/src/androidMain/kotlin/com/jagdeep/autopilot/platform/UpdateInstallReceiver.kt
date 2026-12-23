package com.jagdeep.autopilot.platform

// Shipped component name: this class stays in the old `com.jagdeep.autopilot.platform` package on purpose. Its fully
// qualified name is stored on people's phones (enabled accessibility service, scheduled jobs, pending intents) and in
// the manifest, so renaming the code package must not rename it. `./dev check` pins the names (check_android_components.py).

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/** Android's installer reports here: it shows its confirmation, or says why the update failed. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.TIRAMISU
                ) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { context.startActivity(it) } }
            }

            PackageInstaller.STATUS_SUCCESS -> Unit

            PackageInstaller.STATUS_FAILURE_ABORTED -> lastProblem = "The update was cancelled."

            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                lastProblem = "Android refused the update: it isn't signed like the installed app."

            PackageInstaller.STATUS_FAILURE_STORAGE ->
                lastProblem =
                    "There isn't enough space on this phone for the update."

            else -> lastProblem = "Android couldn't install the update (status $status)."
        }
    }

    companion object {
        /** The last failure, shown in Settings → About the next time it is read. */
        @Volatile internal var lastProblem: String? = null
    }
}
