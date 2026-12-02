package com.jagdeep.autopilot.platform

import com.jagdeep.home.data.SqliteCourseAnswerBanks
import com.jagdeep.home.data.amc.FileSmyProgressSentStore
import com.jagdeep.home.data.amc.KtorAmcApi
import com.jagdeep.home.data.amc.SqliteAmcQaStore
import com.jagdeep.home.domain.CourseAnswerBankStore
import com.jagdeep.home.domain.amc.AmcCredentials
import com.jagdeep.home.domain.amc.AMC_CHECK_EVERY_MILLIS
import com.jagdeep.home.domain.amc.AmcSyncEngine
import com.jagdeep.home.domain.amc.RepositorySmyProgressOutbox
import com.jagdeep.home.domain.amc.SmyProgressSource
import com.jagdeep.persistence.preferences.SystemSecurePreferencesStore
import com.jagdeep.persistence.preferences.systemSecretBackend
import com.jagdeep.shared.amc.AmcSync
import com.jagdeep.shared.amc.AmcSyncState
import com.jagdeep.shared.amc.NoAmcSync
import io.ktor.client.engine.cio.CIO
import java.io.File
import java.util.Properties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Overrides the built-in AMC address for one run, for example a local test server. */
internal const val AMC_URL_PROPERTY = "autopilot.amcUrl"

/** The AMC address: the build's `amcUrl` (version catalog, or -PamcUrl), unless overridden. */
internal fun amcBaseUrl(): String? =
    System.getProperty(AMC_URL_PROPERTY)?.takeIf { it.isNotBlank() }
        ?: object {}.javaClass.getResourceAsStream("/amc/amc.properties")?.use { stream ->
            Properties().apply { load(stream) }.getProperty("url")
        }?.takeIf { it.isNotBlank() }

internal actual fun createAmcSync(answerBanks: CourseAnswerBankStore, scope: CoroutineScope, runLogs: RunLogServices, smy: SmyProgressSource, log: (String) -> Unit): AmcSync {
    val files = answerBanks as? SqliteCourseAnswerBanks ?: return NoAmcSync
    val url = amcBaseUrl()?.takeIf(KtorAmcApi::isAllowedBaseUrl) ?: return NoAmcSync
    // The refresh token goes only to the Keychain, DPAPI or the Secret Service: never to a plain file.
    val backend = systemSecretBackend("AutoPilot AMC", "refresh-token", File(desktopDataPaths.root, "secure"))
        ?: return UnavailableAmcSync
    val engine = AmcSyncEngine(
        api = KtorAmcApi(url, appBuildIdentity, CIO.create()),
        local = SqliteAmcQaStore(files),
        credentials = SystemSecurePreferencesStore(backend, AmcCredentials.serializer()),
        scope = scope,
        now = System::currentTimeMillis,
        deviceName = "AutoPilot on ${desktopName()}",
        log = log,
        runLogs = runLogs.outbox,
        machine = createMachineIdentifierSource(),
        // Each SMY profile's progress summary, sent after a sync when it changed (08_SMY_PROGRESS_API.md).
        smyProgress = RepositorySmyProgressOutbox(
            smy.repository,
            smy.certificates,
            FileSmyProgressSentStore(desktopDataPaths.file("settings", "smy-progress-sent-amc.json")),
        ),
        // Learns within 15 minutes that AMC ended the session, and brings the sign-in screen back.
        checkEveryMillis = AMC_CHECK_EVERY_MILLIS,
    )
    scope.launch { files.reviewedSaves.collect { engine.answersChanged() } }
    // A finished SMY progress check is sent shortly after (when signed in).
    scope.launch { smy.saved.collect { engine.smyProgressChanged() } }
    // Each finished run is uploaded shortly after it ends (when signed in).
    scope.launch { runLogs.finished.collect { engine.uploadRunLogs() } }
    engine.start()
    return engine
}

/** The operating system, not the computer's name: the device label is shown to the account holder. */
private fun desktopName(): String {
    val os = System.getProperty("os.name").orEmpty()
    return when {
        os.startsWith("Mac", ignoreCase = true) -> "macOS"
        os.startsWith("Windows", ignoreCase = true) -> "Windows"
        os.contains("Linux", ignoreCase = true) -> "Linux"
        else -> "desktop"
    }
}

/**
 * Desktop without platform secure storage: the sign-in can't be kept safely, so the sign-in screen says what to
 * install and the app can't be used until then (sign-in is required), rather than storing tokens unsafely.
 */
private object UnavailableAmcSync : AmcSync by NoAmcSync {
    override val state: StateFlow<AmcSyncState> =
        MutableStateFlow(AmcSyncState(available = false, signInRequired = true, restored = true))
}
