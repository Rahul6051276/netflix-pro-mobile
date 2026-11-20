package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.example.data.remote.NetworkClients
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Lightweight Application class configuring Coil with:
 * - Zero disk image cache on internal storage (diskCache = null, CachePolicy.DISABLED)
 * - Strictly bounded RAM image cache (10% of heap max) with RGB_565 half-memory bitmaps
 * - Automatic memory trimming under OS memory pressure
 */
class NetflixProApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // Remove any legacy Coil disk cache directory if present from previous installs
        Thread {
            runCatching {
                val legacyImageCache = File(cacheDir, "image_cache")
                if (legacyImageCache.exists()) {
                    legacyImageCache.deleteRecursively()
                }
            }
        }.start()
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { NetworkClients.sharedHttpClient }
            .diskCache(null)
            .diskCachePolicy(CachePolicy.DISABLED)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.10) // Strictly bounded to 10% of app RAM
                    .strongReferencesEnabled(true)
                    .weakReferencesEnabled(false)
                    .build()
            }
            .allowRgb565(true) // Half RAM per bitmap (2 bytes/px instead of 4)
            .allowHardware(true)
            .bitmapFactoryMaxParallelism(2) // Prevent decode burst RAM spikes
            .respectCacheHeaders(false)
            .crossfade(180)
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            trimAllCaches()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        trimAllCaches()
    }

    fun trimAllCaches() {
        runCatching { Coil.imageLoader(this).memoryCache?.clear() }
        NetworkClients.evictIdleConnections()
        trimListeners.forEach { listener -> runCatching { listener() } }
    }

    companion object {
        private val trimListeners = CopyOnWriteArrayList<() -> Unit>()

        fun registerMemoryTrimListener(listener: () -> Unit) {
            trimListeners.addIfAbsent(listener)
        }

        fun unregisterMemoryTrimListener(listener: () -> Unit) {
            trimListeners.remove(listener)
        }
    }
}
