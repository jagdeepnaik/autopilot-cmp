package com.jagdeep.autopilot.platform

import com.jagdeep.home.data.amc.KtorAmcApi
import com.jagdeep.home.domain.NoCourseAnswerBankStore
import com.jagdeep.shared.amc.NoAmcSync
import kotlin.test.Test
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

class AmcSyncFactoryTest {
    @Test fun given_the_build_config_then_the_amc_address_is_https_and_set_once() {
        val url = amcBaseUrl()!!
        assertTrue(KtorAmcApi.isAllowedBaseUrl(url), url)
    }

    @Test fun given_no_routine_q_and_a_files_then_sync_is_not_offered() {
        assertSame(NoAmcSync, createAmcSync(NoCourseAnswerBankStore, CoroutineScope(Dispatchers.Unconfined), RunLogServices(com.jagdeep.shared.diagnostics.NoRunLog, com.jagdeep.shared.diagnostics.NoRunLogFiles, com.jagdeep.home.domain.amc.NoRunLogOutbox, kotlinx.coroutines.flow.emptyFlow())) {})
    }
}
