package com.netflixpro.tv.data.remote

import com.netflixpro.tv.BuildConfig
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.data.model.MediaType

object TmdbConfig {
    const val BASE_URL = "https://api.themoviedb.org/3"
    const val IMAGE_BASE_POSTER = "https://image.tmdb.org/t/p/w342"
    const val IMAGE_BASE_BACKDROP = "https://image.tmdb.org/t/p/w1280"
    const val IMAGE_BASE_STILL = "https://image.tmdb.org/t/p/w300"

    val apiKey: String
        get() {
            val fromSecretsPlugin = runCatching { BuildConfig.TMDB_API_KEY }.getOrDefault("").trim()
            val fromCiEnv = runCatching { BuildConfig.CI_TMDB_API_KEY }.getOrDefault("").trim()
            val resolved = fromSecretsPlugin.ifBlank { fromCiEnv }
            return if (resolved.equals("MY_TMDB_API_KEY", ignoreCase = true) ||
                resolved.equals("null", ignoreCase = true)
            ) {
                ""
            } else {
                resolved
            }
        }

    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    fun posterUrl(path: String?): String? =
        path?.takeIf { it.isNotBlank() && it != "null" }?.let {
            if (it.startsWith("http")) it else "$IMAGE_BASE_POSTER$it"
        }

    fun backdropUrl(path: String?): String? =
        path?.takeIf { it.isNotBlank() && it != "null" }?.let {
            if (it.startsWith("http")) it else "$IMAGE_BASE_BACKDROP$it"
        }

    fun stillUrl(path: String?): String? =
        path?.takeIf { it.isNotBlank() && it != "null" }?.let {
            if (it.startsWith("http")) it else "$IMAGE_BASE_STILL$it"
        }
}

object SoapFilter {
    private val SOAP_GENRE_IDS = setOf(10766, 10767, 10763)
    private val REALITY_GENRE_ID = 10764

    private val DAILY_SOAP_TITLE_PATTERNS = listOf(
        "anupamaa", "yeh rishta kya kehlata", "kumkum bhagya", "kundali bhagya",
        "ghum hai kisikey pyaar", "taarak mehta ka ooltah chashmah", "bhagya lakshmi",
        "parineetii", "imlie", "pandya store", "saath nibhaana saathiya",
        "kasautii zindagii kay", "balika vadhu", "diya aur baati", "yeh hai mohabbatein",
        "bade achhe lagte hain", "naagin", "jhanak", "udne ki aasha", "mangal lakshmi",
        "shiv shakti", "bigg boss", "kapil sharma", "khatron ke khiladi", "indian idol",
        "kaun banega crorepati", "splitsvilla", "roadies", "crime patrol", "savdhaan india",
        "telenovela", "daily soap"
    )

    private val DAILY_SOAP_OVERVIEW_HINTS = listOf(
        "daily soap", "saas-bahu", "joint family drama airing",
        "reality television competition", "talk show hosted by", "telenovela"
    )

    fun isSoapShow(
        title: String,
        originalTitle: String = "",
        overview: String = "",
        genreIds: List<Int> = emptyList(),
        originCountry: List<String> = emptyList(),
        originalLanguage: String = "",
        mediaType: MediaType = MediaType.SERIES
    ): Boolean {
        if (mediaType == MediaType.MOVIE) return false
        if (genreIds.any { it in SOAP_GENRE_IDS }) return true

        val isIndian = originCountry.any { it.equals("IN", ignoreCase = true) } ||
            originalLanguage in setOf("hi", "ta", "te", "ml", "kn", "bn", "mr", "gu", "pa")
        if (isIndian && REALITY_GENRE_ID in genreIds) return true

        val combinedTitle = "$title $originalTitle".lowercase()
        if (DAILY_SOAP_TITLE_PATTERNS.any { combinedTitle.contains(it) }) return true

        val lowerOverview = overview.lowercase()
        if (DAILY_SOAP_OVERVIEW_HINTS.any { lowerOverview.contains(it) }) return true

        return false
    }

    fun isSoapShow(item: MediaItem): Boolean = isSoapShow(
        title = item.title,
        originalTitle = item.originalTitle,
        overview = item.overview,
        genreIds = item.genreIds,
        originCountry = item.originCountry,
        originalLanguage = item.originalLanguage,
        mediaType = item.mediaType
    )
}
