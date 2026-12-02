package com.jagdeep.autopilot.platform

import com.jagdeep.home.data.amc.KtorAmcApi
import com.jagdeep.home.domain.CourseAnswerBankStore
import com.jagdeep.home.domain.amc.AmcCredentials
import com.jagdeep.home.domain.amc.AmcKeptAccounts
import com.jagdeep.home.domain.amc.AMC_CHECK_EVERY_MILLIS
import com.jagdeep.home.domain.amc.AmcSyncEngine
import com.jagdeep.home.domain.amc.NoAmcQaStore
import com.jagdeep.home.domain.amc.SmyProgressSource
import com.jagdeep.persistence.preferences.AndroidKeystoreSecretBackend
import com.jagdeep.persistence.preferences.SystemSecurePreferencesStore
import com.jagdeep.shared.amc.AmcSync
import com.jagdeep.shared.amc.NoAmcSync
import io.ktor.client.engine.android.Android
import java.io.File
import kotlinx.coroutines.CoroutineScope

/**
 * The AMC sign-in on Android, required before the app can be used (as on desktop). Course routines and their Q&A
 * files are desktop only for now, so the phone syncs no Q&A ([NoAmcQaStore]), downloads nothing and sends no SMY
 * progress ([smy] is unused).
 */
internal actual fun createAmcSync(answerBanks: CourseAnswerBankStore, scope: CoroutineScope, runLogs: RunLogServices, smy: SmyProgressSource, log: (String) -> Unit): AmcSync {
    val url = MobileBuildInfo.AMC_URL.takeIf(KtorAmcApi::isAllowedBaseUrl) ?: return NoAmcSync
    // The refresh token goes only to a file sealed with a key held in the Android Keystore: never to plain preferences.
    val secret = AndroidKeystoreSecretBackend(File(AndroidPlatform.context.filesDir, "secure/amc-refresh-token.bin"), "autopilot_amc")
    // The other accounts kept on this phone, sealed the same way under their own key.
    val keptSecret = AndroidKeystoreSecretBackend(File(AndroidPlatform.context.filesDir, "secure/amc-kept-accounts.bin"), "autopilot_amc_kept")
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
