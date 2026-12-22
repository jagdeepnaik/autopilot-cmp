package com.amc.localbridge

actual fun createLocalBridge(port: Int, allowedOrigin: String): LocalBridge = UnsupportedLocalBridge()
