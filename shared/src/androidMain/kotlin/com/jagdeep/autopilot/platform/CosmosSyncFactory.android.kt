package com.jagdeep.autopilot.platform

import com.jagdeep.home.data.cosmos.KtorCosmosApi
import com.jagdeep.home.domain.CourseAnswerBankStore
import com.jagdeep.home.domain.cosmos.CosmosCredentials
import com.jagdeep.home.domain.cosmos.CosmosKeptAccounts
import com.jagdeep.home.domain.cosmos.COSMOS_CHECK_EVERY_MILLIS
import com.jagdeep.home.domain.cosmos.CosmosSyncEngine
import com.jagdeep.home.domain.cosmos.NoCosmosQaStore
import com.jagdeep.home.domain.cosmos.SmyProgressSource
import com.jagdeep.persistence.preferences.AndroidKeystoreSecretBackend
import com.jagdeep.persistence.preferences.SystemSecurePreferencesStore
import com.jagdeep.shared.cosmos.CosmosSync
import com.jagdeep.shared.cosmos.NoCosmosSync
import io.ktor.client.engine.android.Android
import java.io.File
import kotlinx.coroutines.CoroutineScope

/**
 * The Cosmos sign-in on Android, required before the app can be used (as on desktop). Course routines and their Q&A
 * files are desktop only for now, so the phone syncs no Q&A ([NoCosmosQaStore]), downloads nothing and sends no SMY
 * progress ([smy] is unused).
 */
internal actual fun createCosmosSync(answerBanks: CourseAnswerBankStore, scope: CoroutineScope, runLogs: RunLogServices, smy: SmyProgressSource, log: (String) -> Unit): CosmosSync {
    val url = MobileBuildInfo.COSMOS_URL.takeIf(KtorCosmosApi::isAllowedBaseUrl) ?: return NoCosmosSync
    // The refresh token goes only to a file sealed with a key held in the Android Keystore: never to plain preferences.
    val secret = AndroidKeystoreSecretBackend(File(AndroidPlatform.context.filesDir, "secure/cosmos-refresh-token.bin"), "autopilot_cosmos")
    // The other accounts kept on this phone, sealed the same way under their own key.
    val keptSecret = AndroidKeystoreSecretBackend(File(AndroidPlatform.context.filesDir, "secure/cosmos-kept-accounts.bin"), "autopilot_cosmos_kept")
    val engine = CosmosSyncEngine(
        api = KtorCosmosApi(url, MobileBuildInfo.BUILD_IDENTITY, Android.create()),
        local = NoCosmosQaStore,
        credentials = SystemSecurePreferencesStore(secret, CosmosCredentials.serializer()),
        scope = scope,
        now = System::currentTimeMillis,
        deviceName = "AutoPilot on Android",
        log = log,
        machine = createMachineIdentifierSource(),
        // Learns within 15 minutes that Cosmos ended the session, and brings the sign-in screen back.
        checkEveryMillis = COSMOS_CHECK_EVERY_MILLIS,
        kept = SystemSecurePreferencesStore(keptSecret, CosmosKeptAccounts.serializer()),
    )
    engine.start()
    return engine
}
