package com.amc.autopilot.platform

import com.amc.home.domain.AttentionNotifier
import com.amc.home.domain.NoAttentionNotifier

/** Phones don't run browser routines; they are told through the live stream instead. */
internal actual fun createAttentionNotifier(): AttentionNotifier = NoAttentionNotifier
