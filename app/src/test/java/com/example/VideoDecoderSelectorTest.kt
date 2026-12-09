package com.example

import com.example.data.local.VideoDecoderMode
import com.example.player.AdaptiveMediaCodecSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDecoderSelectorTest {

    private val sampleDecoders = listOf(
        "c2.android.avc.decoder",
        "c2.qti.avc.decoder",
        "OMX.google.h264.decoder",
        "OMX.qcom.video.decoder.avc"
    )

    @Test
    fun fromStored_parsesAutoHwSwAndDefaultsToAuto() {
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderMode.fromStored(null))
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderMode.fromStored(""))
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderMode.fromStored("auto"))
        assertEquals(VideoDecoderMode.HW, VideoDecoderMode.fromStored("HW"))
        assertEquals(VideoDecoderMode.SW, VideoDecoderMode.fromStored("sw"))
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderMode.fromStored("unknown"))
    }

    @Test
    fun selectDecoders_autoPrioritizesHwAndKeepsSwFallback() {
        val result = AdaptiveMediaCodecSelector.selectDecoders(
            candidates = sampleDecoders,
            mode = VideoDecoderMode.AUTO,
            isSoftware = AdaptiveMediaCodecSelector::isSoftwareCodecName
        )
        assertEquals(
            listOf(
                "c2.qti.avc.decoder",
                "OMX.qcom.video.decoder.avc",
                "c2.android.avc.decoder",
                "OMX.google.h264.decoder"
            ),
            result
        )
    }

    @Test
    fun selectDecoders_hwSelectsOnlyHardwareWhenAvailable() {
        val result = AdaptiveMediaCodecSelector.selectDecoders(
            candidates = sampleDecoders,
            mode = VideoDecoderMode.HW,
            isSoftware = AdaptiveMediaCodecSelector::isSoftwareCodecName
        )
        assertEquals(
            listOf("c2.qti.avc.decoder", "OMX.qcom.video.decoder.avc"),
            result
        )
    }

    @Test
    fun selectDecoders_swSelectsOnlySoftwareWhenAvailable() {
        val result = AdaptiveMediaCodecSelector.selectDecoders(
            candidates = sampleDecoders,
            mode = VideoDecoderMode.SW,
            isSoftware = AdaptiveMediaCodecSelector::isSoftwareCodecName
        )
        assertEquals(
            listOf("c2.android.avc.decoder", "OMX.google.h264.decoder"),
            result
        )
    }

    @Test
    fun selectDecoders_fallsBackSafelyWhenRequestedTypeMissing() {
        val onlyHw = listOf("c2.amlogic.hevc.decoder.awesome")
        assertEquals(
            onlyHw,
            AdaptiveMediaCodecSelector.selectDecoders(
                candidates = onlyHw,
                mode = VideoDecoderMode.SW,
                isSoftware = AdaptiveMediaCodecSelector::isSoftwareCodecName
            )
        )

        val onlySw = listOf("c2.android.av1.decoder")
        assertEquals(
            onlySw,
            AdaptiveMediaCodecSelector.selectDecoders(
                candidates = onlySw,
                mode = VideoDecoderMode.HW,
                isSoftware = AdaptiveMediaCodecSelector::isSoftwareCodecName
            )
        )
    }

    @Test
    fun isSoftwareCodecName_identifiesGoogleAndroidAndVendorCodecs() {
        assertTrue(AdaptiveMediaCodecSelector.isSoftwareCodecName("c2.android.hevc.decoder"))
        assertTrue(AdaptiveMediaCodecSelector.isSoftwareCodecName("OMX.google.vp9.decoder"))
        assertTrue(AdaptiveMediaCodecSelector.isSoftwareCodecName("OMX.ffmpeg.h264.decoder"))
        assertFalse(AdaptiveMediaCodecSelector.isSoftwareCodecName("c2.amlogic.avc.decoder.awesome"))
        assertFalse(AdaptiveMediaCodecSelector.isSoftwareCodecName("c2.mtk.hevc.decoder"))
    }
}
