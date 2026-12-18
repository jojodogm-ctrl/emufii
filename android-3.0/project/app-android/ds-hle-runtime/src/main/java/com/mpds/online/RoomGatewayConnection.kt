package com.mpds.online

import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal object RoomGatewayConnection {
    internal data class Selection(val client: OkHttpClient, val firstMs: Long?, val secondMs: Long?)

    fun select(base: OkHttpClient, health: Request): Selection {
        val first = measure(base, health)
        if (first != null && first.second <= 70) return Selection(first.first, first.second, null)
        val second = measure(base, health)
        if (second != null && (first == null || second.second + 10 < first.second)) {
            first?.first?.connectionPool?.evictAll()
            return Selection(second.first, first?.second, second.second)
        }
        second?.first?.connectionPool?.evictAll()
        return Selection(first?.first ?: base, first?.second, second?.second)
    }

    private fun measure(base: OkHttpClient, health: Request): Pair<OkHttpClient, Long>? {
        val pool = ConnectionPool(1, 5, TimeUnit.SECONDS)
        var connection: Connection? = null
        var reused = true
        val client = base.newBuilder().connectionPool(pool).protocols(listOf(Protocol.HTTP_1_1))
            .eventListener(object : EventListener() {
                override fun connectionAcquired(call: okhttp3.Call, acquired: Connection) {
                    if (connection != null && connection !== acquired) reused = false
                    connection = acquired
                }
            }).build()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1200)
        var best = Long.MAX_VALUE
        var keep = false
        try {
            repeat(3) { index ->
                val start = System.nanoTime()
                if (start >= deadline) return null
                val call = client.newCall(health)
                call.timeout().deadlineNanoTime(deadline)
                call.execute().use { response ->
                    val body = response.body ?: return null
                    if (response.code != 200 || body.contentLength() !in 1L..4096L) return null
                    body.bytes()
                }
                if (!reused || pool.idleConnectionCount() != 1) return null
                if (index > 0) best = minOf(best, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))
            }
            keep = true
            return client to best
        } catch (_: IOException) {
            return null
        } finally {
            if (!keep) pool.evictAll()
        }
    }
}
