package com.netflixpro.tv

import com.netflixpro.tv.data.local.VideoDecoderMode
import com.netflixpro.tv.player.AdaptiveMediaCodecSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvVideoDecoderSelectorTest {

    private val tvDecoders = listOf(
        "c2.android.hevc.decoder",
        "c2.amlogic.hevc.decoder.awesome",
        "OMX.google.hevc.decoder",
        "OMX.MTK.VIDEO.DECODER.HEVC"
    )

    @Test
    fun videoDecoderMode_roundTripsStoredValues() {
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderMode.fromStored(null))
        assertEquals(VideoDecoderMode.HW, VideoDecoderMode.fromStored("hw"))
        assertEquals(VideoDecoderMode.SW, VideoDecoderMode.fromStored("SW"))
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderMode.fromStored("AUTO"))
    }

    @Test
    fun selectDecoders_respectsAutoHwAndSwModes() {
        val autoResult = AdaptiveMediaCodecSelector.selectDecoders(
            candidates = tvDecoders,
            mode = VideoDecoderMode.AUTO,
            isSoftware = AdaptiveMediaCodecSelector::isSoftwareCodecName
        )
        assertEquals(
            listOf(
                "c2.amlogic.hevc.decoder.awesome",
                "OMX.MTK.VIDEO.DECODER.HEVC",
                "c2.android.hevc.decoder",
                "OMX.google.hevc.decoder"
            ),
            autoResult
        )

        val hwResult = AdaptiveMediaCodecSelector.selectDecoders(
            candidates = tvDecoders,
            mode = VideoDecoderMode.HW,
            isSoftware = AdaptiveMediaCodecSelector::isSoftwareCodecName
        )
        assertEquals(
            listOf("c2.amlogic.hevc.decoder.awesome", "OMX.MTK.VIDEO.DECODER.HEVC"),
            hwResult
        )

        val swResult = AdaptiveMediaCodecSelector.selectDecoders(
            candidates = tvDecoders,
            mode = VideoDecoderMode.SW,
            isSoftware = AdaptiveMediaCodecSelector::isSoftwareCodecName
        )
        assertEquals(
            listOf("c2.android.hevc.decoder", "OMX.google.hevc.decoder"),
            swResult
        )

        assertTrue(AdaptiveMediaCodecSelector.isSoftwareCodecName("c2.android.avc.decoder"))
        assertFalse(AdaptiveMediaCodecSelector.isSoftwareCodecName("c2.realtek.video.decoder.avc"))
    }
}
