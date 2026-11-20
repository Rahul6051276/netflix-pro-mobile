package com.example.data.remote

import com.example.BuildConfig
import com.example.data.model.MediaItem
import com.example.data.model.MediaType

object TmdbConfig {
    const val BASE_URL = "https://api.themoviedb.org/3"
    const val IMAGE_BASE_POSTER = "https://image.tmdb.org/t/p/w500"
    const val IMAGE_BASE_BACKDROP = "https://image.tmdb.org/t/p/w780"
    const val IMAGE_BASE_STILL = "https://image.tmdb.org/t/p/w500"

    /**
     * Reads TMDB_API_KEY injected via Secrets Gradle Plugin (.env) or GitHub Actions CI env var.
     * Never hardcoded in source code; safely returns empty string if unconfigured.
     */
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

/**
 * Daily Soap / TV Serial Filter (isSoapShow) preserving Netflix Pro's curated OTT web series feed.
 */
object SoapFilter {
    private val SOAP_GENRE_IDS = setOf(
        10766, // Soap
        10767, // Talk
        10763  // News
    )

    private val REALITY_GENRE_ID = 10764

    private val DAILY_SOAP_TITLE_PATTERNS = listOf(
        "anupamaa",
        "yeh rishta kya kehlata",
        "kumkum bhagya",
        "kundali bhagya",
        "ghum hai kisikey pyaar",
        "taarak mehta ka ooltah chashmah",
        "bhagya lakshmi",
        "parineetii",
        "imlie",
        "pandya store",
        "saath nibhaana saathiya",
        "kasautii zindagii kay",
        "balika vadhu",
        "diya aur baati",
        "yeh hai mohabbatein",
        "bade achhe lagte hain",
        "naagin",
        "jhanak",
        "udne ki aasha",
        "mangal lakshmi",
        "shiv shakti",
        "bigg boss",
        "kapil sharma",
        "khatron ke khiladi",
        "indian idol",
        "kaun banega crorepati",
        "splitsvilla",
        "roadies",
        "crime patrol",
        "savdhaan india",
        "telenovela",
        "daily soap"
    )

    private val DAILY_SOAP_OVERVIEW_HINTS = listOf(
        "daily soap",
        "saas-bahu",
        "joint family drama airing",
        "reality television competition",
        "talk show hosted by",
        "telenovela"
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

        // 1. Explicit TMDB Soap / Talk / News genres
        if (genreIds.any { it in SOAP_GENRE_IDS }) return true

        // 2. Indian regional reality TV / daily broadcasts
        val isIndian = originCountry.any { it.equals("IN", ignoreCase = true) } ||
            originalLanguage in setOf("hi", "ta", "te", "ml", "kn", "bn", "mr", "gu", "pa")
        if (isIndian && REALITY_GENRE_ID in genreIds) return true

        // 3. Known daily serial title matching
        val combinedTitle = "$title $originalTitle".lowercase()
        if (DAILY_SOAP_TITLE_PATTERNS.any { combinedTitle.contains(it) }) return true

        // 4. Overview hints for daily soaps / telenovelas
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
