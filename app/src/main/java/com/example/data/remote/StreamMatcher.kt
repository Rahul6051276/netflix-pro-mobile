package com.example.data.remote

import com.example.data.model.ResolvedStream
import com.example.data.model.SourceEngine
import java.text.Normalizer
import kotlin.math.abs

/**
 * High-accuracy title + release year + TMDB ID normalization & fuzzy/alias matcher
 * for Xtream IPTV, Stalker Portal VOD/Series, and Stremio streams, with strict
 * content-aware Hindi & Hindi Dubbed prioritization and zero false "Hindi Dubbed" badges.
 */
object StreamMatcher {

    // Strips common IPTV/VOD prefixes with separators: "IN - ", "IN-HI - ", "HI | ", "HIN: ", "S.I. - ", "[4K]", "BOLLYWOOD - "
    private val leadingProviderPrefixRegex = Regex(
        "^\\s*(?:" +
            "\\[[A-Za-z0-9\\s+._/&|-]{1,28}]\\s*|" +
            "(?:[A-Z]{2,4}(?:[-/][A-Z]{2,4})?|" +
            "IN|IND|HI|HIN|EN|ENG|US|UK|AU|CA|PK|S\\.I\\.?|SI|SOUTH|NORTH|DESI|" +
            "4K|UHD|FHD|HD|SD|CAM|TS|HDR|VIP|TOP|NEW|HOT|LATEST|TRENDING|PREMIERE|" +
            "NF|NETFLIX|AMZ|AMZN|PRIME|HOTSTAR|DSNP|JIO|JIOCINEMA|ZEE5|SONY|SONYLIV|ALT|VOOT|MX|" +
            "BOLLY|BOLLYWOOD|HOLLY|HOLLYWOOD|TOLLY|TOLLYWOOD|KOLLY|KOLLYWOOD|" +
            "DUAL|MULTI|DUB|DUBBED|HINDI|TAMIL|TELUGU|MALAYALAM|KANNADA|PUNJABI|MARATHI|BENGALI|" +
            "VOD|MOV|MOVIE|MOVIES|SER|SERIES|WEB|WEBSERIES|OTT)" +
            "\\s*[-|:>/]+\\s*" +
            ")+",
        RegexOption.IGNORE_CASE
    )

    // Strips unmistakable leading tags followed only by spaces (e.g., "4K Fighter", "HIN Kalki", "NF Heeramandi")
    private val leadingSpaceTagRegex = Regex(
        "^\\s*(?:4K|UHD|FHD|HDR10|HDR|NF|AMZN|DSNP|ZEE5|SONYLIV|JIOCINEMA|HOTSTAR|HIN|DUAL|MULTI|BOLLYWOOD|HOLLYWOOD|TOLLYWOOD)\\s+(?=.{2,})",
        RegexOption.IGNORE_CASE
    )

    // Strips noise inside brackets/parens while preserving sequel info like "(Part 2)" or "(Chapter 2)"
    private val bracketNoiseRegex = Regex(
        "[\\(\\[\\{](?!\\s*(?:part|chapter|vol\\.?|volume)\\s*[0-9ivx]+\\s*[\\)\\]\\}])[^\\)\\]\\}]*" +
            "(?:hindi|hin|dub|dubbed|dual|multi|audio|eng|english|tam|tamil|tel|telugu|mal|malayalam|kan|kannada|punjabi|marathi|bengali|org|original|" +
            "4k|uhd|2160p|1080p|720p|480p|360p|fhd|hd|sd|cam|hdcam|camrip|hdts|ts|web[-\\s]?dl|webdl|webrip|bluray|blu[-\\s]?ray|brrip|bdrip|dvdrip|hdrip|hdtv|" +
            "hevc|x264|x265|h264|h265|10bit|hdr|hdr10|imax|remux|atmos|ddp|aac|ac3|uncut|extended|unrated|remastered|reloaded|directors?\\s*cut|" +
            "nf|amzn|dsnp|jio|zee5|sony|esub|esubs|msub|msubs|sub|subbed|hq|v2|line|proper|repack|60fps|season\\s*\\d+|s\\d{1,2}|(?:19|20)\\d{2})[^\\)\\]\\}]*[\\)\\]\\}]",
        RegexOption.IGNORE_CASE
    )

    private val bracketedYearRegex = Regex("[\\(\\[\\{]\\s*((?:19|20)\\d{2})\\s*[\\)\\]\\}]")
    private val emptyBracketRegex = Regex("[\\(\\[\\{]\\s*[\\)\\]\\}]")

    private val inlineQualityLanguageRegex = Regex(
        "\\b(?:" +
            "hindi\\s*dubbed|hindi\\s*dub|hin\\s*dub|in\\s*hindi|dubbed\\s*hindi|" +
            "tamil\\s*dubbed|tamil\\s*dub|telugu\\s*dubbed|telugu\\s*dub|malayalam\\s*dubbed|kannada\\s*dubbed|english\\s*dubbed|eng\\s*dub|" +
            "dual\\s*audio|multi\\s*audio|org\\s*audio|" +
            "extended\\s*cut|director'?s?\\s*cut|theatrical\\s*cut|final\\s*cut|special\\s*edition|" +
            "full\\s*movie|hindi\\s*movie|south\\s*movie|complete\\s*series|all\\s*seasons|web\\s*series|" +
            "s\\d{1,2}\\s*[-–to]+\\s*s?\\d{1,2}|seasons?\\s*\\d+\\s*[-–to]+\\s*\\d+|" +
            "hindi|hin|dubbed|dub|dual|multi|" +
            "2160p|1080p|720p|480p|360p|4k|uhd|fhd|" +
            "web[-\\s]?dl|webdl|webrip|bluray|blu[-\\s]?ray|brrip|bdrip|dvdrip|hdrip|hdtv|hdcam|camrip|hdts|telesync|" +
            "hevc|x264|x265|h264|h265|10bit|hdr10|hdr|imax|remux|ddp5\\.?1|dd5\\.?1|atmos|aac|ac3|" +
            "esub|esubs|msub|msubs|subbed|uncut|extended|unrated|remastered|repack|proper" +
            ")\\b",
        RegexOption.IGNORE_CASE
    )

    private val trailingStandaloneTagRegex = Regex(
        "(?:\\s*[-|•/]+\\s*|\\s+)(?:hd|sd|cam|ts|eng|english|tamil|telugu|malayalam|kannada|punjabi|marathi|bengali|in|ind|hi|en|s\\d{1,2}|season\\s*\\d+)\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val trailingBareYearRegex = Regex("(?:\\s*[-|•/]+\\s*|\\s+)((?:19|20)\\d{2})\\s*$")
    private val anyYearRegex = Regex("\\b((?:19|20)\\d{2})\\b")
    private val spacedAcronymRegex = Regex("\\b(?:[a-z]\\s+){1,5}[a-z]\\b")
    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")

    private val sequelDigitRegex = Regex("\\b(?:part\\s*|chapter\\s*|vol\\.?\\s*|volume\\s*)?(\\d+)\\b", RegexOption.IGNORE_CASE)
    private val sequelRomanRegex = Regex("\\b(ii|iii|iv|v)\\b", RegexOption.IGNORE_CASE)

    // Strict Hindi Dubbed regex: NEVER matches bare "dub" or "dubbed" without explicit Hindi context!
    private val explicitHindiDubPhraseRegex = Regex(
        "\\b(?:hindi\\s*dubbed|hindi\\s*dub|hin\\s*dub|dubbed\\s*(?:in\\s*)?hindi|in\\s*hindi|" +
            "south\\s*hindi|hollywood\\s*hindi|hindi\\s*audio|hin[-\\s/+]*eng|eng[-\\s/+]*hin)\\b",
        RegexOption.IGNORE_CASE
    )

    // Unambiguous Hindi language markers (excludes generic "indian movies" to avoid mislabeling Telugu/Tamil as Hindi)
    private val explicitHindiRegex = Regex(
        "(?:\\b(?:hindi|hin|bollywood|bwood|desiflix)\\b|" +
            "(?:^|[\\s\\[\\(\\|/\\-])(?:in|ind)\\s*[-/|]\\s*hi\\b|" +
            "^\\s*hi\\s*[-|:>/]+|" +
            "[\\[\\(]\\s*hi\\s*[\\]\\)])",
        RegexOption.IGNORE_CASE
    )

    private val bareDubWordRegex = Regex("\\b(dubbed|dub)\\b", RegexOption.IGNORE_CASE)

    private val dualMultiRegex = Regex(
        "\\b(dual\\s*audio|multi\\s*audio|dual\\s*lang(?:uage)?|multi\\s*lang(?:uage)?|dual|multi|hin\\s*[+/&-]\\s*eng|eng\\s*[+/&-]\\s*hin)\\b",
        RegexOption.IGNORE_CASE
    )

    // Non-Hindi regional & foreign language markers (used to avoid false Hindi badges on non-Hindi dubs)
    private val tamilRegex = Regex("\\b(tamil|tam)\\b", RegexOption.IGNORE_CASE)
    private val teluguRegex = Regex("\\b(telugu|tel)\\b", RegexOption.IGNORE_CASE)
    private val malayalamRegex = Regex("\\b(malayalam|mal)\\b", RegexOption.IGNORE_CASE)
    private val kannadaRegex = Regex("\\b(kannada|kan)\\b", RegexOption.IGNORE_CASE)
    private val punjabiRegex = Regex("\\b(punjabi|pun)\\b", RegexOption.IGNORE_CASE)
    private val marathiRegex = Regex("\\b(marathi|mar)\\b", RegexOption.IGNORE_CASE)
    private val bengaliRegex = Regex("\\b(bengali|bangla)\\b", RegexOption.IGNORE_CASE)
    private val englishRegex = Regex("\\b(eng|english|hollywood)\\b", RegexOption.IGNORE_CASE)
    private val otherForeignLangRegex = Regex(
        "\\b(spanish|espanol|latino|castellano|french|francais|vff|vfq|german|deutsch|italian|italiano|" +
            "arabic|turkish|russian|portuguese|dublado|korean|japanese|chinese|mandarin|cantonese|thai|" +
            "vietnamese|indonesian|polish|dutch|swedish|gujarati|bhojpuri|odia|assamese)\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * Extracts clean canonical title without IPTV/Stalker provider prefixes, diacritics,
     * language/quality tags, brackets, or release year suffixes.
     * Preserves numeric titles like "1917", "2012", and sequel numbers like "2", "3".
     */
    fun cleanTitle(raw: String, stripTrailingBareYear: Boolean = true): String {
        var text = stripDiacritics(raw.trim())
        text = leadingProviderPrefixRegex.replace(text, " ")
        text = leadingSpaceTagRegex.replace(text, " ")
        text = bracketNoiseRegex.replace(text, " ")
        text = bracketedYearRegex.replace(text, " ")
        text = emptyBracketRegex.replace(text, " ")
        text = inlineQualityLanguageRegex.replace(text, " ")
        if (stripTrailingBareYear) {
            val withoutYear = trailingBareYearRegex.replace(text, " ").trim()
            if (withoutYear.replace(Regex("[^a-zA-Z0-9]"), "").length >= 2) {
                text = withoutYear
            }
        }
        text = trailingStandaloneTagRegex.replace(text, " ")
        text = text.replace("&", " and ")
            .replace("+", " and ")
            .replace("’", "'")
            .replace("'", "")
            .replace(".", " ")
            .replace("_", " ")
            .replace(Regex("[^a-zA-Z0-9\\s]"), " ")
        text = normalizeWordsAndNumbers(text)
        text = text.lowercase().replace(Regex("\\s+"), " ").trim()
        text = collapseSpacedAcronyms(text)
        return text
    }

    /**
     * Generates normalized search/match aliases for a TMDB movie/series title
     * (full title, original title, base title before colon/hyphen, with & without year-in-title,
     * and without leading articles "The "/"A "/"An ").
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
            if (originalTitle.contains(" - ")) add(originalTitle.substringBefore(" - "))
        }
        return rawVariants
            .flatMap { variant ->
                val standard = cleanTitle(variant, stripTrailingBareYear = true)
                val keepYear = cleanTitle(variant, stripTrailingBareYear = false)
                listOf(standard, keepYear)
            }
            .flatMap { cleaned ->
                val noArticle = stripLeadingArticle(cleaned)
                if (noArticle != cleaned && noArticle.length >= 2) listOf(cleaned, noArticle)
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
        val primary = stripDiacritics(title).replace(Regex("[^a-zA-Z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        if (primary.length >= 2) list.add(primary)
        if (title.contains(":")) {
            val beforeColon = stripDiacritics(title.substringBefore(":"))
                .replace(Regex("[^a-zA-Z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (beforeColon.length >= 3) list.add(beforeColon)
        }
        val origAscii = stripDiacritics(originalTitle).replace(Regex("[^a-zA-Z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        if (origAscii.length >= 3 && !origAscii.equals(primary, ignoreCase = true)) {
            list.add(origAscii)
        }
        return list.distinct().take(3)
    }

    /**
     * Extracts release year cleanly, preferring bracketed `(2024)` / `[2024]` over numeric title words like "1917".
     */
    fun extractYear(raw: String): String {
        bracketedYearRegex.findAll(raw).lastOrNull()?.groupValues?.getOrNull(1)?.let { return it }
        val allYears = anyYearRegex.findAll(raw).map { it.groupValues[1] }.toList()
        if (allYears.isEmpty()) return ""
        // If there are multiple years (e.g., "Blade Runner 2049 2017"), prefer the last realistic release year
        return allYears.lastOrNull { (it.toIntOrNull() ?: 0) in 1920..2030 } ?: allYears.last()
    }

    /**
     * Strict + smart confidence scorer (0..100). Returns >= 72 ONLY for genuine matches.
     * Tolerates minor punctuation, prefix/suffix tags, +/- 1 year (or missing year), and extra words
     * when the core title aligns, while blocking sequel mismatches and conflicting release years.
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
        if (targetTmdbId != null && candidateTmdbId != null && targetTmdbId > 0 && candidateTmdbId > 0) {
            if (targetTmdbId == candidateTmdbId) return 100
        }

        val candClean = cleanTitle(candidateRawName, stripTrailingBareYear = true)
        val candKeepYear = cleanTitle(candidateRawName, stripTrailingBareYear = false)
        val candVariants = listOf(candClean, candKeepYear)
            .flatMap { c ->
                val noArt = stripLeadingArticle(c)
                if (noArt != c && noArt.length >= 2) listOf(c, noArt) else listOf(c)
            }
            .filter { it.isNotBlank() }
            .distinct()
        if (candVariants.isEmpty()) return 0

        val candYearNum = candidateYear.take(4).toIntOrNull()
            ?: extractYear(candidateRawName).toIntOrNull()
        val targetYearNum = targetYear.take(4).toIntOrNull()

        // Year mismatch guard: reject if both years are known and differ by more than 1 year
        if (candYearNum != null && targetYearNum != null && abs(candYearNum - targetYearNum) > 1) {
            return 0
        }

        val yearBonus = when {
            candYearNum != null && targetYearNum != null && candYearNum == targetYearNum -> 8
            candYearNum != null && targetYearNum != null && abs(candYearNum - targetYearNum) == 1 -> 4
            else -> 0
        }

        val aliases = buildTargetAliases(targetTitle, targetOriginalTitle)
        if (aliases.isEmpty()) return 0

        val targetPrimary = aliases.first()
        val targetSequelToken = extractSequelNumber(targetPrimary)
        val candSequelToken = extractSequelNumber(candClean)

        // Prevent sequel mismatches (e.g., target "Pushpa 2" must NOT match "Pushpa" and vice versa)
        if (targetSequelToken != candSequelToken) {
            if (candVariants.none { it in aliases }) return 0
        }

        var bestScore = 0
        for ((idx, alias) in aliases.withIndex()) {
            val aliasPenalty = if (idx == 0) 0 else 4
            val aliasTokens = alias.split(" ").filter { it.isNotBlank() }
            val compactAlias = alias.replace(" ", "")
            if (aliasTokens.isEmpty()) continue

            for (cand in candVariants) {
                // Exact normalized match
                if (cand == alias) {
                    bestScore = maxOf(bestScore, (96 - aliasPenalty + yearBonus).coerceAtMost(99))
                    continue
                }

                val compactCand = cand.replace(" ", "")
                // Exact compact match (e.g., "Spider-Man" vs "Spiderman", "K.G.F 2" vs "KGF2")
                if (compactCand == compactAlias && compactAlias.length >= 3) {
                    bestScore = maxOf(bestScore, (94 - aliasPenalty + yearBonus).coerceAtMost(98))
                    continue
                }

                val candTokens = cand.split(" ").filter { it.isNotBlank() }
                if (candTokens.isEmpty()) continue

                val intersection = aliasTokens.intersect(candTokens.toSet()).size
                val union = (aliasTokens + candTokens).toSet().size
                val jaccard = intersection.toDouble() / union.toDouble()
                val recall = intersection.toDouble() / aliasTokens.size.toDouble()
                val precision = intersection.toDouble() / candTokens.size.toDouble()

                if (aliasTokens.size == 1) {
                    val word = aliasTokens.first()
                    if (word.length <= 3) {
                        if (candTokens.size == 1 && candTokens.first() == word) {
                            bestScore = maxOf(bestScore, (95 - aliasPenalty + yearBonus).coerceAtMost(99))
                        } else if (candTokens.first() == word && yearBonus > 0 && candTokens.size <= 3) {
                            bestScore = maxOf(bestScore, 84 - aliasPenalty)
                        }
                    } else {
                        if (candTokens.contains(word) && precision >= 0.50) {
                            val score = (80 + (precision * 12).toInt() + yearBonus - aliasPenalty).coerceAtMost(95)
                            bestScore = maxOf(bestScore, score)
                        } else if (candTokens.first() == word && yearBonus >= 4 && candTokens.size <= 4) {
                            // e.g., target "Jawan" (2023) vs "Jawan Special Cut Version" (2023)
                            bestScore = maxOf(bestScore, (76 + yearBonus - aliasPenalty).coerceAtMost(90))
                        } else if (candTokens.size == 1 && levenshtein(word, candTokens.first()) <= 1) {
                            bestScore = maxOf(bestScore, (88 - aliasPenalty + yearBonus).coerceAtMost(96))
                        } else if (word.length >= 6 && levenshtein(compactAlias, compactCand) <= 1) {
                            bestScore = maxOf(bestScore, (84 - aliasPenalty + yearBonus).coerceAtMost(94))
                        }
                    }
                    continue
                }

                // Multi-word titles
                if (recall >= 0.99 && precision >= 0.50) {
                    val score = (84 + (jaccard * 10).toInt() + yearBonus - aliasPenalty).coerceAtMost(97)
                    bestScore = maxOf(bestScore, score)
                } else if (recall >= 0.99 && cand.startsWith("$alias ") && candTokens.size <= aliasTokens.size + 3) {
                    // Core title aligns cleanly at start with extra subtitle/edition words
                    val score = (78 + yearBonus - aliasPenalty).coerceAtMost(93)
                    bestScore = maxOf(bestScore, score)
                } else if (jaccard >= 0.66) {
                    val score = (74 + (jaccard * 16).toInt() + yearBonus - aliasPenalty).coerceAtMost(93)
                    bestScore = maxOf(bestScore, score)
                } else if (recall >= 0.75 && yearBonus >= 4 && precision >= 0.45) {
                    bestScore = maxOf(bestScore, (75 + yearBonus - aliasPenalty).coerceAtMost(90))
                } else {
                    // Close spelling typo / spacing tolerance (e.g., "Baahubali 2" vs "Bahubali 2", "Kalki 2898 AD")
                    val dist = levenshtein(compactAlias, compactCand)
                    val maxLen = maxOf(compactAlias.length, compactCand.length).coerceAtLeast(1)
                    val similarity = 1.0 - (dist.toDouble() / maxLen.toDouble())
                    if (similarity >= 0.85) {
                        bestScore = maxOf(bestScore, (78 + (similarity * 14).toInt() + yearBonus - aliasPenalty).coerceAtMost(94))
                    }
                }
            }
        }

        return bestScore
    }

    /**
     * Checks whether a Stremio stream filename/release title clearly refers to a different movie/series
     * than the requested target (e.g., wrong movie mapped to an ID or unrelated title).
     */
    fun isLikelyTitleMismatch(
        candidateReleaseLabel: String,
        targetTitle: String,
        targetOriginalTitle: String = targetTitle,
        targetYear: String = ""
    ): Boolean {
        val label = candidateReleaseLabel.trim()
        if (label.isBlank()) return false

        val candYear = extractYear(label).toIntOrNull()
        val targetYearNum = targetYear.take(4).toIntOrNull()
        if (candYear != null && targetYearNum != null && abs(candYear - targetYearNum) > 1) {
            return true
        }

        val looksLikeReleaseTitle = label.contains(Regex("\\.(mkv|mp4|avi|mov|m4v|ts|webm)\\b", RegexOption.IGNORE_CASE)) ||
            candYear != null ||
            label.contains(Regex("\\b(1080p|720p|2160p|4k|web[-.]?dl|webrip|bluray|brrip|hdrip|x264|x265|hevc)\\b", RegexOption.IGNORE_CASE))
        if (!looksLikeReleaseTitle) return false

        val cleanedLabel = cleanTitle(
            label.replace(Regex("\\.(mkv|mp4|avi|mov|m4v|ts|webm)$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\bS\\d{1,2}E\\d{1,2}\\b.*", RegexOption.IGNORE_CASE), "")
        )
        if (cleanedLabel.length < 3) return false

        val aliases = buildTargetAliases(targetTitle, targetOriginalTitle)
        if (aliases.isEmpty()) return false

        val labelTokens = cleanedLabel.split(" ").filter { it.length >= 2 }.toSet()
        if (labelTokens.isEmpty()) return false

        val hasOverlap = aliases.any { alias ->
            val aliasTokens = alias.split(" ").filter { it.length >= 2 }
            if (aliasTokens.isEmpty()) return@any true
            val matchedCount = aliasTokens.count { token ->
                labelTokens.contains(token) || labelTokens.any { lt ->
                    lt.length >= 4 && token.length >= 4 && levenshtein(lt, token) <= 1
                }
            }
            if (aliasTokens.size == 1) matchedCount >= 1
            else matchedCount.toDouble() / aliasTokens.size.toDouble() >= 0.45
        }

        return !hasOverlap
    }

    /**
     * Evaluates strict content-aware Hindi / Hindi Dubbed / Dual / Multi priority across BOTH
     * stream title, category name, and audio metadata — without falsely labeling non-Hindi dubs
     * (e.g., Tamil Dubbed, Telugu Dubbed, English Dubbed, Spanish Dub) as "Hindi Dubbed".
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
        originalLanguage: String = "",
        extraMeta: String = ""
    ): ResolvedStream {
        // Inspect title + category + audio metadata for language (avoid matching random server hostnames in URL/sourceName)
        val langProbe = "$rawTitle $categoryName $extraMeta"
        val qualityProbe = "$rawTitle $categoryName $extraMeta $url $sourceName".lowercase()

        val quality = when {
            qualityProbe.contains("2160") || qualityProbe.contains("4k") || qualityProbe.contains("uhd") -> "4K"
            qualityProbe.contains("1080") || qualityProbe.contains("fhd") -> "1080p"
            qualityProbe.contains("720") -> "720p"
            qualityProbe.contains("480") || qualityProbe.contains("sd") -> "480p"
            else -> "HD"
        }

        val hasExplicitHindi = explicitHindiRegex.containsMatchIn(langProbe)
        val hasBareDub = bareDubWordRegex.containsMatchIn(langProbe)
        val hasHindiDubbed = explicitHindiDubPhraseRegex.containsMatchIn(langProbe) ||
            (hasExplicitHindi && hasBareDub)
        val hasRawDualMulti = dualMultiRegex.containsMatchIn(langProbe)

        val hasTamil = tamilRegex.containsMatchIn(langProbe)
        val hasTelugu = teluguRegex.containsMatchIn(langProbe)
        val hasMalayalam = malayalamRegex.containsMatchIn(langProbe)
        val hasKannada = kannadaRegex.containsMatchIn(langProbe)
        val hasPunjabi = punjabiRegex.containsMatchIn(langProbe)
        val hasMarathi = marathiRegex.containsMatchIn(langProbe)
        val hasBengali = bengaliRegex.containsMatchIn(langProbe)
        val hasEnglish = englishRegex.containsMatchIn(langProbe)
        val hasOtherForeign = otherForeignLangRegex.containsMatchIn(langProbe)

        val hasNonHindiExplicitLang = hasTamil || hasTelugu || hasMalayalam || hasKannada ||
            hasPunjabi || hasMarathi || hasBengali || hasEnglish || hasOtherForeign

        // Dual/Multi counts for Hindi priority unless it explicitly names only non-Hindi foreign languages (e.g., Spanish/French/Arabic)
        val hasHindiCapableDualMulti = hasRawDualMulti && (hasExplicitHindi || !hasOtherForeign)

        val origLang = originalLanguage.trim().lowercase()
        val isForeignOrSouth = origLang in setOf("en", "te", "ta", "ml", "kn")
        val isHindiOriginal = origLang == "hi"

        // Native Hindi movies/series on Xtream/Stalker with no competing non-Hindi tag are naturally Hindi
        val isImplicitNativeHindi = isHindiOriginal &&
            !hasNonHindiExplicitLang &&
            !hasBareDub &&
            (engine == SourceEngine.XTREAM || engine == SourceEngine.STALKER)

        val isHindiPriority = hasHindiDubbed || hasExplicitHindi || hasHindiCapableDualMulti || isImplicitNativeHindi

        val languageLabel = when {
            hasHindiDubbed -> "Hindi Dubbed"
            hasExplicitHindi && hasHindiCapableDualMulti -> "Hindi / Dual"
            hasExplicitHindi -> if (isForeignOrSouth) "Hindi Dubbed" else "Hindi"
            hasHindiCapableDualMulti -> "Dual / Multi"
            hasTamil -> if (hasBareDub) "Tamil Dubbed" else "Tamil"
            hasTelugu -> if (hasBareDub) "Telugu Dubbed" else "Telugu"
            hasMalayalam -> if (hasBareDub) "Malayalam Dubbed" else "Malayalam"
            hasKannada -> if (hasBareDub) "Kannada Dubbed" else "Kannada"
            hasPunjabi -> "Punjabi"
            hasMarathi -> "Marathi"
            hasBengali -> "Bengali"
            hasEnglish -> if (hasBareDub) "English Dubbed" else "English"
            hasOtherForeign -> if (hasBareDub) "Foreign Dub" else "Foreign"
            isImplicitNativeHindi -> "Hindi"
            hasBareDub -> "Dubbed"
            else -> "Global"
        }

        var score = matchScore * 4 // High weight for exact title/year/TMDB match

        // Strict content-aware Hindi / Hindi Dubbed / Dual / Multi priority
        if (preferHindi) {
            score += when {
                isForeignOrSouth -> when {
                    hasHindiDubbed -> 940
                    hasExplicitHindi && hasHindiCapableDualMulti -> 880
                    hasExplicitHindi -> 820
                    hasHindiCapableDualMulti -> 650
                    else -> 0
                }
                isHindiOriginal -> when {
                    hasExplicitHindi || hasHindiDubbed -> 900
                    hasHindiCapableDualMulti -> 700
                    isImplicitNativeHindi -> 640
                    else -> 0
                }
                else -> when {
                    hasHindiDubbed -> 880
                    hasExplicitHindi && hasHindiCapableDualMulti -> 830
                    hasExplicitHindi -> 770
                    hasHindiCapableDualMulti -> 600
                    else -> 0
                }
            }
        }

        // Prioritize Xtream IPTV & Stalker VOD/Series first, then Cloud & Stremio
        score += when (engine) {
            SourceEngine.XTREAM -> 260
            SourceEngine.STALKER -> 240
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
            url.contains(".mkv", ignoreCase = true) ||
            url.contains(".ts", ignoreCase = true)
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

    private fun stripDiacritics(input: String): String {
        val normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
        return combiningMarksRegex.replace(normalized, "")
    }

    private fun stripLeadingArticle(cleaned: String): String {
        return when {
            cleaned.startsWith("the ") -> cleaned.removePrefix("the ").trim()
            cleaned.startsWith("a ") -> cleaned.removePrefix("a ").trim()
            cleaned.startsWith("an ") -> cleaned.removePrefix("an ").trim()
            else -> cleaned
        }
    }

    private fun collapseSpacedAcronyms(input: String): String {
        return spacedAcronymRegex.replace(input) { match ->
            match.value.replace(" ", "")
        }
    }

    private fun normalizeWordsAndNumbers(input: String): String {
        return input
            .replace(Regex("\\bpart\\s+one\\b", RegexOption.IGNORE_CASE), "1")
            .replace(Regex("\\bpart\\s+two\\b", RegexOption.IGNORE_CASE), "2")
            .replace(Regex("\\bpart\\s+three\\b", RegexOption.IGNORE_CASE), "3")
            .replace(Regex("\\bpart\\s+four\\b", RegexOption.IGNORE_CASE), "4")
            .replace(Regex("\\bchapter\\s+one\\b", RegexOption.IGNORE_CASE), "1")
            .replace(Regex("\\bchapter\\s+two\\b", RegexOption.IGNORE_CASE), "2")
            .replace(Regex("\\bchapter\\s+three\\b", RegexOption.IGNORE_CASE), "3")
            .replace(Regex("\\b(?:part|pt|chapter|ch|vol|volume)\\s+(\\d+)\\b", RegexOption.IGNORE_CASE), "$1")
            .replace(Regex("\\bversus\\b", RegexOption.IGNORE_CASE), "vs")
            .replace(Regex("\\bmister\\b", RegexOption.IGNORE_CASE), "mr")
            .replace(Regex("\\bdoctor\\b", RegexOption.IGNORE_CASE), "dr")
            .replace(Regex("\\bii\\b", RegexOption.IGNORE_CASE), "2")
            .replace(Regex("\\biii\\b", RegexOption.IGNORE_CASE), "3")
            .replace(Regex("\\biv\\b", RegexOption.IGNORE_CASE), "4")
    }

    private fun extractSequelNumber(cleaned: String): String {
        val tokens = cleaned.split(" ").filter { it.isNotBlank() }
        if (tokens.size <= 1) return ""

        // Only consider non-leading sequel numbers (2..9) or Roman numerals so titles like "3 Idiots" or "V" don't misfire
        val tailText = tokens.drop(1).joinToString(" ")
        val digitMatches = sequelDigitRegex.findAll(tailText)
            .map { it.groupValues[1] }
            .filter { token ->
                val num = token.toIntOrNull()
                num != null && num in 2..9
            }
            .toList()
        if (digitMatches.isNotEmpty()) return digitMatches.last()

        return sequelRomanRegex.findAll(tailText)
            .map { it.groupValues[1].lowercase() }
            .lastOrNull()
            .orEmpty()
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
