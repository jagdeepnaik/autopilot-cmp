package com.amc.autopilot.notifications

import com.amc.autopilot.platform.LiveNotifier
import com.amc.monitor.live.domain.LiveMonitor
import com.amc.monitor.live.domain.summary
import com.amc.persistence.preferences.PreferencesStore
import com.amc.shared.amc.AmcSync
import com.amc.shared.notifications.BackgroundMonitoring
import com.amc.shared.notifications.BackgroundMonitoringState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Rings for each waiting question until it is answered or gone, and keeps the connection while the app isn't on screen
 * when the person turned that on. Signing out stops it; the choice itself stays for the next sign-in.
 *
 * Monitoring starts the first time the Live tab is shown after the app opens, not at start. Closing its notification
 * stops it, and it doesn't start again until the app is opened anew or the switch is turned on again (owner request,
 * 7 December 2026).
 */
internal class LiveAlerts(
    private val amc: AmcSync,
    private val monitor: LiveMonitor,
    private val notifier: LiveNotifier,
    private val store: PreferencesStore<String>,
    private val scope: CoroutineScope,
    private val requestPermission: () -> Unit,
) : BackgroundMonitoring {
    private val mutableState = MutableStateFlow(BackgroundMonitoringState(offered = notifier.canRunInBackground))
    override val state = mutableState.asStateFlow()
    private val liveOpened = MutableStateFlow(false)
    private val closed = MutableStateFlow(false)

    fun start() {
        monitor.start()
        scope.launch {
            val enabled = notifier.canRunInBackground && runCatching { store.data.first() }.getOrNull() == ON
            mutableState.update { it.copy(enabled = enabled, batteryRestricted = notifier.batteryRestricted()) }
            launch {
                notifier.onScreen.collect { shown ->
                    monitor.setOnScreen(shown)
                    if (shown) mutableState.update { it.copy(batteryRestricted = notifier.batteryRestricted()) }
                }
            }
            val signedIn = amc.state.map { state -> state.account?.let { !it.isAdmin } == true }.distinctUntilChanged()
            launch {
                // Coming on screen tries again when the phone refused to start it in the background.
                combine(
                    signedIn,
                    state.map {
                        it.enabled
                    }.distinctUntilChanged(),
                    liveOpened,
                    closed,
                    notifier.onScreen,
                ) {
                        account,
                        wanted,
                        opened,
                        closedNow,
                        _,
                    ->
                    account && wanted && opened && !closedNow
                }.collect(::run)
            }
            launch {
                val before = notifier.closes.value
                notifier.closes.collect { count -> if (count != before) closed.value = true }
            }
            launch {
                monitor.state.map {
                    it.summary() to it.sessions.any { session -> session.inAssessment }
                }.distinctUntilChanged()
                    .collect { (text, running) -> if (monitorRunning) notifier.showStatus(text, running) }
            }
            launch {
                combine(monitor.state, notifier.onScreen) { state, shown ->
                    shown && state.connected && state.sessions.any { !it.ended && it.computerConnected }
                }.distinctUntilChanged().collect(notifier::keepScreenOn)
            }
            launch { ring() }
            launch { alertRuns() }
        }
    }

    private var monitorRunning = false

    private fun run(wanted: Boolean) {
        val running = notifier.setRunning(wanted, monitor.state.value.summary()) && wanted
        monitorRunning = running
        monitor.setBackground(running)
        mutableState.update {
            it.copy(
                problem = if (wanted &&
                    !running
                ) {
                    "The phone didn't let AutoPilot keep running. Open the app and try again."
                } else {
                    null
                },
            )
        }
        if (!wanted) notifier.clearAsks()
    }

    /** Every waiting question, again every [RING_EVERY_MILLIS]. */
    private suspend fun ring() {
        var shown = emptySet<String>()
        monitor.state.map { state ->
            state.asking.map {
                it to
                    state.sessions.firstOrNull { session -> session.id == it.sessionId }?.profileName.orEmpty()
            }
        }
            .distinctUntilChanged()
            .collectLatest { waiting ->
                (shown - waiting.map { it.first.id }.toSet()).forEach(notifier::answered)
                shown = waiting.map { it.first.id }.toSet()
                while (waiting.isNotEmpty()) {
                    waiting.forEach { (question, person) -> notifier.ask(question, person) }
                    delay(RING_EVERY_MILLIS)
                }
            }
    }

    /** Each run that comes to need the person, stops or fails is shown once per phase (owner request, 4 December 2026). */
    private suspend fun alertRuns() {
        val shown = mutableSetOf<String>()
        monitor.state.map { state -> state.runs.filter { it.needsAttention } }.distinctUntilChanged().collect { runs ->
            for (run in runs) {
                if (!shown.add("${run.id}:${run.phase}")) continue
                val who = listOf(run.profileName, run.browser.orEmpty(), run.computer).filter {
                    it.isNotBlank()
                }.joinToString(" · ")
                val title = when (run.phase) {
                    "stalled" -> "A routine stopped moving"
                    "failed" -> "Assessment not cleared"
                    else -> "A routine needs you"
                }
                notifier.runAlert(
                    run.id,
                    title,
                    listOf(who, run.module, run.detail).filter {
                        it.isNotBlank()
                    }.joinToString("\n"),
                )
            }
        }
    }

    override fun setEnabled(enabled: Boolean) {
        if (!notifier.canRunInBackground) return
        mutableState.update { it.copy(enabled = enabled, batteryRestricted = notifier.batteryRestricted()) }
        if (enabled) closed.value = false
        scope.launch { store.save(if (enabled) ON else "") }
        if (enabled) requestPermission()
    }

    override fun liveShown() {
        liveOpened.value = true
    }

    override fun openBatterySettings() = notifier.openBatterySettings()

    internal companion object {
        const val RING_EVERY_MILLIS = 30_000L
        const val ON = "on"
    }
}
