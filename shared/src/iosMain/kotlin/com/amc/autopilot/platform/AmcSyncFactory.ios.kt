package com.amc.autopilot.platform

import com.amc.autopilot.network.AmcCredentials
import com.amc.autopilot.network.AmcKeptAccounts
import com.amc.autopilot.network.KtorAmcApi
import com.amc.autopilot.network.NoAmcQaStore
import com.amc.home.domain.CourseAnswerBankStore
import com.amc.home.domain.amc.AMC_CHECK_EVERY_MILLIS
import com.amc.home.domain.amc.AmcSyncEngine
import com.amc.home.domain.amc.SmyProgressSource
import com.amc.persistence.preferences.KeychainSecurePreferencesStore
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.NoAmcSync
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.CoroutineScope
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/**
 * The AMC sign-in on iPhone, required before the app can be used. The phone is a monitor (SMY progress and Q&A
 * review), so it syncs no Q&A ([NoAmcQaStore]), downloads nothing and sends no SMY progress ([smy] is unused).
 * The refresh tokens (the signed-in account's and any other kept account's) are kept only in the Keychain.
 */
internal actual fun createAmcSync(
    answerBanks: CourseAnswerBankStore,
    scope: CoroutineScope,
    runLogs: RunLogServices,
    smy: SmyProgressSource,
    log: (String) -> Unit,
): AmcSync {
    val url = MobileBuildInfo.AMC_URL.takeIf(KtorAmcApi::isAllowedBaseUrl) ?: return NoAmcSync
    val engine = AmcSyncEngine(
        api = KtorAmcApi(url, MobileBuildInfo.BUILD_IDENTITY, Darwin.create()),
        local = NoAmcQaStore,
        credentials = KeychainSecurePreferencesStore(
            "com.jagdeep.autopilot.amc",
            "refresh-token",
            AmcCredentials.serializer(),
        ),
        scope = scope,
        now = { (NSDate().timeIntervalSince1970 * 1_000).toLong() },
        deviceName = "AutoPilot on iPhone",
        log = log,
        machine = createMachineIdentifierSource(),
        checkEveryMillis = AMC_CHECK_EVERY_MILLIS,
        // The other accounts kept on this iPhone, also only in the Keychain.
        kept = KeychainSecurePreferencesStore(
            "com.jagdeep.autopilot.amc",
            "kept-accounts",
            AmcKeptAccounts.serializer(),
        ),
    )
    engine.start()
    return engine
}
