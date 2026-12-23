package com.amc.autopilot.desktop
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.amc.autopilot.App
import com.amc.autopilot.di.AppServices
import com.amc.autopilot.platform.syncBrowserExtensionInBackground
import com.amc.autopilot.presentation.shell.DesktopToolbarHeight
import com.amc.common.config.AppConfig
import com.amc.logger.Log
import com.amc.logger.initLoggerJvm
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.swing.SwingUtilities

/** Starts the desktop app: the window, its title bar and the app shell. Called by desktopApp's main(). */
fun runDesktopApp() {
    // Before any window exists: Java windows on macOS otherwise stay light, so a dark title bar's
    // name would be drawn in black. Read once, at start-up.
    System.setProperty("apple.awt.application.appearance", "system")
    initLoggerJvm()
    Log.i("-------------> Desktop App Start <-------------", "Desktop App")
    // Write the bundled Chrome extension to its folder now, not only when Settings asks for it.
    syncBrowserExtensionInBackground()

    application {
        DesktopWindow()
    }
}

@Composable
@OptIn(FlowPreview::class)
@Suppress("DEPRECATION") // JVM classpath resource used for the native desktop window icon.
private fun ApplicationScope.DesktopWindow() {
    val closeScope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val windowPreferences = remember { DesktopWindowPreferences() }
    val restoredWindow = remember(windowPreferences) { windowPreferences.restore() }
    val windowState = rememberWindowState(
        placement = restoredWindow.placement,
        position = restoredWindow.initialPosition(),
        size = restoredWindow.initialSize(),
    )

    LaunchedEffect(windowState, windowPreferences) {
        snapshotFlow { DesktopWindowSnapshot.from(windowState) }
            .distinctUntilChanged()
            .debounce(400)
            .collect(windowPreferences::save)
    }

    val close: () -> Unit = {
        if (!closing) {
            closing = true
            closeScope.launch {
                windowPreferences.save(windowState)
                try {
                    AppServices.shutdown()
                } finally {
                    exitApplication()
                }
            }
        }
    }
    // The in-app update closes the app the same way, so its helper can install the new build.
    LaunchedEffect(Unit) { com.amc.autopilot.platform.DesktopQuit.requests.collect { close() } }

    Window(
        onCloseRequest = close,
        title = AppConfig.APP_NAME,
        state = windowState,
        undecorated = DesktopTitleBar.isWindows,
        icon = painterResource("autopilot-icon.png"),
    ) {
        remember(window) { DesktopTitleBar.prepare(window) }
        // Clicking a "needs you" notification (Windows, Linux tray) brings AutoPilot forward.
        LaunchedEffect(window) {
            com.amc.autopilot.platform.DesktopAttention.clicks.collect {
                if (window.state and java.awt.Frame.ICONIFIED !=
                    0
                ) {
                    window.state = window.state and java.awt.Frame.ICONIFIED.inv()
                }
                window.toFront()
                window.requestFocus()
            }
        }
        // Once the window exists, ask macOS for the taller title bar; until then, and if it can't, the standard one.
        var tallTitleBar by remember { mutableStateOf(false) }
        LaunchedEffect(window) {
            if (DesktopTitleBar.isMac) {
                MacWindowToolbar.makeTall(AppConfig.APP_NAME) { done ->
                    SwingUtilities.invokeLater {
                        tallTitleBar =
                            done
                    }
                }
            }
        }
        // Re-applied when either the app's theme or the system's light/dark setting changes.
        val systemDark = isSystemInDarkTheme()
        var theme by remember { mutableStateOf<AppliedTheme?>(null) }
        LaunchedEffect(theme, systemDark) {
            theme?.let { DesktopTitleBar.apply(window, it.dark, it.background, it.content) }
        }
        val windowsCaption = remember(window) {
            if (DesktopTitleBar.isWindows) {
                WindowsNativeCaption(window) {
                    windowState.placement =
                        if (windowState.placement ==
                            WindowPlacement.Maximized
                        ) {
                            WindowPlacement.Floating
                        } else {
                            WindowPlacement.Maximized
                        }
                }
            } else {
                null
            }
        }
        DisposableEffect(windowsCaption) {
            windowsCaption?.install()
            onDispose { windowsCaption?.close() }
        }
        App(
            onThemeApplied = { dark, background, content -> theme = AppliedTheme(dark, background, content) },
            toolbarStartInset = DesktopTitleBar.toolbarStartInset,
            toolbarDragArea = { toolbar ->
                if (DesktopTitleBar.isMac ||
                    DesktopTitleBar.isWindows
                ) {
                    WindowDraggableArea(
                        Modifier.captionDoubleClick {
                            windowState.placement =
                                if (windowState.placement ==
                                    WindowPlacement.Maximized
                                ) {
                                    WindowPlacement.Floating
                                } else {
                                    WindowPlacement.Maximized
                                }
                        },
                    ) { toolbar() }
                } else {
                    toolbar()
                }
            },
            toolbarHeight = if (tallTitleBar ||
                DesktopTitleBar.isWindows
            ) {
                MAC_TALL_TITLE_BAR_HEIGHT
            } else {
                DesktopToolbarHeight
            },
            windowIdentity = { onHome -> if (DesktopTitleBar.isWindows) WindowsWindowIdentity(onHome) },
            toolbarBlankAreaModifier = Modifier.onGloballyPositioned {
                windowsCaption?.dragBounds = it.boundsInWindow()
            },
            windowControls = {
                if (DesktopTitleBar.isWindows) {
                    WindowsWindowControls(
                        maximized = windowState.placement == WindowPlacement.Maximized,
                        maximizeModifier = Modifier.onGloballyPositioned {
                            windowsCaption?.maximizeBounds =
                                it.boundsInWindow()
                        },
                        onMinimize = { windowState.isMinimized = true },
                        onMaximize = {
                            windowState.placement =
                                if (windowState.placement ==
                                    WindowPlacement.Maximized
                                ) {
                                    WindowPlacement.Floating
                                } else {
                                    WindowPlacement.Maximized
                                }
                        },
                        onClose = {
                            window.dispatchEvent(
                                java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING),
                            )
                        },
                    )
                }
            },
        )
    }
}

/** The colours the app's theme gave the window, for its title bar. */
private data class AppliedTheme(val dark: Boolean, val background: Color, val content: Color)

/** The height macOS gives a title bar with a compact unified toolbar. */
private val MAC_TALL_TITLE_BAR_HEIGHT = 38.dp
