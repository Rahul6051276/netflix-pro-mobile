package com.example.data.remote

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Redirect-caching Media3 DataSource wrapper specifically engineered for Stalker / Ministra /
 * XUI.ONE / Xtream-UI portals.
 *
 * Why this is critical for seeking:
 * Many Stalker portals return a load-balancer URL containing a single-use `play_token`
 * (e.g. `http://portal/play/movie.php?...&play_token=XYZ`) which responds with HTTP 302
 * to a direct edge media URL (`http://edge7/movie/sess123/456.mp4`).
 * On initial open, OkHttp follows the 302 and plays smoothly, consuming `play_token`.
 * When the user seeks forward, Media3 opens a NEW Range request to the original `MediaItem` URI;
 * hitting the consumed `play_token` URL again causes HTTP 403/404 ("Source failed").
 *
 * This wrapper captures the final redirected URI from the initial live playback response
 * (ZERO extra probe requests) and transparently routes subsequent Range seeks to the
 * edge media URL. If that cached edge URL ever fails (e.g. expired), the cache entry is
 * evicted immediately and falls back cleanly.
 */
@OptIn(UnstableApi::class)
class RedirectCachingDataSource private constructor(
    private val delegate: HttpDataSource,
    private val redirectMap: ConcurrentHashMap<String, Uri>
) : HttpDataSource {

    override fun addTransferListener(transferListener: TransferListener) {
        delegate.addTransferListener(transferListener)
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun open(dataSpec: DataSpec): Long {
        val originalKey = dataSpec.uri.toString()
        val cachedTarget = redirectMap[originalKey]

        if (cachedTarget != null && cachedTarget != dataSpec.uri) {
            val rewrittenSpec = dataSpec.buildUpon().setUri(cachedTarget).build()
            try {
                val len = delegate.open(rewrittenSpec)
                captureRedirect(originalKey)
                return len
            } catch (e: HttpDataSource.HttpDataSourceException) {
                // Cached edge URL failed (e.g. expired) -> evict and retry original once
                redirectMap.remove(originalKey)
                runCatching { delegate.close() }
                val len = delegate.open(dataSpec)
                captureRedirect(originalKey)
                return len
            }
        }

        val len = delegate.open(dataSpec)
        captureRedirect(originalKey)
        return len
    }

    private fun captureRedirect(originalKey: String) {
        val resolved = delegate.uri ?: return
        val resolvedStr = resolved.toString()
        if (resolvedStr.isNotBlank() &&
            resolvedStr != originalKey &&
            (resolvedStr.startsWith("http://", ignoreCase = true) ||
                resolvedStr.startsWith("https://", ignoreCase = true))
        ) {
            redirectMap[originalKey] = resolved
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate.read(buffer, offset, length)

    override fun getUri(): Uri? = delegate.uri

    override fun getResponseCode(): Int = delegate.responseCode

    override fun getResponseHeaders(): MutableMap<String, MutableList<String>> =
        delegate.responseHeaders

    override fun setRequestProperty(name: String, value: String) {
        delegate.setRequestProperty(name, value)
    }

    override fun clearRequestProperty(name: String) {
        delegate.clearRequestProperty(name)
    }

    override fun clearAllRequestProperties() {
        delegate.clearAllRequestProperties()
    }

    @Throws(HttpDataSource.HttpDataSourceException::class)
    override fun close() {
        delegate.close()
    }

    class Factory(
        private val okHttpFactory: OkHttpDataSource.Factory
    ) : DataSource.Factory {
        private val redirectMap = ConcurrentHashMap<String, Uri>()

        fun setDefaultRequestProperties(headers: Map<String, String>) {
            okHttpFactory.setDefaultRequestProperties(headers)
        }

        fun clearRedirects() {
            redirectMap.clear()
        }

        override fun createDataSource(): DataSource {
            return RedirectCachingDataSource(
                delegate = okHttpFactory.createDataSource(),
                redirectMap = redirectMap
            )
        }
    }
}
