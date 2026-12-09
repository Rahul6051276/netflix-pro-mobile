package com.example.player

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.example.data.local.VideoDecoderMode
import java.util.Locale

/**
 * Adaptive MediaCodecSelector supporting permanent AUTO, HW, and SW video decoding:
 * - AUTO: Prioritizes Hardware codecs first and automatically falls back to Software if HW cannot decode a stream.
 * - HW: Strictly enforces Hardware video codecs whenever available on the device (falls back only if zero HW codecs exist for the MIME type).
 * - SW: Strictly enforces Software video codecs (`c2.android.*`, `OMX.google.*`, etc.) whenever available on the device.
 */
@OptIn(UnstableApi::class)
class AdaptiveMediaCodecSelector(
    private val mode: VideoDecoderMode
) : MediaCodecSelector {

    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ): List<MediaCodecInfo> {
        val defaultList = MediaCodecSelector.DEFAULT.getDecoderInfos(
            mimeType,
            requiresSecureDecoder,
            requiresTunnelingDecoder
        )
        if (!MimeTypes.isVideo(mimeType) || defaultList.isEmpty()) return defaultList

        return selectDecoders(
            candidates = defaultList,
            mode = mode,
            isSoftware = ::isSoftwareVideoCodec
        )
    }

    companion object {
        fun isSoftwareCodecName(codecName: String): Boolean {
            val lower = codecName.lowercase(Locale.US)
            return lower.startsWith("omx.google.") ||
                lower.startsWith("c2.android.") ||
                lower.contains(".sw.") ||
                lower.contains("software") ||
                lower.contains("ffmpeg")
        }

        fun isSoftwareVideoCodec(info: MediaCodecInfo): Boolean {
            if (info.softwareOnly) return true
            if (isSoftwareCodecName(info.name)) return true
            return !info.hardwareAccelerated && !info.vendor
        }

        fun <T> selectDecoders(
            candidates: List<T>,
            mode: VideoDecoderMode,
            isSoftware: (T) -> Boolean
        ): List<T> {
            if (candidates.isEmpty()) return candidates
            val (swDecoders, hwDecoders) = candidates.partition(isSoftware)
            return when (mode) {
                VideoDecoderMode.AUTO -> hwDecoders + swDecoders
                VideoDecoderMode.HW -> hwDecoders.ifEmpty { candidates }
                VideoDecoderMode.SW -> swDecoders.ifEmpty { candidates }
            }
        }
    }
}
