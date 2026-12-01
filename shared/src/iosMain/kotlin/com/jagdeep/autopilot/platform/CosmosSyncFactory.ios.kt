package com.jagdeep.autopilot.platform

import com.jagdeep.home.data.cosmos.KtorCosmosApi
import com.jagdeep.home.domain.CourseAnswerBankStore
import com.jagdeep.home.domain.cosmos.COSMOS_CHECK_EVERY_MILLIS
import com.jagdeep.home.domain.cosmos.CosmosCredentials
import com.jagdeep.home.domain.cosmos.CosmosKeptAccounts
import com.jagdeep.home.domain.cosmos.CosmosSyncEngine
import com.jagdeep.home.domain.cosmos.NoCosmosQaStore
import com.jagdeep.home.domain.cosmos.SmyProgressSource
import com.jagdeep.persistence.preferences.KeychainSecurePreferencesStore
import com.jagdeep.shared.cosmos.CosmosSync
import com.jagdeep.shared.cosmos.NoCosmosSync
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.CoroutineScope
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/**
 * The Cosmos sign-in on iPhone, required before the app can be used. The phone is a monitor (SMY progress and Q&A
 * review), so it syncs no Q&A ([NoCosmosQaStore]), downloads nothing and sends no SMY progress ([smy] is unused).
 * The refresh tokens (the signed-in account's and any other kept account's) are kept only in the Keychain.
 */
internal actual fun createCosmosSync(answerBanks: CourseAnswerBankStore, scope: CoroutineScope, runLogs: RunLogServices, smy: SmyProgressSource, log: (String) -> Unit): CosmosSync {
    val url = MobileBuildInfo.COSMOS_URL.takeIf(KtorCosmosApi::isAllowedBaseUrl) ?: return NoCosmosSync
    val engine = CosmosSyncEngine(
        api = KtorCosmosApi(url, MobileBuildInfo.BUILD_IDENTITY, Darwin.create()),
        local = NoCosmosQaStore,
        credentials = KeychainSecurePreferencesStore("com.jagdeep.autopilot.cosmos", "refresh-token", CosmosCredentials.serializer()),
        scope = scope,
        now = { (NSDate().timeIntervalSince1970 * 1_000).toLong() },
        deviceName = "AutoPilot on iPhone",
        log = log,
        machine = createMachineIdentifierSource(),
        checkEveryMillis = COSMOS_CHECK_EVERY_MILLIS,
        // The other accounts kept on this iPhone, also only in the Keychain.
        kept = KeychainSecurePreferencesStore("com.jagdeep.autopilot.cosmos", "kept-accounts", CosmosKeptAccounts.serializer()),
    )
    engine.start()
    return engine
}
