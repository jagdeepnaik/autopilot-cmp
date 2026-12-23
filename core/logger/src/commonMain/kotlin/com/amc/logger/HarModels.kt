@file:Suppress("ktlint:standard:property-naming")

package com.amc.logger

import com.amc.common.config.AppConfig
import com.amc.common.time.AppClock
import kotlinx.serialization.Serializable

/** The top object of a HAR 1.2 file. */
@Serializable
public data class HarFile(val log: HarLog)

/** A HAR file's log: who made it, the pages and the calls. */
@Serializable
public data class HarLog(
    val version: String = "1.2",
    val creator: HarCreator = HarCreator(),
    val pages: List<HarPage>,
    val entries: List<HarEntry>,
)

/** The program that wrote the HAR file. */
@Serializable
public data class HarCreator(
    val name: String = AppConfig.APP_NAME_LOWERCASE,
    val version: String = AppConfig.APP_VERSION_NAME,
)

/** One network call in a HAR file; [time] is in milliseconds. */
@Serializable
public data class HarEntry(
    val startedDateTime: String,
    val time: Double,
    val request: HarRequest,
    val response: HarResponse,
    val cache: HarCache = HarCache(),
    val timings: HarTimings,
    val pageref: String? = null,
    val connection: String = "",
    val serverIPAddress: String = "",
    val _resourceType: String = "xhr",
    val _priority: String = "High",
    val comment: String? = null,
)

private const val HarPageId = "zynk-page"

/** A HAR page, under which the calls are grouped. */
@Serializable
public data class HarPage(
    val startedDateTime: String = AppClock.nowInstant().toString(),
    val id: String = HarPageId,
    val title: String = "Zynk Network Debug Session",
    val pageTimings: HarPageTimings = HarPageTimings(),
)

/** Page load times in milliseconds; -1 means not measured. */
@Serializable
public data class HarPageTimings(val onContentLoad: Double = -1.0, val onLoad: Double = -1.0)

/** The request of a call; a size of -1 means unknown. */
@Serializable
public data class HarRequest(
    val method: String,
    val url: String,
    val httpVersion: String = "HTTP/1.1",
    val cookies: List<HarNameValue> = emptyList(),
    val headers: List<HarNameValue>,
    val queryString: List<HarNameValue>,
    val postData: HarPostData? = null,
    val headersSize: Int = -1,
    val bodySize: Int = -1,
)

/** A request body as text and, for forms, its fields. */
@Serializable
public data class HarPostData(
    val mimeType: String,
    val params: List<HarNameValue> = emptyList(),
    val text: String = "",
)

/** The response of a call; a size of -1 means unknown. */
@Serializable
public data class HarResponse(
    val status: Int,
    val statusText: String,
    val httpVersion: String = "HTTP/1.1",
    val cookies: List<HarNameValue> = emptyList(),
    val headers: List<HarNameValue>,
    val content: HarContent,
    val redirectURL: String = "",
    val headersSize: Int = -1,
    val bodySize: Int = -1,
)

/** A response body; [size] is in bytes. */
@Serializable
public data class HarContent(val size: Long, val mimeType: String = "", val text: String = "")

/** The parts of a call's time in milliseconds; -1 means not measured. */
@Serializable
public data class HarTimings(
    val blocked: Double = -1.0,
    val dns: Double = -1.0,
    val connect: Double = -1.0,
    val send: Double = 0.0,
    val wait: Double,
    val receive: Double = 0.0,
    val ssl: Double = -1.0,
)

/** A name and value pair: a header, cookie or query field. */
@Serializable
public data class HarNameValue(val name: String, val value: String)

/** The cache part of a HAR entry, always empty here. */
@Serializable
public class HarCache
