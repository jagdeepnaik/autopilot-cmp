package com.jagdeep.autopilot.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal actual fun createLiveNotifier(): LiveNotifier? = null

internal actual fun openLiveRequests(): StateFlow<Long> = MutableStateFlow(0L)
