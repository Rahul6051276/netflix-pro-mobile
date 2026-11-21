package com.example.data.remote

import com.example.BuildConfig
import com.example.data.model.MediaItem
import com.example.data.model.MediaType

object TmdbConfig {
    const val BASE_URL = "https://api.themoviedb.org/3"
    const val IMAGE_BASE_POSTER = "https://image.tmdb.org/t/p/w342"
    const val IMAGE_BASE_BACKDROP = "https://image.tmdb.org/t/p/w780"
    const val IMAGE_BASE_STILL = "https://image.tmdb.org/t/p/w300"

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
    // 10766=Soap, 10767=Talk, 10763=News, 10764=Reality, 10762=Kids
    private val SOAP_GENRE_IDS = setOf(10766, 10767, 10763)
    private val INDIAN_BLOCKED_GENRE_IDS = setOf(10764, 10762)

    // Broadcast linear TV networks known for Indian daily soaps / reality serials (never OTT web series)
    val BROADCAST_SOAP_NETWORK_IDS = setOf(
        237,  // StarPlus
        278,  // Colors
        290,  // Zee TV
        285,  // Sony Entertainment Television
        472,  // Sony SAB / SAB TV
        2345, // Star Bharat
        1435, // &TV
        3964, // Dangal TV
        712,  // Life OK
        1043, // Doordarshan / DD National
        610,  // Star One
        2148, // Colors Rishtey
        3127, // Zee Anmol
        1394, // Sony Pal
        1347, // Sahara One
        1069  // Imagine TV
    )

    private val BROADCAST_SOAP_NETWORK_NAMES = listOf(
        "starplus", "star plus", "zee tv", "colors", "sony entertainment television",
        "sony sab", "sab tv", "star bharat", "&tv", "dangal", "doordarshan",
        "dd national", "life ok", "star one", "sony pal", "sahara one", "bindass",
        "sun tv", "star vijay", "zee tamil", "zee telugu", "star maa", "asianet", "mazhavil"
    )

    private val DAILY_SOAP_TITLE_PATTERNS = listOf(
        "anupamaa", "anupama", "yeh rishta kya kehlata", "yeh rishta", "kumkum bhagya",
        "kundali bhagya", "ghum hai kisikey pyaar", "ghum hai kisi ke pyaar",
        "taarak mehta", "bhagya lakshmi", "parineetii", "imlie", "pandya store",
        "saath nibhaana saathiya", "kasautii zindagii", "balika vadhu", "diya aur baati",
        "yeh hai mohabbatein", "yeh hai chahatein", "bade achhe lagte", "naagin",
        "jhanak", "udne ki aasha", "mangal lakshmi", "shiv shakti", "bigg boss",
        "kapil sharma", "khatron ke khiladi", "indian idol", "kaun banega crorepati",
        "shark tank india", "laughter chefs", "splitsvilla", "roadies", "mtv hustle",
        "dance india dance", "super dancer", "jhalak dikhhla jaa", "masterchef india",
        "sa re ga ma pa", "crime patrol", "savdhaan india", "adaalat",
        "bhabiji ghar par hain", "bhabhi ji ghar par", "happu ki ultan paltan",
        "wagle ki duniya", "pushpa impossible", "maddam sir", "tenali rama",
        "baalveer", "aladdin", "radhakrishn", "shrimad ramayan", "ramayan",
        "mahabharat", "devon ke dev", "lakshmi narayan", "veer hanuman",
        "vighnaharta", "sai baba", "karmaphal daata", "sankatmochan", "mahakali",
        "sarabhai vs sarabhai", "khichdi", "lapataganj", "chidiya ghar",
        "jijaji chhat", "may i come in madam", "sajan re", "suhaagan", "vasudha",
        "jagriti", "advocate anjali", "megha barsenge", "suman indori", "noyontara",
        "doree", "barsatein", "katha ankahee", "teri meri doriyaann", "udaariyaan",
        "choti sarrdaarni", "sasural simar", "pavitra rishta", "iss pyaar ko kya naam",
        "qubool hai", "ishqbaaaz", "beyhadh", "bepannaah", "uttaran", "madhubala",
        "saraswatichandra", "jodha akbar", "pyar ka pehla naam", "radha mohan",
        "kaise mujhe tum mil gaye", "rabb se hai dua", "rab se hai dua",
        "main hoon saath tere", "mann sundar", "mann atisundar", "apna time bhi aayega",
        "ram bhavan", "deewaniyat", "binddii", "shaktimaan", "hatim", "son pari",
        "shaka laka boom", "shararat", "dekh bhai dekh", "hum paanch", "office office",
        "kyunki saas bhi kabhi bahu", "kahaani ghar ghar", "kasamh se", "bidaai",
        "pratigya", "yeh un dinon ki baat", "kuch rang pyar ke", "ek hasina thi",
        "naamkarann", "yeh vaada raha", "telenovela", "daily soap",
        "gudiya humari", "kumkum", "patiala babes", "mere dad ki dulhan",
        "ek duuje ke vaaste", "bahu hamari rajni", "chandra nandini", "porus",
        "chandragupta maurya", "ashoka samrat", "chakravartin ashoka",
        "mere sai", "punyashlok ahilyabai", "yeshwantrao", "shivaay",
        "kismat ki lakiro", "kaisa hai yeh rishta", "ganga mai ki betiyan",
        "shravani", "maati se bandhi dor", "dil ko tumse pyaar", "iss ishq ka rabb rakha",
        "jaadu teri nazar", "pocket mein aasmaan", "tum se tum tak", "saru",
        "parineeti", "apnapan", "sapnon ki chhalaang", "kavya - ek jazbaa",
        "jubilee talkies", "mehendi wala ghar", "pukaar - dil se dil tak"
    )

    private val SHORT_SERIAL_REGEX = Regex(
        "(?:^|\\b)(?:c\\.?i\\.?d\\.?|f\\.?i\\.?r\\.?|kbc|tmkoc|yrkkh)(?:\\b|$)",
        RegexOption.IGNORE_CASE
    )

    private val DAILY_SOAP_OVERVIEW_HINTS = listOf(
        "daily soap", "saas-bahu", "joint family drama", "telenovela", "soap opera",
        "reality television", "reality show", "quiz show", "talk show", "chat show",
        "stand-up comedy show", "mythological television", "indian television soap",
        "hindi-language television drama series", "indian television drama series",
        "starplus", "star plus", "zee tv", "colors tv", "sony sab", "sab tv",
        "sony entertainment television", "dangal tv", "&tv", "star bharat",
        "airs monday", "aired on star", "aired on zee", "aired on colors", "aired on sony"
    )

    fun isSoapShow(
        title: String,
        originalTitle: String = "",
        overview: String = "",
        genreIds: List<Int> = emptyList(),
        originCountry: List<String> = emptyList(),
        originalLanguage: String = "",
        mediaType: MediaType = MediaType.SERIES,
        strictIndianWebSeriesOnly: Boolean = false
    ): Boolean {
        if (mediaType == MediaType.MOVIE) return false
        if (genreIds.any { it in SOAP_GENRE_IDS }) return true

        val isIndian = originCountry.any { it.equals("IN", ignoreCase = true) } ||
            originalLanguage in setOf("hi", "ta", "te", "ml", "kn", "bn", "mr", "gu", "pa")
        if (isIndian && genreIds.any { it in INDIAN_BLOCKED_GENRE_IDS }) return true

        // In strict Indian Web Series rows (e.g. Top 10 Hindi Web Series), pure Family (10751)
        // TV serials without Crime/Mystery/Action/Sci-Fi/Thriller genres are almost always daily soaps.
        if (strictIndianWebSeriesOnly && isIndian && 10751 in genreIds) {
            val hasWebSeriesGenre = genreIds.any { it in setOf(80, 9648, 10759, 10765, 10768) }
            if (!hasWebSeriesGenre) return true
        }

        val combinedTitle = "$title $originalTitle".lowercase()
        if (DAILY_SOAP_TITLE_PATTERNS.any { combinedTitle.contains(it) }) return true
        if (isIndian && (SHORT_SERIAL_REGEX.containsMatchIn(title) || SHORT_SERIAL_REGEX.containsMatchIn(originalTitle))) {
            return true
        }

        val lowerOverview = overview.lowercase()
        if (DAILY_SOAP_OVERVIEW_HINTS.any { lowerOverview.contains(it) }) return true

        return false
    }

    fun isBroadcastSerialDetails(
        networkIds: List<Int>,
        networkNames: List<String>,
        numberOfEpisodes: Int,
        tvType: String = ""
    ): Boolean {
        val lowerType = tvType.trim().lowercase()
        if (lowerType in setOf("talk show", "reality", "news", "documentary")) return true
        // Indian daily soaps typically have 100–4,000+ episodes; OTT web series rarely exceed 60–75 episodes.
        if (numberOfEpisodes >= 75) return true
        if (networkIds.any { it in BROADCAST_SOAP_NETWORK_IDS }) return true
        if (networkNames.any { n ->
                val l = n.lowercase()
                BROADCAST_SOAP_NETWORK_NAMES.any { soapNet -> l.contains(soapNet) }
            }
        ) {
            return true
        }
        return false
    }

    fun isSoapShow(item: MediaItem, strictIndianWebSeriesOnly: Boolean = false): Boolean = isSoapShow(
        title = item.title,
        originalTitle = item.originalTitle,
        overview = item.overview,
        genreIds = item.genreIds,
        originCountry = item.originCountry,
        originalLanguage = item.originalLanguage,
        mediaType = item.mediaType,
        strictIndianWebSeriesOnly = strictIndianWebSeriesOnly
    )
}
