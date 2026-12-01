package com.jagdeep.autopilot.platform

/**
 * Whether routines run on this platform: desktop and Android (the auto-clicker), not iPhone, which is only the monitor
 * (owner decision, 1 December 2026).
 */
internal expect val routinesRunHere: Boolean
