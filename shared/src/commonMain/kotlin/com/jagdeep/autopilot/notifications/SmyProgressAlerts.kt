package com.jagdeep.autopilot.notifications

import com.jagdeep.autopilot.platform.ProgressNotifier
import com.jagdeep.monitor.kit.AppResult
import com.jagdeep.monitor.smy.domain.SeenProgress
import com.jagdeep.monitor.smy.domain.SmyProfile
import com.jagdeep.monitor.smy.domain.SmyRepository
import com.jagdeep.monitor.smy.domain.SmySort
import com.jagdeep.monitor.smy.domain.SmyStatus
import com.jagdeep.monitor.smy.domain.progressNotices
import com.jagdeep.monitor.smy.domain.seen
import com.jagdeep.persistence.preferences.PreferencesStore
import com.jagdeep.shared.amc.AmcSync
import com.jagdeep.shared.notifications.ProgressAlerts
import com.jagdeep.shared.notifications.ProgressAlertsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the phone keeps: the setting, and per account the figures last seen of each profile (no names, no answers). */
@Serializable
internal data class ProgressAlertsDocument(
    val enabled: Boolean = true,
    /** The phone's permission prompt was shown once at sign-in; after that only the setting asks. */
    val asked: Boolean = false,
    val seen: Map<String, Map<String, SeenProgress>> = emptyMap(),
)

/**
 * Checks SMY progress on AMC and notifies the important points. Runs every [CHECK_EVERY_MILLIS] while the app is
 * alive and from the phone's background checks. Only AutoPilot users and reviewers have it: the admin isn't shown the
 * monitor on a phone. A failed check changes nothing, so the next one still finds what was missed.
 */
internal class SmyProgressAlerts(
    private val amc: AmcSync,
    private val smy: SmyRepository,
    private val store: PreferencesStore<String>,
    private val notifier: ProgressNotifier,
    private val scope: CoroutineScope,
) : ProgressAlerts {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableState = MutableStateFlow(ProgressAlertsState(available = true))
    override val state = mutableState.asStateFlow()

    fun start() {
        notifier.watchPermission(::refreshPermission)
        scope.launch {
            val enabled = read().enabled
            mutableState.update { it.copy(enabled = enabled) }
            refreshPermission()
            notifier.setBackgroundChecks(enabled)
            // Each account is looked at as soon as it signs in; its first look is silent.
            launch {
                var shown: String? = null
                amc.state.map { it.account?.id }.distinctUntilChanged().collect { account ->
                    // Another account's notices go; a restart of the app leaves them.
                    if (shown != null && shown != account) notifier.clear()
                    shown = account ?: shown
                    if (account != null) check()
                }
            }
            while (true) {
                delay(CHECK_EVERY_MILLIS)
                check()
            }
        }
    }

    override fun setEnabled(enabled: Boolean) {
        mutableState.update { it.copy(enabled = enabled) }
        scope.launch {
            mutex.withLock {
                // Turned off: forget the figures, so turning it on again starts silently from that moment.
                write(read().copy(enabled = enabled).let { if (enabled) it else it.copy(seen = emptyMap()) })
            }
            notifier.setBackgroundChecks(enabled)
            if (!enabled) notifier.clear() else check()
        }
        if (enabled) requestPermission()
    }

    /** Asks for the phone's permission the first time the monitor is shown, once. */
    fun askOnce() {
        scope.launch {
            val ask = mutex.withLock {
                val document = read()
                if (!document.enabled || document.asked) false else { write(document.copy(asked = true)); true }
            }
            if (ask) requestPermission()
        }
    }

    override fun requestPermission() = notifier.requestPermission { refreshPermission() }

    override fun refreshPermission() {
        scope.launch { notifier.allowed().let { allowed -> mutableState.update { it.copy(allowed = allowed) } } }
    }

    /** A check from the phone's background work, where the saved sign-in may still be loading. */
    suspend fun checkInBackground() {
        withTimeoutOrNull(RESTORE_WAIT_MILLIS) { amc.state.first { it.restored && it.account != null } } ?: return
        check()
    }

    suspend fun check() = mutex.withLock {
        val document = read()
        if (!document.enabled) return@withLock
        val account = amc.state.value.account?.takeIf { !it.isAdmin }?.id ?: return@withLock
        val profiles = profiles() ?: return@withLock
        // Signed out or switched while it loaded: these figures belong to another account.
        if (amc.state.value.account?.id != account) return@withLock
        progressNotices(document.seen[account], profiles).forEach(notifier::show)
        write(document.copy(seen = document.seen + (account to profiles.associate { it.id to it.seen() })))
    }

    /** Every profile the account may see; null when any page couldn't be read. */
    private suspend fun profiles(): List<SmyProfile>? {
        val all = mutableListOf<SmyProfile>()
        for (page in 1..MAX_PAGES) {
            val result = smy.profiles(null, SmyStatus.All, SmySort.Name, null, page)
            val items = (result as? AppResult.Success)?.value?.profiles ?: return null
            all += items.items
            if (items.items.isEmpty() || all.size >= items.info.total) return all.distinctBy { it.id }
        }
        return all.distinctBy { it.id }
    }

    private suspend fun read(): ProgressAlertsDocument =
        runCatching { store.data.first().takeIf(String::isNotBlank)?.let { json.decodeFromString(ProgressAlertsDocument.serializer(), it) } }
            .getOrNull() ?: ProgressAlertsDocument()

    private suspend fun write(document: ProgressAlertsDocument) = store.save(json.encodeToString(ProgressAlertsDocument.serializer(), document))

    internal companion object {
        const val CHECK_EVERY_MILLIS = 5 * 60_000L
        const val RESTORE_WAIT_MILLIS = 20_000L
        const val MAX_PAGES = 50
    }
}
