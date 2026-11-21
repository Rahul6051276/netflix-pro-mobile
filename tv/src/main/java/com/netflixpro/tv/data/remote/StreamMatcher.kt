package com.netflixpro.tv.data.remote

import com.netflixpro.tv.data.model.ResolvedStream
import com.netflixpro.tv.data.model.SourceEngine
import java.text.Normalizer
import kotlin.math.abs

object StreamMatcher {

    private val leadingProviderPrefixRegex = Regex(
        "^\\s*(?:" +
            "\\[[A-Za-z0-9\\s+._/&|-]{1,28}]\\s*|" +
            "(?:[A-Z]{2,4}(?:[-/][A-Z]{2,4})?|" +
            "IN|IND|HI|HIN|BL|EN|ENG|US|UK|AU|CA|PK|S\\.I\\.?|SI|SOUTH|NORTH|DESI|" +
            "KU|AL|ALB|BG|IR|AR|EAR|FR|DE|IT|ES|SW|SE|NL|PL|TR|PT|RU|GR|RO|NO|DK|FI|CZ|HU|" +
            "4K|UHD|FHD|HD|SD|CAM|TS|HDR|VIP|TOP|NEW|HOT|LATEST|TRENDING|PREMIERE|" +
            "NF|NETFLIX|AMZ|AMZN|PRIME|HOTSTAR|DSNP|JIO|JIOCINEMA|ZEE5|SONY|SONYLIV|ALT|VOOT|MX|" +
            "BOLLY|BOLLYWOOD|HOLLY|HOLLYWOOD|TOLLY|TOLLYWOOD|KOLLY|KOLLYWOOD|" +
            "DUAL|MULTI|DUB|DUBBED|HINDI|TAMIL|TELUGU|MALAYALAM|MAL|KANNADA|PUNJABI|MARATHI|BENGALI|" +
            "VOD|MOV|MOVIE|MOVIES|SER|SERIES|WEB|WEBSERIES|OTT)" +
            "\\s*[-|:>/★✪]+\\s*" +
            ")+",
        RegexOption.IGNORE_CASE
    )

    private val leadingSpaceTagRegex = Regex(
        "^\\s*(?:4K|UHD|FHD|HDR10|HDR|NF|AMZN|DSNP|ZEE5|SONYLIV|JIOCINEMA|HOTSTAR|HIN|DUAL|MULTI|BOLLYWOOD|HOLLYWOOD|TOLLYWOOD)\\s+(?=.{2,})",
        RegexOption.IGNORE_CASE
    )

    private val bracketNoiseRegex = Regex(
        "[\\(\\[\\{](?!\\s*(?:part|chapter|vol\\.?|volume)\\s*[0-9ivx]+\\s*[\\)\\]\\}])[^\\)\\]\\}]*" +
            "(?:hindi|hin|dub|dubbed|dual|multi|multi[-\\s]?sub|audio|eng|english|tam|tamil|tel|telugu|mal|malayalam|malyalam|kan|kannada|punjabi|marathi|bengali|org|original|" +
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
            "dual\\s*audio|multi\\s*audio|multi[-\\s]?sub|org\\s*audio|" +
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
        "(?:\\s*[-|•/]+\\s*|\\s+)(?:hd|sd|cam|ts|eng|english|tamil|telugu|malayalam|malyalam|kannada|punjabi|marathi|bengali|in|ind|hi|en|s\\d{1,2}|season\\s*\\d+)\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val trailingBareYearRegex = Regex("(?:\\s*[-|•/]+\\s*|\\s+)((?:19|20)\\d{2})\\s*$")
    private val anyYearRegex = Regex("\\b((?:19|20)\\d{2})\\b")
    private val spacedAcronymRegex = Regex("\\b(?:[a-z]\\s+){1,5}[a-z]\\b")
    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val nonAlnumRegex = Regex("[^a-zA-Z0-9]")
    private val nonAlnumSpaceRegex = Regex("[^a-zA-Z0-9\\s]")
    private val multiSpaceRegex = Regex("\\s+")
    private val sequelDigitRegex = Regex("\\b(?:part\\s*|chapter\\s*|vol\\.?\\s*|volume\\s*)?(\\d+)\\b", RegexOption.IGNORE_CASE)
    private val sequelRomanRegex = Regex("\\b(ii|iii|iv|v)\\b", RegexOption.IGNORE_CASE)
    private val camQualityRegex = Regex("\\b(cam|hdcam|camrip|hdts|telesync|prehd|tsrip)\\b", RegexOption.IGNORE_CASE)

    // Precompiled word/number normalization patterns (avoid recompiling 14 Regexes per IPTV item on slow TV CPUs)
    private val partOneRegex = Regex("\\bpart\\s+one\\b", RegexOption.IGNORE_CASE)
    private val partTwoRegex = Regex("\\bpart\\s+two\\b", RegexOption.IGNORE_CASE)
    private val partThreeRegex = Regex("\\bpart\\s+three\\b", RegexOption.IGNORE_CASE)
    private val partFourRegex = Regex("\\bpart\\s+four\\b", RegexOption.IGNORE_CASE)
    private val chapterOneRegex = Regex("\\bchapter\\s+one\\b", RegexOption.IGNORE_CASE)
    private val chapterTwoRegex = Regex("\\bchapter\\s+two\\b", RegexOption.IGNORE_CASE)
    private val chapterThreeRegex = Regex("\\bchapter\\s+three\\b", RegexOption.IGNORE_CASE)
    private val partNumberRegex = Regex("\\b(?:part|pt|chapter|ch|vol|volume)\\s+(\\d+)\\b", RegexOption.IGNORE_CASE)
    private val versusRegex = Regex("\\bversus\\b", RegexOption.IGNORE_CASE)
    private val misterRegex = Regex("\\bmister\\b", RegexOption.IGNORE_CASE)
    private val doctorRegex = Regex("\\bdoctor\\b", RegexOption.IGNORE_CASE)
    private val romanTwoRegex = Regex("\\bii\\b", RegexOption.IGNORE_CASE)
    private val romanThreeRegex = Regex("\\biii\\b", RegexOption.IGNORE_CASE)
    private val romanFourRegex = Regex("\\biv\\b", RegexOption.IGNORE_CASE)

    // Precompiled mismatch-check patterns
    private val releaseMetaOnlyRegex = Regex("^(?:4k|2160p|1080p|720p|480p|h\\.?26[45]|hevc|mp4|mkv|aac.*|~?\\d+(\\.\\d+)?\\s*(?:mb|gb|mbps))$")
    private val videoExtInlineRegex = Regex("\\.(mkv|mp4|avi|mov|m4v|ts|webm)\\b", RegexOption.IGNORE_CASE)
    private val videoExtEndRegex = Regex("\\.(mkv|mp4|avi|mov|m4v|ts|webm)$", RegexOption.IGNORE_CASE)
    private val releaseHintRegex = Regex("\\b(1080p|720p|2160p|4k|web[-.]?dl|webrip|bluray|brrip|hdrip|x264|x265|hevc)\\b", RegexOption.IGNORE_CASE)
    private val episodeSuffixRegex = Regex("\\bS\\d{1,2}E\\d{1,2}\\b.*", RegexOption.IGNORE_CASE)

    private val explicitHindiDubPhraseRegex = Regex(
        "\\b(?:hindi\\s*dubbed|hindi\\s*dub|hin\\s*dub|dubbed\\s*(?:in\\s*)?hindi|in\\s*hindi|" +
            "south\\s*hindi|hollywood\\s*hindi|hindi\\s*audio|hin[-\\s/+]*eng|eng[-\\s/+]*hin)\\b",
        RegexOption.IGNORE_CASE
    )

    private val explicitHindiRegex = Regex(
        "(?:\\b(?:hindi|hin|bollywood|bwood|desiflix)\\b|" +
            "(?:^|[\\s\\[\\(\\|/\\-])(?:in|ind)\\s*[-/|]\\s*hi\\b|" +
            "^\\s*(?:hi|bl)\\s*[-|:>/★✪]+|" +
            "[\\[\\(]\\s*hi\\s*[\\]\\)])",
        RegexOption.IGNORE_CASE
    )

    private val bareDubWordRegex = Regex("\\b(dubbed|dub)\\b", RegexOption.IGNORE_CASE)

    private val dualMultiAudioRegex = Regex(
        "\\b(dual\\s*audio|multi\\s*audio|dual\\s*lang(?:uage)?|multi\\s*lang(?:uage)?|dual|hin\\s*[+/&-]\\s*eng|eng\\s*[+/&-]\\s*hin)\\b|" +
            "\\bmulti\\b(?!\\s*[-_]?\\s*sub)",
        RegexOption.IGNORE_CASE
    )

    private val tamilRegex = Regex("\\b(tamil|tam)\\b", RegexOption.IGNORE_CASE)
    private val teluguRegex = Regex("\\b(telugu|tel)\\b", RegexOption.IGNORE_CASE)
    private val malayalamRegex = Regex("\\b(malayalam|malyalam|mal)\\b", RegexOption.IGNORE_CASE)
    private val kannadaRegex = Regex("\\b(kannada|kan)\\b", RegexOption.IGNORE_CASE)
    private val punjabiRegex = Regex("\\b(punjabi|pun)\\b", RegexOption.IGNORE_CASE)
    private val marathiRegex = Regex("\\b(marathi|mar)\\b", RegexOption.IGNORE_CASE)
    private val bengaliRegex = Regex("\\b(bengali|bangla)\\b", RegexOption.IGNORE_CASE)
    private val englishRegex = Regex("\\b(eng|english|hollywood)\\b", RegexOption.IGNORE_CASE)
    private val otherForeignLangRegex = Regex(
        "(?:\\b(?:spanish|espanol|latino|castellano|french|francais|vff|vfq|german|deutsch|filme|films|" +
            "italian|italiano|arabic|turkish|russian|portuguese|ptbr|dublado|korean|japanese|chinese|" +
            "mandarin|cantonese|thai|vietnamese|indonesian|polish|dutch|swedish|sweden|norway|norwegian|" +
            "danish|denmark|finnish|finland|kurdish|sorani|albania|albanian|bulgaria|bulgarian|persian|farsi|" +
            "romanian|greek|hebrew|czech|hungarian|serbian|croatian|bosnian|ukrainian|gujarati|bhojpuri|odia|assamese)\\b|" +
            "^\\s*(?:ku|al|alb|bg|ir|ar|ear|fr|de|it|es|sw|se|nl|pl|tr|pt|ru|gr|ro|no|dk|fi|cz|hu)\\s*[-|:>/★✪]+|" +
            "[\\u0600-\\u06FF])",
        RegexOption.IGNORE_CASE
    )

    private val explicitNonHindiDubRegex = Regex(
        "\\b(?:tamil|telugu|malayalam|malyalam|kannada|english|spanish|ptbr|portuguese|french|arabic|korean|japanese|kurdish|persian|turkish|russian|german|italian)\\s*dub(?:bed)?\\b",
        RegexOption.IGNORE_CASE
    )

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
            if (nonAlnumRegex.replace(withoutYear, "").length >= 2) {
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
        text = nonAlnumSpaceRegex.replace(text, " ")
        text = normalizeWordsAndNumbers(text)
        text = multiSpaceRegex.replace(text.lowercase(), " ").trim()
        text = collapseSpacedAcronyms(text)
        return text
    }

    fun buildTargetAliases(title: String, originalTitle: String): List<String> {
        val rawVariants = buildList {
            add(title)
            if (originalTitle.isNotBlank() && !originalTitle.equals(title, ignoreCase = true)) add(originalTitle)
            if (title.contains(":")) add(title.substringBefore(":"))
            if (title.contains(" - ")) add(title.substringBefore(" - "))
            if (originalTitle.contains(":")) add(originalTitle.substringBefore(":"))
            if (originalTitle.contains(" - ")) add(originalTitle.substringBefore(" - "))
        }
        return rawVariants
            .flatMap { variant ->
                listOf(cleanTitle(variant, true), cleanTitle(variant, false))
            }
            .flatMap { cleaned ->
                val noArticle = stripLeadingArticle(cleaned)
                if (noArticle != cleaned && noArticle.length >= 2) listOf(cleaned, noArticle) else listOf(cleaned)
            }
            .filter { it.length >= 2 }
            .distinct()
    }

    fun buildPortalSearchQueries(title: String, originalTitle: String): List<String> {
        val list = mutableListOf<String>()
        val primary = multiSpaceRegex.replace(nonAlnumSpaceRegex.replace(stripDiacritics(title), " "), " ").trim()
        if (primary.length >= 2) list.add(primary)
        if (title.contains(":")) {
            val beforeColon = multiSpaceRegex.replace(
                nonAlnumSpaceRegex.replace(stripDiacritics(title.substringBefore(":")), " "),
                " "
            ).trim()
            if (beforeColon.length >= 3) list.add(beforeColon)
        }
        val origAscii = multiSpaceRegex.replace(
            nonAlnumSpaceRegex.replace(stripDiacritics(originalTitle), " "),
            " "
        ).trim()
        if (origAscii.length >= 3 && !origAscii.equals(primary, ignoreCase = true)) list.add(origAscii)
        return list.distinct().take(3)
    }

    fun extractYear(raw: String): String {
        bracketedYearRegex.findAll(raw).lastOrNull()?.groupValues?.getOrNull(1)?.let { return it }
        val allYears = anyYearRegex.findAll(raw).map { it.groupValues[1] }.toList()
        if (allYears.isEmpty()) return ""
        return allYears.lastOrNull { (it.toIntOrNull() ?: 0) in 1920..2030 } ?: allYears.last()
    }

    /**
     * Precompiled target representation computed ONCE per movie/series search.
     * Eliminates 1M+ redundant regex/alias computations across large Xtream VOD/Series catalogs on Android TV CPUs.
     */
    class CompiledTarget internal constructor(
        val targetTmdbId: Int?,
        val targetYearNum: Int?,
        val isSeries: Boolean,
        val aliases: List<String>,
        val aliasTokensList: List<List<String>>,
        val compactAliases: List<String>,
        val targetSequelNumber: String,
        private val fastAnchors: List<String>
    ) {
        /**
         * Zero-regex, ultra-fast lossless pre-filter.
         * Rejects >99% of unrelated Xtream titles in <1 microsecond before any Regex/Normalizer/Levenshtein runs.
         */
        fun mightMatchRawName(candidateRawName: String): Boolean {
            if (fastAnchors.isEmpty()) return true
            val len = candidateRawName.length
            val compact = StringBuilder(len)
            for (i in 0 until len) {
                val ch = candidateRawName[i]
                if (ch.code > 127) {
                    // Non-ASCII / diacritic title: let full Normalizer-based matcher handle it accurately.
                    return true
                }
                when {
                    ch in 'A'..'Z' -> compact.append((ch.code + 32).toChar())
                    ch in 'a'..'z' || ch in '0'..'9' -> compact.append(ch)
                }
            }
            if (compact.length < 2) return false
            val compactStr = compact.toString()
            for (i in fastAnchors.indices) {
                if (compactStr.contains(fastAnchors[i])) return true
            }
            return false
        }
    }

    fun compileTarget(
        targetTitle: String,
        targetOriginalTitle: String = targetTitle,
        targetYear: String = "",
        targetTmdbId: Int? = null,
        isSeries: Boolean = false
    ): CompiledTarget {
        val aliases = buildTargetAliases(targetTitle, targetOriginalTitle)
        val aliasTokensList = aliases.map { alias -> alias.split(" ").filter { it.isNotBlank() } }
        val compactAliases = aliases.map { it.replace(" ", "") }
        val targetSequel = aliases.firstOrNull()?.let { extractSequelNumber(it) }.orEmpty()
        val anchors = linkedSetOf<String>()
        for (idx in aliases.indices) {
            val compact = compactAliases[idx]
            if (compact.length in 2..5) {
                anchors.add(compact)
            } else if (compact.length >= 6) {
                anchors.add(compact.take(3))
                anchors.add(compact.takeLast(3))
            }
            for (tok in aliasTokensList[idx]) {
                when {
                    tok.length >= 6 -> {
                        anchors.add(tok.take(3))
                        anchors.add(tok.takeLast(3))
                    }
                    tok.length in 4..5 -> {
                        anchors.add(tok.take(3))
                        anchors.add(tok.takeLast(2))
                    }
                    tok.length in 2..3 -> {
                        anchors.add(tok)
                    }
                }
            }
        }
        return CompiledTarget(
            targetTmdbId = targetTmdbId,
            targetYearNum = targetYear.take(4).toIntOrNull(),
            isSeries = isSeries,
            aliases = aliases,
            aliasTokensList = aliasTokensList,
            compactAliases = compactAliases,
            targetSequelNumber = targetSequel,
            fastAnchors = anchors.toList()
        )
    }

    fun scoreCandidate(
        candidateRawName: String,
        candidateYear: String = "",
        candidateTmdbId: Int? = null,
        targetTitle: String,
        targetOriginalTitle: String = targetTitle,
        targetYear: String = "",
        targetTmdbId: Int? = null,
        isSeries: Boolean = false
    ): Int {
        val compiled = compileTarget(targetTitle, targetOriginalTitle, targetYear, targetTmdbId, isSeries)
        return scoreCandidate(candidateRawName, candidateYear, candidateTmdbId, compiled)
    }

    fun scoreCandidate(
        candidateRawName: String,
        candidateYear: String = "",
        candidateTmdbId: Int? = null,
        target: CompiledTarget
    ): Int {
        if (target.targetTmdbId != null && candidateTmdbId != null && target.targetTmdbId > 0 && candidateTmdbId > 0) {
            if (target.targetTmdbId == candidateTmdbId) return 100
        }

        if (target.aliases.isEmpty()) return 0

        // Fast O(N) zero-regex rejection for 99%+ non-matching IPTV entries
        if (!target.mightMatchRawName(candidateRawName)) return 0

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

        val candYearNum = candidateYear.take(4).toIntOrNull() ?: extractYear(candidateRawName).toIntOrNull()
        val targetYearNum = target.targetYearNum
        // For movies, enforce strict +/- 1 year tolerance; for multi-season web series, IPTV panels often
        // stamp the latest season's air year (e.g. 2024/2025) while TMDB uses first_air_date (e.g. 2018).
        val maxYearDelta = if (target.isSeries) 10 else 1
        if (candYearNum != null && targetYearNum != null && abs(candYearNum - targetYearNum) > maxYearDelta) return 0

        val yearBonus = when {
            candYearNum != null && targetYearNum != null && candYearNum == targetYearNum -> 8
            candYearNum != null && targetYearNum != null && abs(candYearNum - targetYearNum) == 1 -> 4
            target.isSeries && candYearNum != null && targetYearNum != null && candYearNum >= targetYearNum -> 2
            else -> 0
        }

        val aliases = target.aliases
        if (target.targetSequelNumber != extractSequelNumber(candClean)) {
            if (candVariants.none { it in aliases }) return 0
        }

        var bestScore = 0
        for (idx in aliases.indices) {
            val alias = aliases[idx]
            val aliasPenalty = if (idx == 0) 0 else 4
            val aliasTokens = target.aliasTokensList[idx]
            val compactAlias = target.compactAliases[idx]
            if (aliasTokens.isEmpty()) continue

            for (cand in candVariants) {
                if (cand == alias) {
                    bestScore = maxOf(bestScore, (96 - aliasPenalty + yearBonus).coerceAtMost(99))
                    continue
                }
                val compactCand = cand.replace(" ", "")
                if (compactCand == compactAlias && compactAlias.length >= 3) {
                    bestScore = maxOf(bestScore, (94 - aliasPenalty + yearBonus).coerceAtMost(98))
                    continue
                }
                val candTokens = cand.split(" ").filter { it.isNotBlank() }
                if (candTokens.isEmpty()) continue

                val candTokenSet = candTokens.toSet()
                val intersection = aliasTokens.count { it in candTokenSet }
                val union = aliasTokens.size + candTokenSet.size - intersection
                val jaccard = if (union > 0) intersection.toDouble() / union.toDouble() else 0.0
                val recall = intersection.toDouble() / aliasTokens.size.toDouble()
                val precision = intersection.toDouble() / candTokens.size.toDouble()

                if (aliasTokens.size == 1) {
                    val word = aliasTokens.first()
                    if (candTokens.size == 1) {
                        val candWord = candTokens.first()
                        if (candWord == word) {
                            bestScore = maxOf(bestScore, (95 - aliasPenalty + yearBonus).coerceAtMost(99))
                        } else if (word.length >= 7 && abs(word.length - candWord.length) <= 1 && levenshtein(word, candWord) <= 1) {
                            bestScore = maxOf(bestScore, (86 - aliasPenalty + yearBonus).coerceAtMost(95))
                        }
                    } else if (word.length >= 7 && abs(compactAlias.length - compactCand.length) <= 1 && levenshtein(compactAlias, compactCand) <= 1) {
                        bestScore = maxOf(bestScore, (84 - aliasPenalty + yearBonus).coerceAtMost(94))
                    }
                    continue
                }

                if (recall >= 0.99 && precision >= 0.50) {
                    bestScore = maxOf(bestScore, (84 + (jaccard * 10).toInt() + yearBonus - aliasPenalty).coerceAtMost(97))
                } else if (recall >= 0.99 && cand.startsWith("$alias ") && candTokens.size <= aliasTokens.size + 3) {
                    bestScore = maxOf(bestScore, (78 + yearBonus - aliasPenalty).coerceAtMost(93))
                } else if (jaccard >= 0.66) {
                    bestScore = maxOf(bestScore, (74 + (jaccard * 16).toInt() + yearBonus - aliasPenalty).coerceAtMost(93))
                } else if (recall >= 0.75 && yearBonus >= 4 && precision >= 0.45) {
                    bestScore = maxOf(bestScore, (75 + yearBonus - aliasPenalty).coerceAtMost(90))
                } else {
                    val maxLen = maxOf(compactAlias.length, compactCand.length).coerceAtLeast(1)
                    if (abs(compactAlias.length - compactCand.length).toDouble() / maxLen.toDouble() <= 0.16) {
                        val dist = levenshtein(compactAlias, compactCand)
                        val similarity = 1.0 - (dist.toDouble() / maxLen.toDouble())
                        if (similarity >= 0.86) {
                            bestScore = maxOf(bestScore, (78 + (similarity * 14).toInt() + yearBonus - aliasPenalty).coerceAtMost(94))
                        }
                    }
                }
            }
        }
        return bestScore
    }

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
        if (candYear != null && targetYearNum != null && abs(candYear - targetYearNum) > 1) return true

        val segments = label.split("•", "\n").map { it.trim() }.filter { it.isNotBlank() }
        val titleSegment = segments.firstOrNull { seg ->
            val lower = seg.lowercase()
            !lower.startsWith("penguplay") && !lower.startsWith("vidlink") &&
                !lower.startsWith("vaplayer") && !lower.startsWith("moviebox") &&
                !releaseMetaOnlyRegex.matches(lower)
        } ?: label

        val looksLikeReleaseTitle = videoExtInlineRegex.containsMatchIn(titleSegment) ||
            candYear != null ||
            releaseHintRegex.containsMatchIn(titleSegment)
        if (!looksLikeReleaseTitle) return false

        val cleanedLabel = cleanTitle(
            episodeSuffixRegex.replace(videoExtEndRegex.replace(titleSegment, ""), "")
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
                    lt.length >= 5 && token.length >= 5 && levenshtein(lt, token) <= 1
                }
            }
            if (aliasTokens.size == 1) matchedCount >= 1 else matchedCount.toDouble() / aliasTokens.size.toDouble() >= 0.50
        }
        return !hasOverlap
    }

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
        val primaryProbe = "$rawTitle $categoryName"
        val fullProbe = "$rawTitle $categoryName $extraMeta"
        val qualityProbe = "$rawTitle $categoryName $extraMeta $url $sourceName".lowercase()

        val isCam = camQualityRegex.containsMatchIn(primaryProbe)
        val quality = when {
            isCam -> "CAM"
            qualityProbe.contains("2160") || qualityProbe.contains("4k") || qualityProbe.contains("uhd") -> "4K"
            qualityProbe.contains("1080") || qualityProbe.contains("fhd") -> "1080p"
            qualityProbe.contains("720") -> "720p"
            qualityProbe.contains("480") || qualityProbe.contains("sd") -> "480p"
            else -> "HD"
        }

        val hasTamil = tamilRegex.containsMatchIn(primaryProbe)
        val hasTelugu = teluguRegex.containsMatchIn(primaryProbe)
        val hasMalayalam = malayalamRegex.containsMatchIn(primaryProbe)
        val hasKannada = kannadaRegex.containsMatchIn(primaryProbe)
        val hasPunjabi = punjabiRegex.containsMatchIn(primaryProbe)
        val hasMarathi = marathiRegex.containsMatchIn(primaryProbe)
        val hasBengali = bengaliRegex.containsMatchIn(primaryProbe)
        val hasEnglish = englishRegex.containsMatchIn(primaryProbe)
        val hasOtherForeign = otherForeignLangRegex.containsMatchIn(primaryProbe)

        val hasNonHindiExplicitLang = hasTamil || hasTelugu || hasMalayalam || hasKannada ||
            hasPunjabi || hasMarathi || hasBengali || hasEnglish || hasOtherForeign

        val langProbeForHindi = if (hasNonHindiExplicitLang) primaryProbe else fullProbe
        val hasExplicitHindi = explicitHindiRegex.containsMatchIn(langProbeForHindi)
        val hasBareDub = bareDubWordRegex.containsMatchIn(primaryProbe)
        val hasExplicitNonHindiDub = explicitNonHindiDubRegex.containsMatchIn(primaryProbe)

        val hasHindiDubbed = !hasExplicitNonHindiDub && (
            explicitHindiDubPhraseRegex.containsMatchIn(langProbeForHindi) || (hasExplicitHindi && hasBareDub)
            )
        val hasRawDualMulti = dualMultiAudioRegex.containsMatchIn(primaryProbe)
        val hasHindiCapableDualMulti = hasRawDualMulti && (hasExplicitHindi || !hasOtherForeign)

        val origLang = originalLanguage.trim().lowercase()
        val isForeignOrSouth = origLang in setOf("en", "te", "ta", "ml", "kn")
        val isHindiOriginal = origLang == "hi"

        val isImplicitNativeHindi = isHindiOriginal && !hasNonHindiExplicitLang && !hasBareDub &&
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
            hasOtherForeign -> if (hasBareDub) "Foreign Dub" else "Foreign"
            hasEnglish -> if (hasBareDub) "English Dubbed" else "English"
            isImplicitNativeHindi -> "Hindi"
            hasBareDub -> "Dubbed"
            else -> "Global"
        }

        var score = matchScore * 4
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
        if (isCam) score -= 180

        score += when (engine) {
            SourceEngine.XTREAM -> 260
            SourceEngine.STALKER -> 240
            SourceEngine.CLOUD -> 180
            SourceEngine.STREMIO -> 120
        }
        score += when (quality) {
            "4K" -> 110
            "1080p" -> 95
            "720p" -> 70
            "HD" -> 60
            "CAM" -> 5
            else -> 30
        }
        if (url.contains(".m3u8", true) || url.contains(".mp4", true) || url.contains(".mkv", true) || url.contains(".ts", true)) {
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

    private fun stripDiacritics(input: String): String =
        combiningMarksRegex.replace(Normalizer.normalize(input, Normalizer.Form.NFD), "")

    private fun stripLeadingArticle(cleaned: String): String = when {
        cleaned.startsWith("the ") -> cleaned.removePrefix("the ").trim()
        cleaned.startsWith("a ") -> cleaned.removePrefix("a ").trim()
        cleaned.startsWith("an ") -> cleaned.removePrefix("an ").trim()
        else -> cleaned
    }

    private fun collapseSpacedAcronyms(input: String): String =
        spacedAcronymRegex.replace(input) { it.value.replace(" ", "") }

    private fun normalizeWordsAndNumbers(input: String): String {
        var s = input
        s = partOneRegex.replace(s, "1")
        s = partTwoRegex.replace(s, "2")
        s = partThreeRegex.replace(s, "3")
        s = partFourRegex.replace(s, "4")
        s = chapterOneRegex.replace(s, "1")
        s = chapterTwoRegex.replace(s, "2")
        s = chapterThreeRegex.replace(s, "3")
        s = partNumberRegex.replace(s, "$1")
        s = versusRegex.replace(s, "vs")
        s = misterRegex.replace(s, "mr")
        s = doctorRegex.replace(s, "dr")
        s = romanTwoRegex.replace(s, "2")
        s = romanThreeRegex.replace(s, "3")
        s = romanFourRegex.replace(s, "4")
        return s
    }

    private fun extractSequelNumber(cleaned: String): String {
        val tokens = cleaned.split(" ").filter { it.isNotBlank() }
        if (tokens.size <= 1) return ""
        val tailText = tokens.drop(1).joinToString(" ")
        val digitMatches = sequelDigitRegex.findAll(tailText)
            .map { it.groupValues[1] }
            .filter { (it.toIntOrNull() ?: 0) in 2..9 }
            .toList()
        if (digitMatches.isNotEmpty()) return digitMatches.last()
        return sequelRomanRegex.findAll(tailText).map { it.groupValues[1].lowercase() }.lastOrNull().orEmpty()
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
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
