package com.netflixpro.tv

import android.app.Application
import android.content.ComponentCallbacks2
import android.os.StatFs
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.netflixpro.tv.data.remote.NetworkClients
import java.io.File
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

class NetflixProTvApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        Thread {
            cleanDiskCaches()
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

    fun cleanDiskCaches() {
        runCatching {
            cacheDir?.listFiles()?.forEach { child ->
                runCatching { child.deleteRecursively() }
            }
            externalCacheDir?.listFiles()?.forEach { child ->
                runCatching { child.deleteRecursively() }
            }
        }
    }

    fun trimAllCaches() {
        runCatching { Coil.imageLoader(this).memoryCache?.clear() }
        NetworkClients.evictIdleConnections()
        cleanDiskCaches()
        trimListeners.forEach { listener -> runCatching { listener() } }
    }

    fun measureInternalStorageSummary(): String = runCatching {
        val cacheBytes = directorySizeBytes(cacheDir) + directorySizeBytes(externalCacheDir)
        val dbDir = getDatabasePath("netflix_pro_tv.db").parentFile
        val dataBytes = directorySizeBytes(filesDir) + directorySizeBytes(dbDir)
        val stat = StatFs(filesDir.path)
        val freeBytes = stat.availableBytes
        "App Data: ${formatBytes(dataBytes)} • Cache: ${formatBytes(cacheBytes)} • TV Free: ${formatBytes(freeBytes)}"
    }.getOrDefault("Internal storage optimized (0 MB image cache)")

    private fun directorySizeBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.listFiles()?.sumOf { directorySizeBytes(it) } ?: 0L
    }

    private fun formatBytes(bytes: Long): String {
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(0.0))
        }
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
