package com.amc.autopilot.platform

import com.amc.autopilot.network.AmcCredentials
import com.amc.autopilot.network.AmcKeptAccounts
import com.amc.autopilot.network.KtorAmcApi
import com.amc.autopilot.network.NoAmcQaStore
import com.amc.home.domain.CourseAnswerBankStore
import com.amc.home.domain.amc.AMC_CHECK_EVERY_MILLIS
import com.amc.home.domain.amc.AmcSyncEngine
import com.amc.home.domain.amc.SmyProgressSource
import com.amc.persistence.preferences.AndroidKeystoreSecretBackend
import com.amc.persistence.preferences.SystemSecurePreferencesStore
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.NoAmcSync
import io.ktor.client.engine.android.Android
import kotlinx.coroutines.CoroutineScope
import java.io.File

/**
 * The AMC sign-in on Android, required before the app can be used (as on desktop). Course routines and their Q&A
 * files are desktop only for now, so the phone syncs no Q&A ([NoAmcQaStore]), downloads nothing and sends no SMY
 * progress ([smy] is unused).
 */
internal actual fun createAmcSync(
    answerBanks: CourseAnswerBankStore,
    scope: CoroutineScope,
    runLogs: RunLogServices,
    smy: SmyProgressSource,
    log: (String) -> Unit,
): AmcSync {
    val url = MobileBuildInfo.AMC_URL.takeIf(KtorAmcApi::isAllowedBaseUrl) ?: return NoAmcSync
    // The refresh token goes only to a file sealed with a key held in the Android Keystore: never to plain preferences.
    val secret =
        AndroidKeystoreSecretBackend(
            File(AndroidPlatform.context.filesDir, "secure/amc-refresh-token.bin"),
            "autopilot_amc",
        )
    // The other accounts kept on this phone, sealed the same way under their own key.
    val keptSecret =
        AndroidKeystoreSecretBackend(
            File(AndroidPlatform.context.filesDir, "secure/amc-kept-accounts.bin"),
            "autopilot_amc_kept",
        )
    val engine = AmcSyncEngine(
        api = KtorAmcApi(url, MobileBuildInfo.BUILD_IDENTITY, Android.create()),
        local = NoAmcQaStore,
        credentials = SystemSecurePreferencesStore(secret, AmcCredentials.serializer()),
        scope = scope,
        now = System::currentTimeMillis,
        deviceName = "AutoPilot on Android",
        log = log,
        machine = createMachineIdentifierSource(),
        // Learns within 15 minutes that AMC ended the session, and brings the sign-in screen back.
        checkEveryMillis = AMC_CHECK_EVERY_MILLIS,
        kept = SystemSecurePreferencesStore(keptSecret, AmcKeptAccounts.serializer()),
    )
    engine.start()
    return engine
}
