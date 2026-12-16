package io.github.mcnecho.altartracker.data

import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * Downloads Bazaar prices in the background: every 2 minutes while [shouldFetch] (on SkyBlock),
 * 15 s after a failure, 15 minutes after 3 failures in a row (SkyHanni's timing).
 * The newest result is published as one immutable [snapshot], so readers never see half an update.
 * No Minecraft code.
 */
class PriceService(
    private val url: URI,
    private val userAgent: String,
    private val shouldFetch: () -> Boolean,
    private val log: (level: String, message: String, error: Throwable?) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val bodyTimeoutMillis: Long = BODY_TIMEOUT_MILLIS,
) {
    @Volatile var snapshot: BazaarSnapshot? = null
        private set
    @Volatile var consecutiveFailures = 0
        private set

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
    private var scheduler: ScheduledExecutorService? = null

    fun start() {
        if (scheduler != null) return
        scheduler = Executors.newSingleThreadScheduledExecutor { Thread(it, "AltarTracker-Prices").apply { isDaemon = true } }
            .also { it.schedule(::tick, 0, TimeUnit.MILLISECONDS) }
    }

    fun stop() {
        scheduler?.shutdownNow()
        scheduler = null
    }

    private fun tick() {
        val delay = try {
            if (!shouldFetch()) IDLE_CHECK_MILLIS else fetchOnce().let { ok -> nextDelayMillis(ok, consecutiveFailures) }
        } catch (e: Throwable) {
            log("ERROR", "Price loop error", e)
            RETRY_MILLIS
        }
        scheduler?.takeUnless { it.isShutdown }?.schedule(::tick, delay, TimeUnit.MILLISECONDS)
    }

    /** One download and parse. Returns true on success. Public for tests and a manual refresh. */
    fun fetchOnce(): Boolean {
        val started = clock()
        return try {
            val request = HttpRequest.newBuilder(url)
                .timeout(Duration.ofSeconds(20))
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", userAgent)
                .GET().build()
            // sendAsync + a hard deadline: Java's own request timeout has been seen not to fire when a
            // proxy tunnel stalls, which would freeze the price thread for good.
            val pending = http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
            val response = try {
                pending.get(HEADERS_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            } catch (e: java.util.concurrent.TimeoutException) {
                pending.cancel(true)
                throw BazaarParser.BazaarException("no answer within ${HEADERS_TIMEOUT_MILLIS / 1000} s")
            } catch (e: java.util.concurrent.ExecutionException) {
                throw (e.cause as? Exception) ?: e
            }
            if (response.statusCode() != 200) {
                response.body().close()
                throw BazaarParser.BazaarException("HTTP ${response.statusCode()}")
            }
            val gzip = response.headers().firstValue("Content-Encoding").orElse("").equals("gzip", ignoreCase = true)
            val counted = CountingStream(response.body())
            val body: InputStream = if (gzip) GZIPInputStream(counted, 64 * 1024) else counted
            // The request timeout only covers the headers. If the body stalls, close it after
            // BODY_TIMEOUT so the read fails and the loop retries, instead of waiting forever.
            val done = java.util.concurrent.atomic.AtomicBoolean(false)
            CompletableFuture.delayedExecutor(bodyTimeoutMillis, TimeUnit.MILLISECONDS).execute {
                if (!done.get()) runCatching { counted.close() }
            }
            val result = try {
                body.use { BazaarParser.parse(it, clock()) }
            } catch (e: Exception) {
                if (!done.get() && clock() - started >= bodyTimeoutMillis) throw BazaarParser.BazaarException("download stalled, gave up after ${bodyTimeoutMillis / 1000.0} s")
                throw e
            } finally {
                done.set(true)
            }
            snapshot = result
            consecutiveFailures = 0
            log(
                "INFO",
                "Bazaar prices updated: ${result.products.size} products, ${counted.bytes / 1024} kB downloaded" +
                    (if (gzip) " (gzip)" else "") + ", ${clock() - started} ms, Hypixel time ${result.lastUpdated}",
                null,
            )
            true
        } catch (e: Exception) {
            consecutiveFailures++
            log("WARN", "Bazaar download failed ($consecutiveFailures in a row): ${e.javaClass.simpleName}: ${e.message}", null)
            false
        }
    }

    private class CountingStream(private val inner: InputStream) : InputStream() {
        var bytes = 0L
        override fun read(): Int = inner.read().also { if (it >= 0) bytes++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len).also { if (it > 0) bytes += it }
        override fun close() = inner.close()
    }

    companion object {
        const val REFRESH_MILLIS = 2 * 60 * 1000L
        const val RETRY_MILLIS = 15 * 1000L
        const val BACKOFF_MILLIS = 15 * 60 * 1000L
        const val IDLE_CHECK_MILLIS = 5 * 1000L
        const val BODY_TIMEOUT_MILLIS = 30 * 1000L
        const val HEADERS_TIMEOUT_MILLIS = 25 * 1000L
        const val FAILURES_BEFORE_BACKOFF = 3

        fun nextDelayMillis(success: Boolean, consecutiveFailures: Int): Long = when {
            success -> REFRESH_MILLIS
            consecutiveFailures >= FAILURES_BEFORE_BACKOFF -> BACKOFF_MILLIS
            else -> RETRY_MILLIS
        }
    }
}
