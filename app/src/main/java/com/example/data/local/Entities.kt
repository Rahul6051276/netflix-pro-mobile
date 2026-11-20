package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.ContinueWatchingItem
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.SourceEngine

@Entity(tableName = "watchlist")
data class WatchlistEntity(
    @PrimaryKey val id: String,
    val tmdbId: Int?,
    val imdbId: String?,
    val title: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseYear: String,
    val rating: Double,
    val mediaType: String,
    val sourceTag: String,
    val directStreamUrl: String?,
    val directStreamId: String?,
    val directExtension: String?,
    val directPortalUrl: String?,
    val directMac: String?,
    val directXtreamUrl: String?,
    val directXtreamUser: String?,
    val directXtreamPass: String?,
    val addedAt: Long = System.currentTimeMillis()
) {
    fun toMediaItem(): MediaItem = MediaItem(
        id = id,
        tmdbId = tmdbId,
        imdbId = imdbId,
        title = title,
        overview = overview,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        releaseYear = releaseYear,
        rating = rating,
        mediaType = MediaType.fromString(mediaType),
        sourceTag = sourceTag,
        directStreamUrl = directStreamUrl,
        directStreamId = directStreamId,
        directExtension = directExtension,
        directPortalUrl = directPortalUrl,
        directMac = directMac,
        directXtreamUrl = directXtreamUrl,
        directXtreamUser = directXtreamUser,
        directXtreamPass = directXtreamPass
    )

    companion object {
        fun fromMediaItem(item: MediaItem): WatchlistEntity = WatchlistEntity(
            id = item.id,
            tmdbId = item.tmdbId,
            imdbId = item.imdbId,
            title = item.title,
            overview = item.overview,
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            releaseYear = item.releaseYear,
            rating = item.rating,
            mediaType = item.mediaType.apiValue,
            sourceTag = item.sourceTag,
            directStreamUrl = item.directStreamUrl,
            directStreamId = item.directStreamId,
            directExtension = item.directExtension,
            directPortalUrl = item.directPortalUrl,
            directMac = item.directMac,
            directXtreamUrl = item.directXtreamUrl,
            directXtreamUser = item.directXtreamUser,
            directXtreamPass = item.directXtreamPass
        )
    }
}

@Entity(tableName = "continue_watching")
data class ContinueWatchingEntity(
    @PrimaryKey val id: String,
    val tmdbId: Int?,
    val imdbId: String?,
    val title: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseYear: String,
    val rating: Double,
    val mediaType: String,
    val sourceTag: String,
    val directStreamUrl: String?,
    val directStreamId: String?,
    val directExtension: String?,
    val directPortalUrl: String?,
    val directMac: String?,
    val directXtreamUrl: String?,
    val directXtreamUser: String?,
    val directXtreamPass: String?,
    val positionMs: Long,
    val durationMs: Long,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val episodeTitle: String?,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toContinueWatchingItem(): ContinueWatchingItem = ContinueWatchingItem(
        mediaItem = MediaItem(
            id = id,
            tmdbId = tmdbId,
            imdbId = imdbId,
            title = title,
            overview = overview,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            releaseYear = releaseYear,
            rating = rating,
            mediaType = MediaType.fromString(mediaType),
            sourceTag = sourceTag,
            directStreamUrl = directStreamUrl,
            directStreamId = directStreamId,
            directExtension = directExtension,
            directPortalUrl = directPortalUrl,
            directMac = directMac,
            directXtreamUrl = directXtreamUrl,
            directXtreamUser = directXtreamUser,
            directXtreamPass = directXtreamPass
        ),
        positionMs = positionMs,
        durationMs = durationMs,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeTitle = episodeTitle,
        updatedAt = updatedAt
    )
}

@Entity(tableName = "saved_sources")
data class SavedSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val engineType: String, // "XTREAM", "STALKER", "STREMIO"
    val label: String,
    val url: String,
    val username: String = "",
    val password: String = "",
    val macAddress: String = "",
    val deviceId: String = "",
    val deviceId2: String = "",
    val serialNumber: String = "",
    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
) {
    val engine: SourceEngine
        get() = runCatching { SourceEngine.valueOf(engineType) }.getOrDefault(SourceEngine.XTREAM)
}

@Entity(tableName = "catalog_cache")
data class CatalogCacheEntity(
    @PrimaryKey val cacheKey: String,
    val jsonPayload: String,
    val cachedAtMs: Long = System.currentTimeMillis()
)
