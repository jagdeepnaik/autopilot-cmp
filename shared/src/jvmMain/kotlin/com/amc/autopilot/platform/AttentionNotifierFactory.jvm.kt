package com.amc.autopilot.platform

import com.amc.common.config.AppConfig
import com.amc.home.domain.AttentionNotifier
import com.amc.logger.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.awt.SystemTray
import java.awt.TrayIcon
import javax.imageio.ImageIO

internal actual fun createAttentionNotifier(): AttentionNotifier = DesktopAttention

/**
 * Desktop notifications for a routine that needs the person (owner request, 4 December 2026).
 * - macOS: Notification Centre as AutoPilot itself ([MacNotifications]); `osascript` only outside the installed app.
 * - Windows: a toast from AutoPilot's tray icon, added on the first notification; clicking it brings AutoPilot forward.
 * - Linux: `notify-send` when present, otherwise the tray icon.
 * A failure is logged and never stops the routine; the sound and the in-app status still show.
 */
object DesktopAttention : AttentionNotifier {
    private val os = System.getProperty("os.name").orEmpty().lowercase()
    private val mutableClicks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The person clicked a notification: the window should come to the front. */
    val clicks: SharedFlow<Unit> = mutableClicks

    private val trayIcon: TrayIcon? by lazy { createTrayIcon() }

    override fun notify(title: String, message: String) {
        // AutoPilot in front: the person sees it already, so no system notice (owner report, 5 December 2026: a
        // "Script Editor" notice popped up as a routine started, because macOS shows osascript's notices as Script
        // Editor's). The sound and the status in the window still show.
        if (appInFront()) return
        val shown = when {
            // AutoPilot's own notice; osascript (shown as Script Editor's) only when that isn't possible.
            os.contains("mac") -> MacNotifications.post("${AppConfig.APP_NAME} · $title", message) ||
                run(
                    listOf(
                        "osascript",
                        "-e",
                        "display notification ${appleText(
                            message,
                        )} with title ${appleText(
                            AppConfig.APP_NAME,
                        )} subtitle ${appleText(title)} sound name \"Glass\"",
                    ),
                )

            os.contains("linux") &&
                run(listOf("notify-send", "-a", AppConfig.APP_NAME, "-u", "critical", title, message)) -> true

            else -> trayIcon?.let {
                it.displayMessage(title, message, TrayIcon.MessageType.WARNING)
                true
            } ?: false
        }
        if (!shown) Log.w("No system notification shown: $title", TAG)
    }

    private fun appInFront(): Boolean = runCatching {
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow != null
    }.getOrDefault(false)

    private fun run(command: List<String>): Boolean = try {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        process.inputStream.close()
        process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && process.exitValue() == 0
    } catch (_: Exception) {
        false
    }

    /** An AppleScript string literal; text is shortened so a long question still fits a notification. */
    private fun appleText(text: String) = "\"" + text.take(400).replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun createTrayIcon(): TrayIcon? = try {
        if (!SystemTray.isSupported()) {
            null
        } else {
            val image = DesktopAttention::class.java.getResourceAsStream("/autopilot-icon.png")?.use(ImageIO::read)
                ?: java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            TrayIcon(image, AppConfig.APP_NAME).also { icon ->
                icon.isImageAutoSize = true
                icon.addActionListener { mutableClicks.tryEmit(Unit) }
                SystemTray.getSystemTray().add(icon)
            }
        }
    } catch (e: Exception) {
        Log.w("Tray icon unavailable: ${e.message}", TAG)
        null
    }

    private const val TAG = "DesktopAttention"
}
