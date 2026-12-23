package com.amc.autopilot.platform

import com.amc.autopilot.network.LatestBuild
import com.amc.shared.update.NoUpdateCheck
import com.amc.shared.update.UpdateCheck
import com.amc.shared.update.UpdateChecker
import com.amc.shared.update.buildNumberOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

internal actual fun createUpdateCheck(scope: CoroutineScope): UpdateCheck {
    val base = MobileBuildInfo.AMC_URL.trimEnd('/').takeIf { it.startsWith("https://") } ?: return NoUpdateCheck
    return UpdateChecker(scope, buildNumberOf(MobileBuildInfo.BUILD_IDENTITY), System::currentTimeMillis) {
        latestAndroidBuild(base)
    }
}

/** `GET <base>/api/apps/autopilot/v1/update/android` (07_AUTOPILOT_API_V1.md) with the app-version header; null on 404 or any failure. */
private suspend fun latestAndroidBuild(base: String): LatestBuild? = withContext(Dispatchers.IO) {
    val connection = URL("$base/api/apps/autopilot/v1/update/android").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("X-AutoPilot-App-Version", MobileBuildInfo.BUILD_IDENTITY)
        if (connection.responseCode != 200) return@withContext null
        val body = connection.inputStream.use { it.readBytes().take(16_384).toByteArray().decodeToString() }
        val value = Json.parseToJsonElement(body).jsonObject
        LatestBuild(
            version = value["version"]?.jsonPrimitive?.contentOrNull ?: return@withContext null,
            build = value["build"]?.jsonPrimitive?.intOrNull,
            downloadUrl = value["downloadUrl"]?.jsonPrimitive?.contentOrNull,
        )
    } catch (_: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}

internal actual fun withInAppUpdate(
    check: UpdateCheck,
    requests: com.amc.shared.amc.AmcRequests,
    scope: CoroutineScope,
    busy: kotlinx.coroutines.flow.Flow<Boolean>,
    autoDownload: kotlinx.coroutines.flow.Flow<Boolean>,
    autoInstall: kotlinx.coroutines.flow.Flow<Boolean>,
): UpdateCheck {
    if (check === NoUpdateCheck) return check
    return com.amc.shared.update.AppUpdater(
        check,
        requests,
        AndroidUpdatePlatform(AndroidPlatform.context),
        buildNumberOf(MobileBuildInfo.BUILD_IDENTITY),
        scope,
        busy,
        autoDownload,
        autoInstall,
    )
}
