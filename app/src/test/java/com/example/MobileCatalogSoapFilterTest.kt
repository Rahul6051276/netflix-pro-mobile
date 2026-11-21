package com.example

import com.example.data.model.CatalogTaxonomy
import com.example.data.model.MediaType
import com.example.data.remote.SoapFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileCatalogSoapFilterTest {

    @Test
    fun blocksIndianDailySoapsAndBroadcastSerials() {
        assertTrue(
            SoapFilter.isSoapShow(
                title = "Anupamaa",
                originCountry = listOf("IN"),
                originalLanguage = "hi",
                mediaType = MediaType.SERIES,
                strictIndianWebSeriesOnly = true
            )
        )
        assertTrue(
            SoapFilter.isSoapShow(
                title = "Yeh Rishta Kya Kehlata Hai",
                originCountry = listOf("IN"),
                originalLanguage = "hi",
                mediaType = MediaType.SERIES,
                strictIndianWebSeriesOnly = true
            )
        )
        assertTrue(
            SoapFilter.isSoapShow(
                title = "Taarak Mehta Ka Ooltah Chashmah",
                originCountry = listOf("IN"),
                originalLanguage = "hi",
                mediaType = MediaType.SERIES,
                strictIndianWebSeriesOnly = true
            )
        )
        assertTrue(
            SoapFilter.isSoapShow(
                title = "C.I.D.",
                originCountry = listOf("IN"),
                originalLanguage = "hi",
                mediaType = MediaType.SERIES,
                strictIndianWebSeriesOnly = true
            )
        )
        assertTrue(
            SoapFilter.isSoapShow(
                title = "New StarPlus Family Serial",
                genreIds = listOf(18, 10751),
                originCountry = listOf("IN"),
                originalLanguage = "hi",
                mediaType = MediaType.SERIES,
                strictIndianWebSeriesOnly = true
            )
        )
        assertTrue(
            SoapFilter.isBroadcastSerialDetails(
                networkIds = listOf(237), // StarPlus
                networkNames = listOf("StarPlus"),
                numberOfEpisodes = 30
            )
        )
        assertTrue(
            SoapFilter.isBroadcastSerialDetails(
                networkIds = emptyList(),
                networkNames = listOf("Sony TV"),
                numberOfEpisodes = 120
            )
        )
    }

    @Test
    fun allowsGenuineIndianOttWebSeries() {
        assertFalse(
            SoapFilter.isSoapShow(
                title = "Mirzapur",
                genreIds = listOf(80, 18, 10759),
                originCountry = listOf("IN"),
                originalLanguage = "hi",
                mediaType = MediaType.SERIES,
                strictIndianWebSeriesOnly = true
            )
        )
        assertFalse(
            SoapFilter.isSoapShow(
                title = "Scam 1992: The Harshad Mehta Story",
                genreIds = listOf(80, 18),
                originCountry = listOf("IN"),
                originalLanguage = "hi",
                mediaType = MediaType.SERIES,
                strictIndianWebSeriesOnly = true
            )
        )
        assertFalse(
            SoapFilter.isSoapShow(
                title = "Panchayat",
                genreIds = listOf(35, 18),
                originCountry = listOf("IN"),
                originalLanguage = "hi",
                mediaType = MediaType.SERIES,
                strictIndianWebSeriesOnly = true
            )
        )
        assertFalse(
            SoapFilter.isBroadcastSerialDetails(
                networkIds = listOf(3758), // SonyLIV
                networkNames = listOf("SonyLIV"),
                numberOfEpisodes = 10,
                tvType = "Miniseries"
            )
        )
    }

    @Test
    fun taxonomyIncludesAllMajorIndianOttPlatformsIncludingMxPlayer() {
        val ids = CatalogTaxonomy.ottPlatforms.map { it.id }.toSet()
        assertTrue(8 in ids)   // Netflix
        assertTrue(119 in ids) // Prime Video
        assertTrue(122 in ids) // Disney+ Hotstar
        assertTrue(220 in ids) // JioCinema
        assertTrue(237 in ids) // SonyLIV
        assertTrue(232 in ids) // ZEE5
        assertTrue(515 in ids) // MX Player
    }
}
