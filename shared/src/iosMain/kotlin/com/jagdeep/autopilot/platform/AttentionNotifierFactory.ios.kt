package com.jagdeep.autopilot.platform

import com.jagdeep.home.domain.AttentionNotifier
import com.jagdeep.home.domain.NoAttentionNotifier

/** Phones don't run browser routines; they are told through the live stream instead. */
internal actual fun createAttentionNotifier(): AttentionNotifier = NoAttentionNotifier
