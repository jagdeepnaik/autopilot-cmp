package com.amc.autopilot.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.takeFrom
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * AMC over HTTPS with Ktor: Q&A sync and run-log uploads. Requests go only to [baseUrl]; every one carries
 * `X-AutoPilot-App-Version`. Responses are mapped to [AmcApiException]s without their bodies, so
 * nothing the server sends (or any token) reaches logs or the UI.
 */
/** The parts of an absolute URL the checks below need; null when [url] isn't one. */
internal class ParsedUrl(val scheme: String, val host: String, val port: Int, val hasUserInfo: Boolean)

internal fun parsedUrl(url: String): ParsedUrl? {
    val match = ABSOLUTE_URL.matchEntire(url.trim()) ?: return null
    val (scheme, authority) = match.destructured
    val hasUserInfo = '@' in authority
    val hostPort = authority.substringAfterLast('@')
    val host: String
    val portText: String?
    if (hostPort.startsWith("[")) {
        val end = hostPort.indexOf(']').takeIf { it > 0 } ?: return null
        host = hostPort.substring(0, end + 1)
        portText = hostPort.substring(end + 1).removePrefix(":").takeIf { it.isNotEmpty() }
    } else {
        host = hostPort.substringBefore(':')
        portText = hostPort.substringAfter(':', "").takeIf { it.isNotEmpty() }
    }
    if (host.isEmpty() || host.any { it.isWhitespace() }) return null
    val port = portText?.let { text -> text.toIntOrNull()?.takeIf { it in 0..65_535 } ?: return null } ?: -1
    return ParsedUrl(scheme, host.lowercase(), port, hasUserInfo)
}

private val ABSOLUTE_URL = Regex("([A-Za-z][A-Za-z0-9+.-]*)://([^/?#]*)(?:[/?#].*)?")

/** Gzip of [bytes] where the platform has it; null where it doesn't (iOS, which uploads no run logs). */
internal expect fun gzip(bytes: ByteArray): ByteArray?

/**
 * AutoPilot's own namespace on AMC (07_AUTOPILOT_API_V1.md): only AutoPilot's sessions are accepted there. Every
 * path below is relative to it, for example `auth/login` or `qa/banks/smy/entries`.
 */
internal val NAMESPACE = listOf("api", "apps", "autopilot", "v1")

class KtorAmcApi(baseUrl: String, private val appVersion: String, engine: HttpClientEngine) : AmcApi {
    private val base = baseUrl.trimEnd('/')
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    /** SMY progress sends `"assessmentBestScore": null` as the contract shows it, rather than leaving it out. */
    private val explicitJson = Json { encodeDefaults = true }
    private val client = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 60_000
            socketTimeoutMillis = 30_000
        }
    }

    init {
        require(isAllowedBaseUrl(base)) { "AMC URL must use HTTPS" }
    }

    override suspend fun login(
        email: String,
        password: String,
        deviceName: String,
        machineId: String,
        platform: String,
    ): AmcSession = call(
        HttpMethod.Post,
        listOf("auth", "login"),
        body = encode(
            LoginRequest.serializer(),
            LoginRequest(email, password, deviceName.take(60), machineId, platform),
        ),
    ) {
        decode(AmcSession.serializer(), it)
    }

    override suspend fun changePassword(
        accessToken: String,
        currentPassword: String,
        newPassword: String,
    ): AmcSession? = call(
        HttpMethod.Post,
        listOf("auth", "change-password"),
        accessToken,
        body = encode(ChangePasswordRequest.serializer(), ChangePasswordRequest(currentPassword, newPassword)),
    ) { text ->
        // The contract doesn't fix the reply: a new session is used when AMC sends one.
        if (text.isBlank()) null else runCatching { decode(AmcSession.serializer(), text) }.getOrNull()
    }

    override suspend fun browserLink(accessToken: String): AmcBrowserLink =
        call(HttpMethod.Post, listOf("auth", "browser-link"), accessToken, body = "{}") {
            decode(AmcBrowserLink.serializer(), it)
        }
            // Only a link to this same AMC is ever opened.
            .also { if (!isSameSite(it.url)) throw AmcApiException.ServerTrouble(200) }

    override suspend fun adminAccounts(
        accessToken: String,
        status: String?,
        query: String?,
        page: Int,
        pageSize: Int,
    ): AmcAccountsPage = call(
        HttpMethod.Get,
        listOf("admin", "accounts"),
        accessToken,
        query = buildMap {
            status?.let { put("status", it) }
            query?.let { put("q", it) }
            put("page", page.coerceAtLeast(1).toString())
            put("pageSize", pageSize.coerceIn(1, 100).toString())
        },
    ) { decode(AmcAccountsPage.serializer(), it) }

    override suspend fun adminCreateAccount(
        accessToken: String,
        request: AmcCreateAccountRequest,
    ): AmcCreatedAccountResponse = call(
        HttpMethod.Post,
        listOf("admin", "accounts"),
        accessToken,
        body = encode(AmcCreateAccountRequest.serializer(), request),
    ) {
        decode(AmcCreatedAccountResponse.serializer(), it)
    }

    override suspend fun adminUpdateAccount(
        accessToken: String,
        id: String,
        request: AmcUpdateAccountRequest,
    ): AmcAccountWire = call(
        HttpMethod.Patch,
        listOf("admin", "accounts", id),
        accessToken,
        body = encode(AmcUpdateAccountRequest.serializer(), request),
    ) {
        decode(AccountResponse.serializer(), it).account
    }

    override suspend fun adminResetPassword(accessToken: String, id: String): String =
        call(HttpMethod.Post, listOf("admin", "accounts", id, "reset-password"), accessToken, body = "{}") {
            decode(ResetPasswordResponse.serializer(), it).temporaryPassword
        }

    override suspend fun adminMachines(
        accessToken: String,
        status: String?,
        page: Int,
        pageSize: Int,
    ): AmcMachinesPage = call(
        HttpMethod.Get,
        listOf("admin", "machines"),
        accessToken,
        query = buildMap {
            status?.let { put("status", it) }
            put("page", page.coerceAtLeast(1).toString())
            put("pageSize", pageSize.coerceIn(1, 100).toString())
        },
    ) { decode(AmcMachinesPage.serializer(), it) }

    override suspend fun adminApproveMachine(accessToken: String, id: String): AmcMachineWire =
        call(HttpMethod.Post, listOf("admin", "machines", id, "approve"), accessToken, body = "{}") {
            decode(MachineResponse.serializer(), it).machine
        }

    override suspend fun adminRevokeMachine(accessToken: String, id: String): AmcMachineWire =
        call(HttpMethod.Post, listOf("admin", "machines", id, "revoke"), accessToken, body = "{}") {
            decode(MachineResponse.serializer(), it).machine
        }

    /** True when [url] is on this API's own host and scheme (the browser link must never point elsewhere). */
    internal fun isSameSite(url: String): Boolean {
        val link = parsedUrl(url) ?: return false
        val own = parsedUrl(base) ?: return false
        return link.scheme.equals(own.scheme, ignoreCase = true) && link.host.isNotEmpty() &&
            link.host.equals(own.host, ignoreCase = true) &&
            link.port == own.port && !link.hasUserInfo
    }

    override suspend fun request(
        accessToken: String,
        method: String,
        path: List<String>,
        query: Map<String, String>,
        body: String?,
    ): String {
        // Sign-in and sessions stay with the engine; only ordinary segments are sent.
        require(path.isNotEmpty() && path.first() != "auth" && path.none { it.isEmpty() || it == "." || it == ".." })
        val verb = when (method) {
            "GET" -> HttpMethod.Get
            "POST" -> HttpMethod.Post
            "PATCH" -> HttpMethod.Patch
            "PUT" -> HttpMethod.Put
            "DELETE" -> HttpMethod.Delete
            else -> error("method")
        }
        return call(
            verb,
            path,
            accessToken,
            body =
            body ?: if (verb == HttpMethod.Get || verb == HttpMethod.Delete) null else "{}",
            query = query,
        ) { it }
    }

    /** AMC sends a heartbeat every 15 seconds; a connection silent for [STREAM_SILENCE_MILLIS] is dead. */
    // A channel flow: on iPhone Ktor runs the block below in its own context, where a plain flow may not emit.
    override fun stream(accessToken: String, path: List<String>): kotlinx.coroutines.flow.Flow<AmcStreamEvent> =
        kotlinx.coroutines.flow.channelFlow {
            require(
                path.isNotEmpty() && path.first() != "auth" && path.none {
                    it.isEmpty() || it == "." || it == ".."
                },
            )
            client.prepareRequest {
                method = HttpMethod.Get
                url(path, emptyMap())
                timeout {
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = STREAM_SILENCE_MILLIS
                }
                header(APP_VERSION_HEADER, appVersion)
                header(HttpHeaders.Accept, "text/event-stream")
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }.execute { response ->
                when (response.status.value) {
                    200 -> Unit
                    401 -> throw AmcApiException.Unauthorized()
                    403 -> throw AmcApiException.Forbidden(errorCode(response))
                    429 -> throw AmcApiException.RateLimited(null)
                    else -> throw AmcApiException.ServerTrouble(response.status.value)
                }
                val lines = response.bodyAsChannel()
                var event = ""
                var data = ""
                while (true) {
                    val line = withTimeoutOrNull(STREAM_SILENCE_MILLIS) { Line(lines.readUTF8Line()) }?.text ?: break
                    when {
                        line.startsWith("event: ") -> event = line.substring(7)

                        line.startsWith("data: ") -> data = line.substring(6)

                        line.isEmpty() && event.isNotEmpty() -> {
                            send(AmcStreamEvent(event, data))
                            event = ""
                            data = ""
                        }
                    }
                }
            }
        }

    override suspend fun download(accessToken: String, path: List<String>, write: suspend (ByteArray, Int) -> Unit) {
        require(path.isNotEmpty() && path.first() != "auth" && path.none { it.isEmpty() || it == "." || it == ".." })
        try {
            client.prepareRequest {
                method = HttpMethod.Get
                url(path, emptyMap())
                // An installer of a few hundred megabytes may take a while; only a stalled connection fails.
                timeout {
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = DOWNLOAD_SILENCE_MILLIS
                }
                header(APP_VERSION_HEADER, appVersion)
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }.execute { response ->
                when (val status = response.status.value) {
                    200 -> Unit

                    401 -> throw AmcApiException.Unauthorized()

                    403 -> throw AmcApiException.Forbidden(errorCode(response))

                    404 -> throw AmcApiException.NotFound()

                    429 -> throw AmcApiException.RateLimited(
                        response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull(),
                    )

                    else -> throw if (status >=
                        500
                    ) {
                        AmcApiException.ServerTrouble(status)
                    } else {
                        AmcApiException.Rejected(status)
                    }
                }
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                while (true) {
                    val count = channel.readAvailable(buffer, 0, buffer.size)
                    if (count < 0) break
                    if (count > 0) write(buffer, count)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (known: AmcApiException) {
            throw known
        }
        // The writer's own failure (a full disk, a file larger than published) is not the network's.
        catch (
            problem: DownloadWriteException,
        ) {
            throw problem
        } catch (_: Exception) {
            throw AmcApiException.Offline()
        }
    }

    /** Tells the end of the stream (null text) from silence. */
    private class Line(val text: String?)

    override suspend fun refresh(refreshToken: String): AmcSession = call(
        HttpMethod.Post,
        listOf("auth", "refresh"),
        body = encode(RefreshRequest.serializer(), RefreshRequest(refreshToken)),
    ) {
        decode(AmcSession.serializer(), it)
    }

    override suspend fun logout(refreshToken: String) = call(
        HttpMethod.Post,
        listOf("auth", "logout"),
        body = encode(RefreshRequest.serializer(), RefreshRequest(refreshToken)),
    ) {
    }

    override suspend fun entries(accessToken: String, bank: String, after: Long, limit: Int): AmcEntriesPage = call(
        HttpMethod.Get,
        listOf("qa", "banks", bank, "entries"),
        accessToken,
        query = mapOf("after" to after.toString(), "limit" to limit.coerceIn(1, 1_000).toString()),
    ) {
        decode(AmcEntriesPage.serializer(), it)
    }

    override suspend fun banks(accessToken: String): List<AmcBankSummary> =
        call(HttpMethod.Get, listOf("qa", "banks"), accessToken) { decode(AmcBanksResponse.serializer(), it).banks }

    override suspend fun sendCopy(accessToken: String, bank: String, part: AmcCopyPart): AmcCopyReceipt = call(
        HttpMethod.Put,
        listOf("qa", "banks", bank, "copy"),
        accessToken,
        body = encode(AmcCopyPart.serializer(), part),
    ) {
        decode(AmcCopyReceipt.serializer(), it)
    }

    override suspend fun submit(
        accessToken: String,
        bank: String,
        submissions: List<AmcSubmission>,
    ): List<AmcSubmissionResult> {
        require(submissions.size in 1..100)
        return call(
            HttpMethod.Post,
            listOf("qa", "banks", bank, "submissions"),
            accessToken,
            body = encode(SubmissionsRequest.serializer(), SubmissionsRequest(submissions)),
        ) {
            decode(SubmissionsResponse.serializer(), it).results
        }
    }

    override suspend fun sendSmyProgress(accessToken: String, profiles: List<AmcSmyProfile>): Int {
        require(profiles.size in 1..SMY_PROFILES_PER_REQUEST)
        return call(
            HttpMethod.Put,
            listOf("smy", "profiles"),
            accessToken,
            body = explicitJson.encodeToString(SmyProfilesRequest.serializer(), SmyProfilesRequest(profiles)),
        ) {
            decode(SmyProfilesResponse.serializer(), it).saved
        }
    }

    override suspend fun uploadRun(accessToken: String, body: String): String {
        // Gzipped where the platform can (desktop and Android, where routines run); plain JSON otherwise.
        val compressed = gzip(body.encodeToByteArray())
        return call(
            HttpMethod.Post,
            listOf("diagnostics", "runs"),
            accessToken,
            body = body.takeIf {
                compressed == null
            },
            gzipBody = compressed,
        ) {
            decode(RunUploadResponse.serializer(), it).status
        }
    }

    /**
     * The public update check, `GET …/update/:platform` (no sign-in); null when nothing is published
     * for [platform] (404). Other failures throw, and the caller shows nothing.
     */
    suspend fun latestBuild(platform: String): LatestBuild? {
        require(platform in setOf("windows", "macos", "linux", "android"))
        return try {
            call(HttpMethod.Get, listOf("update", platform)) { decode(LatestBuildResponse.serializer(), it) }
                .let { LatestBuild(it.version, it.build, it.downloadUrl) }
        } catch (_: AmcApiException.NotFound) {
            null
        }
    }

    fun close() = client.close()

    private suspend fun <T> call(
        method: HttpMethod,
        path: List<String>,
        accessToken: String? = null,
        body: String? = null,
        query: Map<String, String> = emptyMap(),
        /** A JSON body already gzipped, sent with `Content-Encoding: gzip`. */
        gzipBody: ByteArray? = null,
        read: (String) -> T,
    ): T {
        val response: HttpResponse = try {
            client.request {
                this.method = method
                url(path, query)
                header(APP_VERSION_HEADER, appVersion)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                accessToken?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                body?.let { setBody(TextContent(it, ContentType.Application.Json)) }
                gzipBody?.let {
                    header(HttpHeaders.ContentEncoding, "gzip")
                    setBody(ByteArrayContent(it, ContentType.Application.Json))
                }
            }
        } catch (
            cancelled: CancellationException,
        ) {
            throw cancelled
        } catch (_: Exception) {
            throw AmcApiException.Offline()
        }
        val status = response.status.value
        when {
            status == 401 -> throw AmcApiException.Unauthorized()

            // Only the contract's `code` is read from an error; its sentence and anything else are dropped.
            status == 403 -> throw AmcApiException.Forbidden(errorCode(response))

            status == 409 -> throw AmcApiException.Conflict(errorCode(response))

            status == 404 -> throw AmcApiException.NotFound()

            status == 429 -> throw AmcApiException.RateLimited(
                response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull(),
            )

            status >= 500 -> throw AmcApiException.ServerTrouble(status)

            status !in 200..299 -> throw AmcApiException.Rejected(status)
        }
        val text = try {
            response.bodyAsText()
        } catch (
            cancelled: CancellationException,
        ) {
            throw cancelled
        } catch (_: Exception) {
            throw AmcApiException.Offline()
        }
        return try {
            read(text)
        } catch (_: Exception) {
            throw AmcApiException.ServerTrouble(status)
        }
    }

    private suspend fun errorCode(response: HttpResponse): String? = try {
        response.bodyAsText().takeIf {
            it.isNotBlank()
        }?.let { json.decodeFromString(ErrorResponse.serializer(), it).code }
            ?.takeIf { CODE.matches(it) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun HttpRequestBuilder.url(path: List<String>, query: Map<String, String>) {
        url.takeFrom(
            URLBuilder(base).apply {
                appendPathSegments(NAMESPACE + path, encodeSlash = true)
                query.forEach { (key, value) -> parameters.append(key, value) }
            },
        )
    }

    private fun <T> encode(serializer: KSerializer<T>, value: T) = json.encodeToString(serializer, value)
    private fun <T> decode(serializer: KSerializer<T>, text: String) = json.decodeFromString(serializer, text)

    @Serializable private data class LoginRequest(
        val email: String,
        val password: String,
        val deviceName: String,
        val machineId: String,
        val platform: String,
    )

    @Serializable private data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

    @Serializable private data class ErrorResponse(val error: String? = null, val code: String? = null)

    @Serializable private data class AccountResponse(val account: AmcAccountWire)

    @Serializable private data class ResetPasswordResponse(val temporaryPassword: String)

    @Serializable private data class MachineResponse(val machine: AmcMachineWire)

    @Serializable private data class RefreshRequest(val refreshToken: String)

    @Serializable private data class SubmissionsRequest(val submissions: List<AmcSubmission>)

    @Serializable private data class SubmissionsResponse(val results: List<AmcSubmissionResult>)

    @Serializable private data class LatestBuildResponse(
        val platform: String? = null,
        val version: String,
        val build: Int? = null,
        val commit: String? = null,
        val releasedAt: String? = null,
        val downloadUrl: String? = null,
    )

    @Serializable internal data class SmyProfilesRequest(val profiles: List<AmcSmyProfile>)

    @Serializable private data class SmyProfilesResponse(val saved: Int = 0)

    @Serializable private data class RunUploadResponse(val runId: String? = null, val status: String)

    companion object {
        const val STREAM_SILENCE_MILLIS = 35_000L

        /** A download that receives nothing for this long has stalled. */
        const val DOWNLOAD_SILENCE_MILLIS = 60_000L
        private const val DOWNLOAD_BUFFER_BYTES = 64 * 1024
        const val APP_VERSION_HEADER = "X-AutoPilot-App-Version"
        private val CODE = Regex("[A-Z][A-Z_]{1,63}")

        /** HTTPS only; plain HTTP is accepted for this computer's own loopback address (local testing). */
        fun isAllowedBaseUrl(url: String): Boolean {
            val parsed = parsedUrl(url) ?: return false
            val host = parsed.host.takeIf { it.isNotEmpty() } ?: return false
            return when (parsed.scheme.lowercase()) {
                "https" -> !parsed.hasUserInfo
                "http" -> host == "127.0.0.1" || host == "localhost" || host == "[::1]" || host == "::1"
                else -> false
            }
        }
    }
}
