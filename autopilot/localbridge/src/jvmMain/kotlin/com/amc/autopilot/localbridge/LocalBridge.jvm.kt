package com.amc.autopilot.localbridge

import com.amc.logger.Log
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

actual fun createLocalBridge(port: Int, allowedOrigin: String): LocalBridge = JvmLocalBridge(port, allowedOrigin)

/**
 * Plain HTTP on loopback with long polling, using only the JDK. Web pages can't pass the check: the
 * browser sets the headers it relies on and scripts can't forge them, so no pairing secret is stored.
 */
internal class JvmLocalBridge(
    port: Int,
    private val allowedOrigin: String,
    private val pollHoldMillis: Long = POLL_HOLD_MILLIS,
) : LocalBridge {
    private val lock = Object()
    private var version = 0L
    private var state = "null"
    private var closed = false
    private var waitingPolls = 0
    private var lastSeenMillis = 0L

    /** When each named browser last checked in, and the state published for it. */
    private val browserSeen = mutableMapOf<String, Long>()
    private val browserWaiting = mutableMapOf<String, Int>()
    private val browserStates = mutableMapOf<String, String>()
    private val mutableBrowsers = MutableStateFlow(emptySet<String>())
    override val browsers: StateFlow<Set<String>> = mutableBrowsers.asStateFlow()

    private val mutableConnected = MutableStateFlow(false)
    private val mutableProblem = MutableStateFlow<String?>(null)
    private val mutableIncoming = MutableSharedFlow<String>(extraBufferCapacity = 64)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val executor = Executors.newCachedThreadPool { task ->
        Thread(task, "local-bridge").apply { isDaemon = true }
    }
    private val server: HttpServer? = startServer(port)

    override val connected: StateFlow<Boolean> = mutableConnected.asStateFlow()
    override val problem: StateFlow<String?> = mutableProblem.asStateFlow()
    override val incoming: Flow<String> = mutableIncoming.asSharedFlow()

    init {
        scope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                mutableConnected.value = synchronized(lock) {
                    waitingPolls > 0 || now - lastSeenMillis < CONNECTED_GRACE_MILLIS
                }
                mutableBrowsers.value = synchronized(lock) {
                    browserSeen.filter { (id, seen) ->
                        (browserWaiting[id] ?: 0) > 0 ||
                            now - seen < CONNECTED_GRACE_MILLIS
                    }.keys.toSet()
                }
                delay(CONNECTED_CHECK_MILLIS)
            }
        }
    }

    /** The address actually bound; tests pass port 0. */
    val boundPort: Int? get() = server?.address?.port

    override fun publish(stateJson: String) = synchronized(lock) {
        state = stateJson
        version++
        lock.notifyAll()
    }

    override fun publishTo(browser: String, stateJson: String?) = synchronized(lock) {
        if (stateJson == null) browserStates.remove(browser) else browserStates[browser] = stateJson
        version++
        lock.notifyAll()
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            lock.notifyAll()
        }
        server?.stop(0)
        executor.shutdownNow()
        scope.cancel()
    }

    private fun startServer(port: Int): HttpServer? = try {
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0).apply {
            executor = this@JvmLocalBridge.executor
            createContext("/state", ::handleState)
            createContext("/event", ::handleEvent)
            start()
        }
    } catch (e: IOException) {
        Log.w("Local bridge unavailable: ${e.message}", TAG)
        mutableProblem.value = "Port $port is in use by another app. Close it, then reopen this app."
        null
    }

    private fun handleState(exchange: HttpExchange) = exchange.use {
        if (!isAllowed(exchange) || exchange.requestMethod != "GET") return@use reject(exchange)
        val query = exchange.requestURI.query.orEmpty().split('&')
        val after = query.firstOrNull { it.startsWith("after=") }?.substringAfter('=')?.toLongOrNull() ?: -1L
        // A browser's id: letters, digits and dashes only (a UUID), else the client is treated as unnamed.
        val browser = query.firstOrNull {
            it.startsWith("browser=")
        }?.substringAfter('=')?.takeIf { BROWSER_ID.matches(it) }
        val body = synchronized(lock) {
            waitingPolls++
            lastSeenMillis = System.currentTimeMillis()
            if (browser != null) {
                browserSeen[browser] = lastSeenMillis
                browserWaiting[browser] = (browserWaiting[browser] ?: 0) + 1
                if (browserSeen.size >
                    MAX_BROWSERS
                ) {
                    browserSeen.minByOrNull { it.value }?.key?.let {
                        browserSeen.remove(it)
                        browserStates.remove(it)
                    }
                }
            }
            try {
                val deadline = System.currentTimeMillis() + pollHoldMillis
                // Not-equal, so a client still holding a version from before a restart catches up.
                while (version == after && !closed) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0) break
                    lock.wait(remaining)
                }
                lastSeenMillis = System.currentTimeMillis()
                if (browser != null) browserSeen[browser] = lastSeenMillis
                """{"version":$version,"state":${browser?.let(browserStates::get) ?: state}}"""
            } finally {
                waitingPolls--
                if (browser != null) browserWaiting[browser] = (browserWaiting[browser] ?: 1) - 1
            }
        }
        respond(exchange, 200, body)
    }

    private fun handleEvent(exchange: HttpExchange) = exchange.use {
        if (!isAllowed(exchange) || exchange.requestMethod != "POST") return@use reject(exchange)
        val bytes = exchange.requestBody.readNBytes(MAX_EVENT_BYTES + 1)
        if (bytes.size > MAX_EVENT_BYTES) return@use respond(exchange, 413, "")
        synchronized(lock) { lastSeenMillis = System.currentTimeMillis() }
        mutableIncoming.tryEmit(bytes.decodeToString())
        respond(exchange, 204, "")
    }

    /**
     * Chrome sends no Origin on an extension's GET to a host it has permission for, marking it
     * Sec-Fetch-Site: none instead. Pages can't set these headers, and their requests carry their
     * own Origin or say cross-site, same-site or same-origin, so they never match.
     */
    private fun isAllowed(exchange: HttpExchange): Boolean {
        val headers = exchange.requestHeaders
        val origin =
            headers.getFirst("Origin")
                ?: return headers.getFirst("Sec-Fetch-Site") == "none" && headers.getFirst("Sec-Fetch-Mode") == "cors"
        return origin == allowedOrigin
    }

    private fun reject(exchange: HttpExchange) = respond(exchange, 403, "")

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.encodeToByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        if (isAllowed(exchange)) exchange.responseHeaders.add("Access-Control-Allow-Origin", allowedOrigin)
        exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) }
    }

    private companion object {
        const val TAG = "LocalBridge"
        const val POLL_HOLD_MILLIS = 20_000L
        const val CONNECTED_GRACE_MILLIS = 5_000L
        const val CONNECTED_CHECK_MILLIS = 1_000L
        const val MAX_EVENT_BYTES = 16 * 1024
        const val MAX_BROWSERS = 32
        val BROWSER_ID = Regex("^[A-Za-z0-9-]{8,64}$")
    }
}
