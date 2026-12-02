package com.jagdeep.autopilot.platform

import com.jagdeep.home.domain.CourseAnswerBankStore
import com.jagdeep.home.domain.amc.SmyProgressSource
import com.jagdeep.shared.amc.AmcSync
import kotlinx.coroutines.CoroutineScope

/**
 * The AMC sign-in (required before the app can be used, on desktop and Android), Q&A sync and run-log upload: the
 * app's only outside connection. Started at once: it resumes a saved session, or waits for the sign-in screen. [smy]
 * feeds each SMY profile's progress summary to AMC (08_SMY_PROGRESS_API.md) where course routines run.
 */
internal expect fun createAmcSync(
    answerBanks: CourseAnswerBankStore,
    scope: CoroutineScope,
    runLogs: RunLogServices,
    smy: SmyProgressSource = SmyProgressSource.None,
    log: (String) -> Unit,
): AmcSync
