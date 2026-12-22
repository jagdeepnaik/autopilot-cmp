package com.amc.autopilot.platform

import com.amc.home.domain.AttentionNotifier

/** The computer's system notification for a routine that needs the person; phones get theirs from AMC's live stream. */
internal expect fun createAttentionNotifier(): AttentionNotifier
