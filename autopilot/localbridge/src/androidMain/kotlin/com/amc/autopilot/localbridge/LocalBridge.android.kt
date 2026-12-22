package com.amc.autopilot.localbridge

actual fun createLocalBridge(port: Int, allowedOrigin: String): LocalBridge = UnsupportedLocalBridge()
