package com.netflixpro.tv.data.remote

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

object NetworkClients {

    /**
     * IPv4-first DNS resolver for Android TV / Fire TV / Indian broadband routers (JioFiber, Airtel, etc.).
     * Many Android TV ROMs receive broken or slow IPv6 routes from home Wi-Fi routers, causing plain HTTP
     * Xtream IPTV connections to stall on IPv6 until SocketTimeoutException. Sorting IPv4 addresses first
     * while keeping IPv6 as fallback fixes TV-only Xtream timeouts while staying fully IPv6-compatible.
     */
    private val ipv4FirstDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            if (addresses.size <= 1) return addresses
            val (v4, other) = addresses.partition { it is Inet4Address }
            return if (v4.isNotEmpty()) v4 + other else addresses
        }
    }

    private val sharedDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 40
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
            .cache(null)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun withTimeouts(
        connectSeconds: Long = 12,
        readSeconds: Long = 15
    ): OkHttpClient = sharedHttpClient.newBuilder()
        .connectTimeout(connectSeconds, TimeUnit.SECONDS)
        .readTimeout(readSeconds, TimeUnit.SECONDS)
        .build()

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
