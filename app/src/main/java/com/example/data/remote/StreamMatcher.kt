package com.example.data.remote

import com.example.data.model.ResolvedStream
import com.example.data.model.SourceEngine
import kotlin.math.abs

/**
 * High-accuracy title + release year + TMDB ID normalization & fuzzy/alias matcher
 * for Stalker Portal VOD/Series and Xtream IPTV catalogs, with strict Hindi & Hindi Dubbed detection.
 */
object StreamMatcher {

    private val leadingProviderPrefixRegex = Regex(
        "^\\s*(?:\\[[A-Za-z0-9\\s+._-]{1,18}]\\s*|(?:IN|IND|HI|HIN|EN|ENG|US|UK|4K|UHD|FHD|HD|NF|AMZ|PRIME|HOTSTAR|JIO|ZEE5|SONY|BOLLY|BOLLYWOOD|SOUTH|HOLLYWOOD|DUAL|MULTI|HINDI|TAMIL|TELUGU|MALAYALAM|KANNADA|VOD|MOVIES|SERIES)\\s*[-|:>]+\\s*)+",
        RegexOption.IGNORE_CASE
    )

    private val bracketNoiseRegex = Regex(
        "[\\(\\[\\{][^\\)\\]\\}]*(?:hindi|hin|dub|dubbed|dual|multi|audio|eng|english|tam|tamil|tel|telugu|mal|malayalam|kan|kannada|4k|uhd|2160p|1080p|720p|480p|fhd|hd|cam|hdcam|web[-\\s]?dl|webrip|bluray|brrip|dvdrip|hevc|x264|x265|hdr|uncut|extended|remastered|nf|amzn|esub|msub|sub|subbed|(?:19|20)\\d{2})[^\\)\\]\\}]*[\\)\\]\\}]",
        RegexOption.IGNORE_CASE
    )

    private val inlineQualityLanguageRegex = Regex(
        "\\b(?:hindi\\s*dubbed|hindi\\s*dub|dual\\s*audio|multi\\s*audio|hindi|dubbed|2160p|1080p|720p|480p|4k|uhd|fhd|web[-\\s]?dl|webrip|bluray|brrip|hdrip|hdcam|hevc|x264|x265|10bit|ddp5\\.1|esub|uncut|extended)\\b",
        RegexOption.IGNORE_CASE
    )

    private val yearRegex = Regex("\\b((?:19|20)\\d{2})\\b")

    private val sequelNumberRegex = Regex("\\b(?:part\\s*|chapter\\s*|vol\\.?\\s*|volume\\s*)?(\\d+|ii|iii|iv|v)\\b", RegexOption.IGNORE_CASE)

    private val hindiDubbedRegex = Regex(
        "\\b(hindi\\s*dubbed|hindi\\s*dub|hin\\s*dub|in\\s*hindi|south\\s*hindi|hollywood\\s*hindi|dubbed\\s*hindi|hindi\\s*audio|dubbed)\\b",
        RegexOption.IGNORE_CASE
    )
    private val hindiRegex = Regex(
        "\\b(hindi|hin|bollywood|bwood|ind\\s*hindi|desiflix|indian\\s*web)\\b",
        RegexOption.IGNORE_CASE
    )
    private val dualMultiRegex = Regex(
        "\\b(dual\\s*audio|multi\\s*audio|dual|multi)\\b",
        RegexOption.IGNORE_CASE
    )
    private val englishRegex = Regex("\\b(eng|english|hollywood)\\b", RegexOption.IGNORE_CASE)

    /**
     * Extracts clean canonical title without IPTV/Stalker provider prefixes, language/quality tags, or year suffixes.
     */
    fun cleanTitle(raw: String): String {
        var text = raw.trim()
        text = leadingProviderPrefixRegex.replace(text, " ")
        text = bracketNoiseRegex.replace(text, " ")
        text = inlineQualityLanguageRegex.replace(text, " ")
        text = yearRegex.replace(text, " ")
        text = text.replace("&", " and ")
            .replace("’", "'")
            .replace("'", "")
            .replace(Regex("[^a-zA-Z0-9\\s]"), " ")
        text = normalizeRomanAndNumbers(text)
        return text.lowercase().replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Generates normalized search/match aliases for a TMDB movie/series title
     * (full title, original title, base title before colon/hyphen, and without leading "The ").
     */
    fun buildTargetAliases(title: String, originalTitle: String): List<String> {
        val rawVariants = buildList {
            add(title)
            if (originalTitle.isNotBlank() && !originalTitle.equals(title, ignoreCase = true)) {
                add(originalTitle)
            }
            if (title.contains(":")) add(title.substringBefore(":"))
            if (title.contains(" - ")) add(title.substringBefore(" - "))
            if (originalTitle.contains(":")) add(originalTitle.substringBefore(":"))
        }
        return rawVariants
            .map { cleanTitle(it) }
            .flatMap { cleaned ->
                if (cleaned.startsWith("the ")) listOf(cleaned, cleaned.removePrefix("the ").trim())
                else listOf(cleaned)
            }
            .filter { it.length >= 2 }
            .distinct()
    }

    /**
     * Generates optimal search queries for Stalker Portal `search=` parameter
     * (primary clean title, base title before colon, and original title if Latin script).
     */
    fun buildPortalSearchQueries(title: String, originalTitle: String): List<String> {
        val list = mutableListOf<String>()
        val primary = title.replace(Regex("[^a-zA-Z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        if (primary.length >= 2) list.add(primary)
        if (title.contains(":")) {
            val beforeColon = title.substringBefore(":")
                .replace(Regex("[^a-zA-Z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (beforeColon.length >= 3) list.add(beforeColon)
        }
        val origAscii = originalTitle.replace(Regex("[^a-zA-Z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        if (origAscii.length >= 3 && !origAscii.equals(primary, ignoreCase = true)) {
            list.add(origAscii)
        }
        return list.distinct().take(3)
    }

    fun extractYear(raw: String): String = yearRegex.find(raw)?.groupValues?.getOrNull(1).orEmpty()

    /**
     * Strict + smart confidence scorer (0..100). Returns >= 72 ONLY for genuine matches.
     * Prevents false-positive sequel mismatches (e.g., "Pushpa" vs "Pushpa 2") and mismatched release years.
     */
    fun scoreCandidate(
        candidateRawName: String,
        candidateYear: String = "",
        candidateTmdbId: Int? = null,
        targetTitle: String,
        targetOriginalTitle: String = targetTitle,
        targetYear: String = "",
        targetTmdbId: Int? = null
    ): Int {
        // 1. Exact TMDB ID match is 100% authoritative
        if (targetTmdbId != null && candidateTmdbId != null && targetTmdbId == candidateTmdbId) {
            return 100
        }

        val candClean = cleanTitle(candidateRawName)
        if (candClean.isBlank()) return 0

        val candYearNum = candidateYear.take(4).toIntOrNull()
            ?: extractYear(candidateRawName).toIntOrNull()
        val targetYearNum = targetYear.take(4).toIntOrNull()

        // Year mismatch guard: reject if both years are known and differ by more than 1 year
        if (candYearNum != null && targetYearNum != null && abs(candYearNum - targetYearNum) > 1) {
            return 0
        }

        val yearBonus = if (candYearNum != null && targetYearNum != null && candYearNum == targetYearNum) 8 else 0
        val aliases = buildTargetAliases(targetTitle, targetOriginalTitle)
        if (aliases.isEmpty()) return 0

        val targetPrimary = aliases.first()
        val targetSequelToken = extractSequelNumber(targetPrimary)
        val candSequelToken = extractSequelNumber(candClean)

        // Prevent sequel mismatches (e.g., target "Pushpa 2" must NOT match "Pushpa" and vice versa)
        if (targetSequelToken != candSequelToken) {
            // Allow only if one alias explicitly matches exact string
            if (candClean !in aliases) return 0
        }

        var bestScore = 0
        for ((idx, alias) in aliases.withIndex()) {
            val aliasPenalty = if (idx == 0) 0 else 4

            // Exact normalized match
            if (candClean == alias) {
                bestScore = maxOf(bestScore, (96 - aliasPenalty + yearBonus).coerceAtMost(99))
                continue
            }

            // Candidate contains exact alias as full word phrase (e.g., "jawan extended cut" vs "jawan")
            val aliasTokens = alias.split(" ").filter { it.isNotBlank() }
            val candTokens = candClean.split(" ").filter { it.isNotBlank() }
            if (aliasTokens.isEmpty() || candTokens.isEmpty()) continue

            val intersection = aliasTokens.intersect(candTokens.toSet()).size
            val union = (aliasTokens + candTokens).toSet().size
            val jaccard = intersection.toDouble() / union.toDouble()
            val recall = intersection.toDouble() / aliasTokens.size.toDouble()
            val precision = intersection.toDouble() / candTokens.size.toDouble()

            // For single-word titles (like "Jawan", "Animal", "Leo", "Kalki"), enforce strict precision!
            if (aliasTokens.size == 1) {
                val word = aliasTokens.first()
                if (word.length <= 3) {
                    // Ultra-short titles ("RRR", "Leo") require exact token match AND either exact length or matching year
                    if (candTokens.size == 1 && candTokens.first() == word) {
                        bestScore = maxOf(bestScore, (95 - aliasPenalty + yearBonus).coerceAtMost(99))
                    } else if (candTokens.first() == word && yearBonus > 0 && candTokens.size <= 3) {
                        bestScore = maxOf(bestScore, 84 - aliasPenalty)
                    }
                } else {
                    if (candTokens.contains(word) && precision >= 0.5) {
                        val score = (80 + (precision * 12).toInt() + yearBonus - aliasPenalty).coerceAtMost(95)
                        bestScore = maxOf(bestScore, score)
                    } else if (candTokens.size == 1 && levenshtein(word, candTokens.first()) <= 1) {
                        bestScore = maxOf(bestScore, 88 - aliasPenalty + yearBonus)
                    }
                }
                continue
            }

            // Multi-word titles
            if (recall >= 0.99 && precision >= 0.60) {
                val score = (84 + (jaccard * 10).toInt() + yearBonus - aliasPenalty).coerceAtMost(97)
                bestScore = maxOf(bestScore, score)
            } else if (jaccard >= 0.70) {
                val score = (74 + (jaccard * 16).toInt() + yearBonus - aliasPenalty).coerceAtMost(93)
                bestScore = maxOf(bestScore, score)
            } else if (recall >= 0.80 && yearBonus > 0 && precision >= 0.50) {
                bestScore = maxOf(bestScore, (76 + yearBonus - aliasPenalty).coerceAtMost(90))
            } else {
                // Close spelling typo tolerance (e.g. "Kalki 2898 A D" vs "Kalki 2898 AD")
                val dist = levenshtein(alias.replace(" ", ""), candClean.replace(" ", ""))
                val maxLen = maxOf(alias.length, candClean.length).coerceAtLeast(1)
                val similarity = 1.0 - (dist.toDouble() / maxLen.toDouble())
                if (similarity >= 0.86) {
                    bestScore = maxOf(bestScore, (78 + (similarity * 14).toInt() + yearBonus - aliasPenalty).coerceAtMost(94))
                }
            }
        }

        return bestScore
    }

    /**
     * Evaluates strict content-aware Hindi / Hindi Dubbed / Dual / Multi priority across BOTH
     * stream title and portal category name:
     * - Hindi (`hi`) content: prioritize Hindi streams first.
     * - English/Hollywood (`en`) & South Indian (`te`, `ta`, `ml`, `kn`) content:
     *   prioritize Hindi Dubbed first, then Hindi / Dual / Multi, keeping original/non-Hindi as fallback.
     */
    fun buildScoredStream(
        id: String,
        rawTitle: String,
        url: String,
        engine: SourceEngine,
        sourceName: String,
        categoryName: String = "",
        matchScore: Int = 85,
        headers: Map<String, String> = emptyMap(),
        subtitleUrls: List<String> = emptyList(),
        preferHindi: Boolean = true,
        originalLanguage: String = ""
    ): ResolvedStream {
        val combinedMeta = "$rawTitle $categoryName $url $sourceName"
        val lower = combinedMeta.lowercase()

        val quality = when {
            lower.contains("2160") || lower.contains("4k") || lower.contains("uhd") -> "4K"
            lower.contains("1080") || lower.contains("fhd") -> "1080p"
            lower.contains("720") -> "720p"
            lower.contains("480") || lower.contains("sd") -> "480p"
            else -> "HD"
        }

        val hasHindiDubbed = hindiDubbedRegex.containsMatchIn(combinedMeta)
        val hasHindi = hindiRegex.containsMatchIn(combinedMeta)
        val hasDualOrMulti = dualMultiRegex.containsMatchIn(combinedMeta)
        val isHindiPriority = hasHindiDubbed || hasHindi || hasDualOrMulti

        val origLang = originalLanguage.trim().lowercase()
        val isForeignOrSouth = origLang in setOf("en", "te", "ta", "ml", "kn")
        val isHindiOriginal = origLang == "hi"

        val languageLabel = when {
            hasHindiDubbed -> "Hindi Dubbed"
            hasHindi && hasDualOrMulti -> "Hindi / Dual"
            hasHindi -> if (isForeignOrSouth) "Hindi Dubbed" else "Hindi"
            hasDualOrMulti -> "Dual / Multi"
            englishRegex.containsMatchIn(combinedMeta) -> "English"
            else -> "Global"
        }

        var score = matchScore * 4 // High weight for exact title/year/TMDB match

        // Strict content-aware Hindi / Hindi Dubbed / Dual / Multi priority
        if (preferHindi) {
            score += when {
                isForeignOrSouth -> when {
                    hasHindiDubbed -> 920
                    hasHindi && hasDualOrMulti -> 860
                    hasHindi -> 800
                    hasDualOrMulti -> 640
                    else -> 0
                }
                isHindiOriginal -> when {
                    hasHindi || hasHindiDubbed -> 880
                    hasDualOrMulti -> 660
                    else -> 0
                }
                else -> when {
                    hasHindiDubbed -> 860
                    hasHindi && hasDualOrMulti -> 820
                    hasHindi -> 760
                    hasDualOrMulti -> 580
                    else -> 0
                }
            }
        }

        // Prioritize Stalker Portals & Xtream IPTV VOD/Series first, then Stremio
        score += when (engine) {
            SourceEngine.STALKER -> 240
            SourceEngine.XTREAM -> 230
            SourceEngine.CLOUD -> 180
            SourceEngine.STREMIO -> 120
        }

        // Video resolution tier
        score += when (quality) {
            "4K" -> 110
            "1080p" -> 95
            "720p" -> 70
            "HD" -> 60
            else -> 30
        }

        if (url.contains(".m3u8", ignoreCase = true) ||
            url.contains(".mp4", ignoreCase = true) ||
            url.contains(".mkv", ignoreCase = true)
        ) {
            score += 35
        }

        val displayTitle = rawTitle.replace("\n", " • ").replace(Regex("\\s+"), " ").trim()
        val displaySource = if (categoryName.isNotBlank()) "$sourceName • $categoryName" else sourceName

        return ResolvedStream(
            id = id,
            title = displayTitle.ifBlank { "$sourceName Stream" },
            url = url,
            engine = engine,
            sourceName = displaySource,
            quality = quality,
            languageLabel = languageLabel,
            categoryName = categoryName,
            isHindiPriority = isHindiPriority,
            matchScore = matchScore,
            priorityScore = score,
            headers = headers,
            subtitleUrls = subtitleUrls
        )
    }

    private fun normalizeRomanAndNumbers(input: String): String {
        return input
            .replace(Regex("\\bpart\\s+one\\b", RegexOption.IGNORE_CASE), "1")
            .replace(Regex("\\bpart\\s+two\\b", RegexOption.IGNORE_CASE), "2")
            .replace(Regex("\\bpart\\s+three\\b", RegexOption.IGNORE_CASE), "3")
            .replace(Regex("\\bchapter\\s+one\\b", RegexOption.IGNORE_CASE), "1")
            .replace(Regex("\\bchapter\\s+two\\b", RegexOption.IGNORE_CASE), "2")
            .replace(Regex("\\b(?:part|chapter)\\s+(\\d+)\\b", RegexOption.IGNORE_CASE), "$1")
            .replace(Regex("\\bii\\b", RegexOption.IGNORE_CASE), "2")
            .replace(Regex("\\biii\\b", RegexOption.IGNORE_CASE), "3")
            .replace(Regex("\\biv\\b", RegexOption.IGNORE_CASE), "4")
    }

    private fun extractSequelNumber(cleaned: String): String {
        val matches = sequelNumberRegex.findAll(cleaned)
            .map { it.groupValues[1].lowercase() }
            .filter { token ->
                // Exclude 4-digit years or large numbers like "2898" in "Kalki 2898 AD"
                val num = token.toIntOrNull()
                num == null || num in 2..9
            }
            .toList()
        return matches.lastOrNull().orEmpty()
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
