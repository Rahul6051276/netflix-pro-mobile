package com.netflixpro.tv.data.model

enum class MediaType(val apiValue: String, val label: String) {
    MOVIE("movie", "Movie"),
    SERIES("tv", "Web Series");

    companion object {
        fun fromString(raw: String?): MediaType =
            if (raw.equals("tv", ignoreCase = true) || raw.equals("series", ignoreCase = true)) {
                SERIES
            } else {
                MOVIE
            }
    }
}

data class MediaItem(
    val id: String,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val title: String,
    val originalTitle: String = title,
    val overview: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val releaseYear: String = "",
    val rating: Double = 0.0,
    val mediaType: MediaType = MediaType.MOVIE,
    val genreIds: List<Int> = emptyList(),
    val originalLanguage: String = "en",
    val originCountry: List<String> = emptyList(),
    val sourceTag: String = "TMDB",
    val directStreamUrl: String? = null,
    val directSourceId: String? = null,
    val directStreamId: String? = null,
    val directExtension: String? = null,
    val directHeaders: Map<String, String> = emptyMap(),
    val directPortalUrl: String? = null,
    val directMac: String? = null,
    val directDeviceId: String? = null,
    val directDeviceId2: String? = null,
    val directSerialNumber: String? = null,
    val directXtreamUrl: String? = null,
    val directXtreamUser: String? = null,
    val directXtreamPass: String? = null
) {
    val matchPercent: Int
        get() = ((rating.coerceIn(5.0, 9.8) / 10.0) * 100).toInt().coerceIn(68, 99)

    val formattedRating: String
        get() = if (rating > 0.0) String.format(java.util.Locale.US, "%.1f", rating) else "HD"
}

data class EpisodeInfo(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val overview: String = "",
    val stillUrl: String? = null,
    val runtimeMinutes: Int = 0,
    val airDate: String = "",
    val directStreamUrl: String? = null,
    val directStreamId: String? = null,
    val directExtension: String? = null
)

data class SeasonInfo(
    val seasonNumber: Int,
    val name: String,
    val episodeCount: Int,
    val posterUrl: String? = null
)

data class MediaDetails(
    val item: MediaItem,
    val imdbId: String? = item.imdbId,
    val runtimeMinutes: Int = 0,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val tagline: String = "",
    val seasons: List<SeasonInfo> = emptyList(),
    val directEpisodesBySeason: Map<Int, List<EpisodeInfo>> = emptyMap()
)

enum class CatalogRowStyle {
    STANDARD_POSTER,
    SPOTLIGHT_TALL,
    CINEMA_WIDE,
    TOP_10_NUMBERED
}

data class CatalogRow(
    val id: String,
    val title: String,
    val items: List<MediaItem>,
    val categoryKey: String = id,
    val style: CatalogRowStyle = CatalogRowStyle.STANDARD_POSTER,
    val eyebrow: String? = null,
    val showNewBadge: Boolean = false
)

data class ContinueWatchingItem(
    val mediaItem: MediaItem,
    val positionMs: Long,
    val durationMs: Long,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0.02f, 0.98f) else 0.1f
}

data class LiveTvChannel(
    val id: String,
    val name: String,
    val number: String = "",
    val categoryId: String = "",
    val categoryName: String = "Live TV",
    val logoUrl: String? = null,
    val streamUrl: String = "",
    val fallbackStreamUrl: String? = null,
    val engine: SourceEngine = SourceEngine.XTREAM,
    val sourceName: String = "",
    val headers: Map<String, String> = emptyMap(),
    val stalkerPortal: StalkerPortalConfig? = null,
    val stalkerCmd: String? = null
)

data class LiveTvCategory(
    val id: String,
    val name: String,
    val channels: List<LiveTvChannel>
)

data class OttPlatform(
    val id: Int,
    val name: String,
    val shortBadge: String,
    val accentHex: Long,
    val region: String = "IN"
)

data class GenreCategory(
    val id: Int,
    val tvGenreId: Int,
    val name: String,
    val accentHex: Long
)

enum class SortOption(val label: String) {
    POPULAR("Most Popular"),
    LATEST("Latest Releases"),
    TOP_RATED("Top Rated")
}

object CatalogTaxonomy {
    val ottPlatforms = listOf(
        OttPlatform(8, "Netflix", "N", 0xFFE50914),
        OttPlatform(119, "Prime Video", "PRIME", 0xFF00A8E1),
        OttPlatform(122, "Disney+ Hotstar", "D+", 0xFF1F4E9E),
        OttPlatform(220, "JioCinema", "JIO", 0xFFD9008D),
        OttPlatform(237, "SonyLIV", "LIV", 0xFF00B4D8),
        OttPlatform(232, "ZEE5", "Z5", 0xFF8230C6),
        OttPlatform(515, "MX Player", "MX", 0xFF1D4ED8),
        OttPlatform(350, "Apple TV+", "TV+", 0xFF52525B),
        OttPlatform(1899, "Max / HBO", "MAX", 0xFF002BE7, region = "US")
    )

    val genres = listOf(
        GenreCategory(28, 10759, "Action", 0xFFE50914),
        GenreCategory(53, 9648, "Thriller", 0xFFD97706),
        GenreCategory(35, 35, "Comedy", 0xFF10B981),
        GenreCategory(878, 10765, "Sci-Fi", 0xFF3B82F6),
        GenreCategory(80, 80, "Crime", 0xFFDC2626),
        GenreCategory(18, 18, "Drama", 0xFF8B5CF6),
        GenreCategory(10749, 18, "Romance", 0xFFEC4899),
        GenreCategory(27, 9648, "Horror", 0xFF991B1B),
        GenreCategory(16, 16, "Anime", 0xFF06B6D4),
        GenreCategory(99, 99, "Documentary", 0xFF6366F1)
    )

    private val genreMap = mapOf(
        28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy",
        80 to "Crime", 99 to "Documentary", 18 to "Drama", 10751 to "Family",
        14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
        9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi", 53 to "Thriller",
        10752 to "War", 37 to "Western", 10759 to "Action & Adventure",
        10765 to "Sci-Fi & Fantasy"
    )

    fun namesFor(ids: List<Int>): List<String> = ids.mapNotNull { genreMap[it] }.distinct().take(3)
}
