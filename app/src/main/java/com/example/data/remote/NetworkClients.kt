package com.example.data.remote

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Centralized lightweight OkHttpClient pool shared across TMDB, Gist, Xtream, Stalker, Stremio,
 * Coil, and StreamResolver. Uses zero HTTP disk cache and a compact connection pool to keep
 * internal storage and RAM usage minimal.
 */
object NetworkClients {

    private val sharedDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 24
        maxRequestsPerHost = 8
    }

    private val sharedConnectionPool = ConnectionPool(
        maxIdleConnections = 4,
        keepAliveDuration = 60,
        timeUnit = TimeUnit.SECONDS
    )

    val sharedHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(sharedDispatcher)
            .connectionPool(sharedConnectionPool)
            .cache(null) // Zero HTTP disk cache on internal storage
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun withTimeouts(
        connectSeconds: Long = 8,
        readSeconds: Long = 12
    ): OkHttpClient = sharedHttpClient.newBuilder()
        .connectTimeout(connectSeconds, TimeUnit.SECONDS)
        .readTimeout(readSeconds, TimeUnit.SECONDS)
        .build()

    /**
     * Lightweight dedicated OkHttpClient for a Media3 player session so all in-flight
     * stream sockets and idle connections can be cancelled & evicted immediately on player exit.
     */
    fun createPlayerHttpClient(): OkHttpClient {
        val playerDispatcher = Dispatcher().apply {
            maxRequests = 6
            maxRequestsPerHost = 4
        }
        return OkHttpClient.Builder()
            .dispatcher(playerDispatcher)
            .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
            .cache(null)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun evictIdleConnections() {
        runCatching { sharedConnectionPool.evictAll() }
    }
}
