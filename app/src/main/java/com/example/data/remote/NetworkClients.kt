package com.example.data.remote

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Centralized lightweight OkHttpClient pool shared across TMDB, Gist, Xtream, Stalker, Stremio,
 * Coil, and StreamResolver. Uses IPv4-first DNS (prevents Indian broadband IPv6 IPTV stalls),
 * zero HTTP disk cache, and HTTP/1.1 for the Media3 player so Stalker/Xtream VOD Range seeks
 * never trip HTTP/2 stream resets.
 */
object NetworkClients {

    private val ipv4FirstDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            if (addresses.size <= 1) return addresses
            val (v4, other) = addresses.partition { it is Inet4Address }
            return if (v4.isNotEmpty()) v4 + other else addresses
        }
    }

    private val sharedDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 32
        maxRequestsPerHost = 10
    }

    private val sharedConnectionPool = ConnectionPool(
        maxIdleConnections = 4,
        keepAliveDuration = 60,
        timeUnit = TimeUnit.SECONDS
    )

    val sharedHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ipv4FirstDns)
            .dispatcher(sharedDispatcher)
            .connectionPool(sharedConnectionPool)
            .cache(null) // Zero HTTP disk cache on internal storage
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun withTimeouts(
        connectSeconds: Long = 10,
        readSeconds: Long = 14
    ): OkHttpClient = sharedHttpClient.newBuilder()
        .connectTimeout(connectSeconds, TimeUnit.SECONDS)
        .readTimeout(readSeconds, TimeUnit.SECONDS)
        .build()

    /**
     * Lightweight dedicated OkHttpClient for a Media3 player session:
     * - Forces HTTP/1.1 so Stalker/Xtream/nginx VOD servers handle Range seeking reliably.
     * - Uses IPv4-first DNS and fast socket eviction so single-connection IPTV portals
     *   release the previous slot cleanly during seeks and token-refresh reconnects.
     */
    fun createPlayerHttpClient(): OkHttpClient {
        val playerDispatcher = Dispatcher().apply {
            maxRequests = 6
            maxRequestsPerHost = 4
        }
        return OkHttpClient.Builder()
            .dns(ipv4FirstDns)
            .protocols(listOf(Protocol.HTTP_1_1))
            .dispatcher(playerDispatcher)
            .connectionPool(ConnectionPool(2, 20, TimeUnit.SECONDS))
            .cache(null)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun evictIdleConnections() {
        runCatching { sharedConnectionPool.evictAll() }
    }
}
