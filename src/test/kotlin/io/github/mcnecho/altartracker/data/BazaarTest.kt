package io.github.mcnecho.altartracker.data

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.lang.management.ManagementFactory
import java.net.InetSocketAddress
import java.net.URI
import java.util.zip.GZIPInputStream

/** Uses a real Bazaar response saved on 2026-12-15 19:18 UTC (gzip, 518 kB; 3.78 MB unpacked, 2,263 products). */
class BazaarTest {
    private val gz = javaClass.getResource("/bazaar/bazaar-2026-12-15T19-18Z.json.gz")!!.readBytes()
    private fun stream() = GZIPInputStream(gz.inputStream())

    @Test
    fun `streaming parse keeps exactly the 12 products we use, with the right side of the book`() {
        val snap = BazaarParser.parse(stream(), fetchedAt = 0)
        assertEquals(BazaarParser.WANTED, snap.products.keys)
        val young = snap.products.getValue("YOUNG_FRAGMENT")
        assertEquals(6461.7, young.topBuyOrder) // sell_summary[0]: highest buy order
        assertEquals(7446.1, young.topSellOffer) // buy_summary[0]: lowest sell offer
        assertEquals(1_300_515L, young.sellMovingWeek)
        val p = snap.price("YOUNG_FRAGMENT")!!
        assertEquals(7446.1, p.instaBuy); assertEquals(6461.7, p.instaSell)
        assertEquals(1_797_362_286_521L, snap.lastUpdated)
    }

    @Test
    fun `matches an independent full-tree parse for every product we keep`() {
        val tree = Json.parseToJsonElement(stream().readBytes().decodeToString()).jsonObject["products"]!!.jsonObject
        val snap = BazaarParser.parse(stream(), 0)
        for (id in BazaarParser.WANTED) {
            val p = tree[id]!!.jsonObject
            val q = p["quick_status"]!!.jsonObject
            val b = snap.products.getValue(id)
            assertEquals(p["sell_summary"]!!.jsonArray.firstOrNull()?.jsonObject?.get("pricePerUnit")?.jsonPrimitive?.double, b.topBuyOrder, id)
            assertEquals(p["buy_summary"]!!.jsonArray.firstOrNull()?.jsonObject?.get("pricePerUnit")?.jsonPrimitive?.double, b.topSellOffer, id)
            assertEquals(q["sellPrice"]!!.jsonPrimitive.double, b.quickSellPrice, id)
            assertEquals(q["sellMovingWeek"]!!.jsonPrimitive.long, b.sellMovingWeek, id)
        }
    }

    @Test
    fun `empty order books fall back to averages, and all-zero products have no price`() {
        val tree = Json.parseToJsonElement(stream().readBytes().decodeToString()).jsonObject["products"]!!.jsonObject
        fun empty(p: kotlinx.serialization.json.JsonObject, side: String) = p[side]!!.jsonArray.isEmpty()
        val zeroId = tree.entries.first { (_, v) -> v.jsonObject["quick_status"]!!.jsonObject.entries.filter { it.key != "productId" }.all { it.value.jsonPrimitive.double == 0.0 } }.key
        val oneSidedId = tree.entries.first { (_, v) ->
            val o = v.jsonObject
            empty(o, "sell_summary") != empty(o, "buy_summary") && o["quick_status"]!!.jsonObject["buyPrice"]!!.jsonPrimitive.double > 0
        }.key
        val snap = BazaarParser.parse(stream(), 0, wanted = setOf(zeroId, oneSidedId))
        assertNull(snap.price(zeroId), zeroId)
        val one = snap.products.getValue(oneSidedId)
        assertTrue((one.topBuyOrder == null) != (one.topSellOffer == null))
        val price = snap.price(oneSidedId)!!
        assertTrue(price.instaBuy > 0 && price.instaSell > 0, "$oneSidedId -> $price")
        println("all-zero example: $zeroId; one-sided example: $oneSidedId -> $price")
    }

    @Test
    fun `an error answer from Hypixel is a failure, not empty prices`() {
        assertThrows<BazaarParser.BazaarException> { BazaarParser.parse("""{"success":false,"cause":"Key throttle"}""".byteInputStream(), 0) }
        assertThrows<BazaarParser.BazaarException> { BazaarParser.parse("""{"success":false,"products":{}}""".byteInputStream(), 0) }
    }

    @Test
    fun `streaming allocates far less than building the whole JSON tree`() {
        val mx = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val id = Thread.currentThread().threadId()
        val unpacked = stream().readBytes()
        repeat(3) { BazaarParser.parse(unpacked.inputStream(), 0); Json.parseToJsonElement(unpacked.decodeToString()) } // warm up
        var a = mx.getThreadAllocatedBytes(id)
        val t0 = System.nanoTime()
        BazaarParser.parse(unpacked.inputStream(), 0)
        val streamMs = (System.nanoTime() - t0) / 1e6
        val streaming = mx.getThreadAllocatedBytes(id) - a
        a = mx.getThreadAllocatedBytes(id)
        Json.parseToJsonElement(unpacked.decodeToString())
        val tree = mx.getThreadAllocatedBytes(id) - a
        println("streaming: ${streaming / 1024 / 1024} MB allocated, %.1f ms; full tree: ${tree / 1024 / 1024} MB".format(streamMs))
        assertTrue(streaming * 3 < tree, "streaming $streaming vs tree $tree")
    }

    @Test
    fun `a download that stalls after the headers fails instead of hanging forever`() {
        val release = java.util.concurrent.CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/bazaar") { ex ->
                ex.responseHeaders.add("Content-Encoding", "gzip")
                ex.sendResponseHeaders(200, gz.size.toLong())
                ex.responseBody.write(gz, 0, 100); ex.responseBody.flush()
                release.await(10, java.util.concurrent.TimeUnit.SECONDS) // then stall, like a dead connection
                runCatching { ex.close() }
            }
            executor = java.util.concurrent.Executors.newCachedThreadPool()
            start()
        }
        try {
            val logs = mutableListOf<String>()
            val service = PriceService(
                URI("http://127.0.0.1:${server.address.port}/bazaar"), "AltarTracker-test", { true }, { _, m, _ -> logs += m },
                bodyTimeoutMillis = 1_000,
            )
            val t0 = System.nanoTime()
            assertTrue(!service.fetchOnce())
            val ms = (System.nanoTime() - t0) / 1e6
            assertTrue(ms in 900.0..5_000.0, "gave up after $ms ms")
            assertTrue(logs.last().contains("stalled"), logs.last())
            assertEquals(1, service.consecutiveFailures)
        } finally {
            release.countDown()
            server.stop(0)
        }
    }

    @Test
    fun `downloads with gzip over real HTTP, and counts failures`() {
        var status = 200
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/bazaar") { ex ->
                check(ex.requestHeaders.getFirst("Accept-Encoding") == "gzip")
                if (status == 200) {
                    ex.responseHeaders.add("Content-Encoding", "gzip")
                    ex.sendResponseHeaders(200, gz.size.toLong()); ex.responseBody.use { it.write(gz) }
                } else {
                    ex.sendResponseHeaders(status, -1); ex.close()
                }
            }
            start()
        }
        try {
            val logs = mutableListOf<String>()
            val service = PriceService(URI("http://127.0.0.1:${server.address.port}/bazaar"), "AltarTracker-test", { true }, { _, m, _ -> logs += m })
            assertTrue(service.fetchOnce())
            assertEquals(12, service.snapshot!!.products.size)
            assertTrue(logs.last().contains("gzip"), logs.last())
            status = 503
            repeat(3) { assertTrue(!service.fetchOnce()) }
            assertEquals(3, service.consecutiveFailures)
            assertEquals(12, service.snapshot!!.products.size, "a failure keeps the last good prices")
            status = 200
            assertTrue(service.fetchOnce())
            assertEquals(0, service.consecutiveFailures)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `refresh timing - 2 minutes, 15 s after a failure, 15 minutes after 3 in a row`() {
        assertEquals(120_000, PriceService.nextDelayMillis(true, 0))
        assertEquals(15_000, PriceService.nextDelayMillis(false, 1))
        assertEquals(15_000, PriceService.nextDelayMillis(false, 2))
        assertEquals(900_000, PriceService.nextDelayMillis(false, 3))
        assertEquals(900_000, PriceService.nextDelayMillis(false, 7))
    }

    @Test
    fun `prices older than 10 minutes are stale`() {
        val snap = BazaarSnapshot(0, fetchedAt = 1_000_000, products = emptyMap())
        assertTrue(!snap.isStale(1_000_000 + 9 * 60_000))
        assertTrue(snap.isStale(1_000_000 + 11 * 60_000))
    }
}
