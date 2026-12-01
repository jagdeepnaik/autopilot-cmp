package com.jagdeep.home.data.cosmos

// iOS runs no routines, so it uploads no run logs; anything sent goes as plain JSON.
internal actual fun gzip(bytes: ByteArray): ByteArray? = null
