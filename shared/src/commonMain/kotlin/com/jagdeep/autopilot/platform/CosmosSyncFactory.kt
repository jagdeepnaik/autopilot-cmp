package com.jagdeep.autopilot.platform

import com.jagdeep.home.domain.CourseAnswerBankStore
import com.jagdeep.shared.cosmos.CosmosSync
import kotlinx.coroutines.CoroutineScope

/**
 * The Cosmos sign-in (required before the app can be used, on desktop and Android), Q&A sync and run-log upload: the
 * app's only outside connection. Started at once: it resumes a saved session, or waits for the sign-in screen.
 */
internal expect fun createCosmosSync(answerBanks: CourseAnswerBankStore, scope: CoroutineScope, runLogs: RunLogServices, log: (String) -> Unit): CosmosSync
