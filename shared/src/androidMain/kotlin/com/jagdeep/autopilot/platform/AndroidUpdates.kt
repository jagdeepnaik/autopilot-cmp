package com.jagdeep.autopilot.platform

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.jagdeep.shared.update.InstallStart
import com.jagdeep.shared.update.UpdatePlatform
import com.jagdeep.shared.update.UpdateSink
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android's in-app update (02_DIAGNOSTICS_AND_DOWNLOADS_API.md, "In-app update"): the APK in the app's own
 * `files/updates`, handed to Android's installer, which asks "Update AutoPilot?" every time. The first time, Android
 * asks to allow installs from AutoPilot. Android checks that the APK is signed with the installed app's key.
 */
internal class AndroidUpdatePlatform(private val context: Context) : UpdatePlatform {
    override val name = "android"
    private val folder get() = File(context.filesDir, "updates")

    override fun open(fileName: String): UpdateSink {
        folder.mkdirs()
        folder.listFiles()?.filter { it.isFile && it.name != fileName }?.forEach { it.delete() }
        return ApkSink(File(folder, fileName))
    }

    override fun has(fileName: String, bytes: Long, sha256: String): Boolean {
        val file = File(folder, fileName)
        if (!file.isFile || file.length() != bytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        return runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            }
            digest.digest().joinToString("") { "%02x".format(it) } == sha256
        }.getOrDefault(false)
    }

    override suspend fun install(fileName: String): InstallStart = withContext(Dispatchers.IO) {
        val file = File(folder, fileName).takeIf { it.isFile } ?: return@withContext InstallStart.Problem("The downloaded update is missing. Download it again.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { (AndroidPlatform.activity ?: context).startActivity(settings) }
            return@withContext InstallStart.Problem("Allow AutoPilot to install apps in the settings that opened, then tap Install again.")
        }
        try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("autopilot.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, UpdateInstallReceiver::class.java).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
            }
            InstallStart.HandedOver
        } catch (_: Exception) {
            InstallStart.Problem("Android couldn't start the installer. Download the update from AMC instead.")
        }
    }

    override fun takeLastProblem(): String? = UpdateInstallReceiver.lastProblem.also { UpdateInstallReceiver.lastProblem = null }

    private class ApkSink(private val file: File) : UpdateSink {
        private val out = FileOutputStream(file)
        private val digest = MessageDigest.getInstance("SHA-256")
        override fun write(bytes: ByteArray, count: Int) { out.write(bytes, 0, count); digest.update(bytes, 0, count) }
        override fun finish(): String { out.fd.sync(); out.close(); return digest.digest().joinToString("") { "%02x".format(it) } }
        override fun abort() { runCatching { out.close() }; file.delete() }
    }
}

/** Android's installer reports here: it shows its confirmation, or says why the update failed. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { context.startActivity(it) } }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> lastProblem = "The update was cancelled."
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                lastProblem = "Android refused the update: it isn't signed like the installed app."
            PackageInstaller.STATUS_FAILURE_STORAGE -> lastProblem = "There isn't enough space on this phone for the update."
            else -> lastProblem = "Android couldn't install the update (status $status)."
        }
    }

    companion object {
        /** The last failure, shown in Settings → About the next time it is read. */
        @Volatile internal var lastProblem: String? = null
    }
}
