package com.amc.autopilot.platform

import com.amc.autopilot.network.KtorAmcApi
import com.amc.home.domain.NoCourseAnswerBankStore
import com.amc.shared.amc.NoAmcSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AmcSyncFactoryTest {
    @Test fun given_the_build_config_then_the_amc_address_is_https_and_set_once() {
        val url = amcBaseUrl()!!
        assertTrue(KtorAmcApi.isAllowedBaseUrl(url), url)
    }

    @Test fun given_no_routine_q_and_a_files_then_sync_is_not_offered() {
        assertSame(
            NoAmcSync,
            createAmcSync(
                NoCourseAnswerBankStore,
                CoroutineScope(Dispatchers.Unconfined),
                RunLogServices(
                    com.amc.shared.diagnostics.NoRunLog,
                    com.amc.shared.diagnostics.NoRunLogFiles,
                    com.amc.home.domain.amc.NoRunLogOutbox,
                    kotlinx.coroutines.flow.emptyFlow(),
                ),
            ) {
            },
        )
    }
}
