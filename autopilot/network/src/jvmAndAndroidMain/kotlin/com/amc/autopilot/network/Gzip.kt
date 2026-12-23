package com.amc.autopilot.network

internal actual fun gzip(bytes: ByteArray): ByteArray? = java.io.ByteArrayOutputStream().also { out ->
    java.util.zip.GZIPOutputStream(out).use { it.write(bytes) }
}.toByteArray()
