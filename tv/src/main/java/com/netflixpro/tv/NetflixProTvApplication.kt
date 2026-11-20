package com.netflixpro.tv

import android.app.Application
import android.content.ComponentCallbacks2
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.netflixpro.tv.data.remote.NetworkClients
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class NetflixProTvApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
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
                    .maxSizePercent(0.12)
                    .strongReferencesEnabled(true)
                    .weakReferencesEnabled(false)
                    .build()
            }
            .allowRgb565(true)
            .allowHardware(true)
            .bitmapFactoryMaxParallelism(2)
            .respectCacheHeaders(false)
            .crossfade(160)
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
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
