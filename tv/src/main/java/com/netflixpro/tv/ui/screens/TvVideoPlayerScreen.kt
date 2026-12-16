package com.netflixpro.tv.ui.screens

import android.graphics.Color as AndroidColor
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.rememberCoroutineScope
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.netflixpro.tv.data.local.VideoDecoderMode
import com.netflixpro.tv.data.model.PlaybackSession
import com.netflixpro.tv.data.model.ResolvedStream
import com.netflixpro.tv.data.model.SourceEngine
import com.netflixpro.tv.data.remote.NetworkClients
import com.netflixpro.tv.data.remote.RedirectCachingDataSource
import com.netflixpro.tv.data.remote.StremioClient
import com.netflixpro.tv.player.AdaptiveMediaCodecSelector
import com.netflixpro.tv.ui.components.TvActionButton
import com.netflixpro.tv.ui.components.TvFilterChip
import com.netflixpro.tv.ui.components.TvIcons
import com.netflixpro.tv.ui.components.engineBadgeColor
import com.netflixpro.tv.ui.theme.TvColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private enum class TvDrawerTab(val label: String) {
    SOURCES("Sources"),
    PICTURE("Picture & Size"),
    AUDIO("Audio"),
    SUBTITLES("Subtitles")
}

private enum class TvAspectMode(
    val shortLabel: String,
    val fullLabel: String,
    val resizeMode: Int
) {
    FIT("Fit", "Fit (Original Aspect)", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    CROP("Crop / Zoom", "Crop / Zoom (Full Screen)", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    STRETCH("Stretch", "Stretch (Fill Screen)", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    FIT_WIDTH("Fit Width", "Fit Width", AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH),
    FIT_HEIGHT("Fit Height", "Fit Height", AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT);

    fun next(): TvAspectMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

private data class TvMediaTrackOption(
    val id: String,
    val label: String,
    val subtitle: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

@OptIn(UnstableApi::class)
@Composable
fun TvVideoPlayerScreen(
    session: PlaybackSession,
    decoderMode: VideoDecoderMode = VideoDecoderMode.AUTO,
    hwTunnelingEnabled: Boolean = false,
    onSetDecoderMode: (VideoDecoderMode) -> Unit = {},
    onSetHwTunneling: (Boolean) -> Unit = {},
    onSelectStream: (Int) -> Unit,
    onPlayNextEpisode: () -> Unit,
    onSaveProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onRetry: () -> Unit = {},
    onRefreshStream: suspend (stream: ResolvedStream, forceReAuth: Boolean, useFullStbHeaders: Boolean) -> ResolvedStream? = { _, _, _ -> null },
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val playerRootFocusRequester = remember { FocusRequester() }
    val drawerTabFocusRequester = remember { FocusRequester() }
    val errorActionFocusRequester = remember { FocusRequester() }
    val latestSession by rememberUpdatedState(session)
    val latestRefreshStream by rememberUpdatedState(onRefreshStream)

    var showDrawer by remember { mutableStateOf(false) }
    var activeDrawerTab by remember { mutableStateOf(TvDrawerTab.SOURCES) }
    var showHud by remember { mutableStateOf(true) }
    var hudTrigger by remember { mutableIntStateOf(0) }
    var seekIndicatorText by remember { mutableStateOf<String?>(null) }
    var aspectIndicatorText by remember { mutableStateOf<String?>(null) }
    var statusBannerText by remember { mutableStateOf<String?>(null) }

    // Video size / crop mode (cycled directly via TV Remote UP button or Picture & Size drawer)
    var aspectMode by remember { mutableStateOf(TvAspectMode.FIT) }

    // Live Hardware & Picture Quality Diagnostics (Netflix-grade HUD badges)
    var decoderBadge by remember(decoderMode) {
        mutableStateOf(if (decoderMode == VideoDecoderMode.SW) "SW" else "HW")
    }
    var decoderNameText by remember(decoderMode) {
        mutableStateOf(
            when (decoderMode) {
                VideoDecoderMode.AUTO -> "Auto MediaCodec (HW + SW)"
                VideoDecoderMode.HW -> "Hardware MediaCodec"
                VideoDecoderMode.SW -> "Software MediaCodec"
            }
        )
    }
    var resolutionBadge by remember { mutableStateOf("") }
    var colorSpaceBadge by remember { mutableStateOf("") }

    // Track by stable stream.id so refreshing a Stalker play_token URL stays on the same source seamlessly
    var activeStreamId by remember(session.sessionId) {
        mutableStateOf(session.streams.getOrNull(session.activeStreamIndex)?.id)
    }
    var userManuallyPickedStream by remember(session.sessionId) { mutableStateOf(false) }
    var failedStreamIds by remember(session.sessionId) { mutableStateOf<Set<String>>(emptySet()) }
    var streamOverride by remember(session.sessionId) { mutableStateOf<ResolvedStream?>(null) }
    var reloadNonce by remember(session.sessionId) { mutableIntStateOf(0) }
    var recoveryAttempt by remember(session.sessionId) { mutableIntStateOf(0) }
    var isRecovering by remember(session.sessionId) { mutableStateOf(false) }
    var recoveryJob by remember(session.sessionId) { mutableStateOf<Job?>(null) }
    var pendingSeekJob by remember(session.sessionId) { mutableStateOf<Job?>(null) }
    var lastIntendedPosMs by remember(session.sessionId) { mutableLongStateOf(session.startPositionMs) }
    var pendingResumePosMs by remember(session.sessionId) { mutableStateOf<Long?>(null) }
    var hasRenderedFirstFrame by remember(session.sessionId) { mutableStateOf(false) }
    var announcedXtreamReady by remember(session.sessionId) { mutableStateOf(false) }

    val activeStream: ResolvedStream? = remember(session.streams, activeStreamId, streamOverride) {
        val override = streamOverride
        if (override != null && override.id == activeStreamId) {
            override
        } else {
            session.streams.firstOrNull { it.id == activeStreamId }
        }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPosMs by remember { mutableLongStateOf(session.startPositionMs) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var audioBoostGainMb by remember { mutableIntStateOf(0) }

    var audioTracks by remember { mutableStateOf<List<TvMediaTrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<TvMediaTrackOption>>(emptyList()) }
    var currentTracksObj by remember { mutableStateOf<Tracks>(Tracks.EMPTY) }

    // Dedicated HTTP/1.1 OkHttp client + RedirectCachingDataSource so Stalker VOD Range seeks
    // route directly to the resolved 302 edge media URL instead of re-hitting a consumed play_token.
    val playerHttpClient = remember(session.sessionId) { NetworkClients.createPlayerHttpClient() }
    val dataSourceFactory = remember(playerHttpClient) {
        RedirectCachingDataSource.Factory(OkHttpDataSource.Factory(playerHttpClient))
    }

    // TrackSelector configured for crisp 4K/1080p HDR bitrate + permanent HW tunneling preference
    val trackSelector = remember(session.sessionId, decoderMode) {
        DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setForceHighestSupportedBitrate(true)
                .setPreferredVideoMimeTypes(
                    MimeTypes.VIDEO_DOLBY_VISION,
                    MimeTypes.VIDEO_H265,
                    MimeTypes.VIDEO_AV1,
                    MimeTypes.VIDEO_H264
                )
                .setExceedVideoConstraintsIfNecessary(true)
                .setExceedRendererCapabilitiesIfNecessary(false)
                .setTunnelingEnabled(hwTunnelingEnabled && decoderMode != VideoDecoderMode.SW)
                .build()
        }
    }

    // Apply persisted HW Tunneling preference whenever toggled or when decoderMode changes
    LaunchedEffect(trackSelector, hwTunnelingEnabled, decoderMode) {
        val effectiveTunnel = hwTunnelingEnabled && decoderMode != VideoDecoderMode.SW
        trackSelector.parameters = trackSelector.buildUponParameters()
            .setTunnelingEnabled(effectiveTunnel)
            .build()
    }

    // Media3 ExoPlayer rebuilt cleanly when permanent Decoder Mode (AUTO / HW / SW) changes
    val exoPlayer = remember(session.sessionId, decoderMode) {
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setMediaCodecSelector(AdaptiveMediaCodecSelector(decoderMode))
            .setEnableDecoderFallback(true)

        val loadControl = DefaultLoadControl.Builder()
            .setTargetBufferBytes(20 * 1024 * 1024)
            .setBufferDurationsMs(12_000, 28_000, 2_000, 4_000)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)

        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(4))

        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
                playWhenReady = true
            }
    }

    var lastLoadedStreamKey by remember(session.sessionId) { mutableStateOf<String?>(null) }

    // Coalesced TV remote seek: rapid D-pad Right/Left presses accumulate smoothly and fire ONE clean Range request
    fun performDebouncedTvSeek(deltaMs: Long) {
        if (latestSession.isLiveStream) return
        val base = if (pendingSeekJob?.isActive == true) lastIntendedPosMs else exoPlayer.currentPosition.coerceAtLeast(0L)
        val maxPos = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (base + deltaMs).coerceIn(0L, maxPos)
        lastIntendedPosMs = target
        currentPosMs = target
        val sign = if (deltaMs >= 0L) "+" else "-"
        seekIndicatorText = "${sign}10s • ${formatPlayerTime(target)}"
        showHud = true
        hudTrigger++
        pendingSeekJob?.cancel()
        pendingSeekJob = coroutineScope.launch {
            delay(320L)
            exoPlayer.seekTo(target)
        }
    }

    var loudnessEnhancer by remember { mutableStateOf<LoudnessEnhancer?>(null) }

    fun applyAudioBoost(gainMb: Int) {
        audioBoostGainMb = gainMb
        runCatching {
            val audioSessionId = exoPlayer.audioSessionId
            if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
                if (loudnessEnhancer == null) {
                    loudnessEnhancer = LoudnessEnhancer(audioSessionId)
                }
                loudnessEnhancer?.setTargetGain(gainMb)
                loudnessEnhancer?.enabled = gainMb > 0
            }
        }
    }

    fun selectDecoderMode(newMode: VideoDecoderMode) {
        if (newMode == decoderMode) return
        if (!latestSession.isLiveStream) {
            val savedPos = exoPlayer.currentPosition.coerceAtLeast(currentPosMs)
            if (savedPos > 0L) {
                pendingResumePosMs = savedPos
                lastIntendedPosMs = savedPos
            }
        }
        onSetDecoderMode(newMode)
        statusBannerText = "Decoder: ${newMode.title} (Saved Permanently)"
        showHud = true
        hudTrigger++
    }

    fun applyHwTunneling(enabled: Boolean) {
        onSetHwTunneling(enabled)
        if (enabled && decoderMode == VideoDecoderMode.SW) {
            if (!latestSession.isLiveStream) {
                val savedPos = exoPlayer.currentPosition.coerceAtLeast(currentPosMs)
                if (savedPos > 0L) {
                    pendingResumePosMs = savedPos
                    lastIntendedPosMs = savedPos
                }
            }
            onSetDecoderMode(VideoDecoderMode.HW)
            statusBannerText = "HW Mode + HW Tunnel ON (Saved Permanently)"
        } else {
            statusBannerText = if (enabled) {
                "HW Video Tunneling ON (Saved Permanently)"
            } else {
                "HW Video Tunneling OFF (Saved Permanently)"
            }
        }
        showHud = true
        hudTrigger++
    }

    fun cycleAspectCropMode() {
        val next = aspectMode.next()
        aspectMode = next
        aspectIndicatorText = next.fullLabel
        showHud = true
        hudTrigger++
    }

    fun exitPlayerCleanly() {
        onSaveProgress(exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L))
        onClose()
    }

    BackHandler {
        if (showDrawer) {
            showDrawer = false
        } else {
            exitPlayerCleanly()
        }
    }

    // Auto-select highest-priority non-failed stream (IPTV resolves first in Phase 1; Stremio appends in Phase 2)
    LaunchedEffect(session.sessionId, session.streams, failedStreamIds) {
        val currentId = activeStreamId
        val currentObj = session.streams.firstOrNull { it.id == currentId }
        val topWorking = session.streams.firstOrNull { it.id !in failedStreamIds }

        if (currentId == null || currentId in failedStreamIds) {
            if (topWorking != null) {
                playbackError = null
                recoveryAttempt = 0
                streamOverride = null
                activeStreamId = topWorking.id
            }
        } else if (
            !userManuallyPickedStream &&
            topWorking != null &&
            topWorking.id != currentId &&
            (topWorking.engine == SourceEngine.XTREAM || topWorking.engine == SourceEngine.STALKER) &&
            currentObj?.engine == SourceEngine.STREMIO &&
            (
                !hasRenderedFirstFrame ||
                    isBuffering ||
                    currentPosMs < 45_000L ||
                    (topWorking.isHindiPriority && currentObj.isHindiPriority != true)
                )
        ) {
            playbackError = null
            recoveryAttempt = 0
            streamOverride = null
            activeStreamId = topWorking.id
            statusBannerText = "Switched to ${topWorking.engine.badge} IPTV (${topWorking.languageLabel}): ${topWorking.sourceName}"
            showHud = true
            hudTrigger++
        }

        val iptvCount = session.streams.count { it.engine == SourceEngine.XTREAM || it.engine == SourceEngine.STALKER }
        if (iptvCount > 0 && !announcedXtreamReady) {
            announcedXtreamReady = true
            if (activeStreamId != topWorking?.id && currentObj?.engine != SourceEngine.XTREAM && currentObj?.engine != SourceEngine.STALKER) {
                statusBannerText = "$iptvCount IPTV source(s) ready • Press ▼ DOWN to switch"
                showHud = true
                hudTrigger++
            }
        }
    }

    // Reset recovery counter after 5s of stable playback so future forward seeks get fresh retries
    LaunchedEffect(isPlaying, isBuffering, activeStreamId) {
        if (isPlaying && !isBuffering && recoveryAttempt > 0) {
            delay(5_000L)
            if (exoPlayer.isPlaying) {
                recoveryAttempt = 0
            }
        }
    }

    // Manage focus cleanly between player surface and bottom drawer
    LaunchedEffect(showDrawer) {
        if (showDrawer) {
            delay(80)
            runCatching { drawerTabFocusRequester.requestFocus() }
        } else {
            delay(60)
            runCatching { playerRootFocusRequester.requestFocus() }
        }
    }

    // Auto-hide HUD after 4.5s
    LaunchedEffect(hudTrigger, showDrawer, isPlaying) {
        if (showHud && !showDrawer && isPlaying) {
            delay(4500)
            showHud = false
        }
    }

    // Clear seek badge after 900ms
    LaunchedEffect(seekIndicatorText) {
        if (seekIndicatorText != null) {
            delay(900)
            seekIndicatorText = null
        }
    }

    // Clear aspect/crop pill after 1.8s
    LaunchedEffect(aspectIndicatorText) {
        if (aspectIndicatorText != null) {
            delay(1800)
            aspectIndicatorText = null
        }
    }

    // Clear status toast banner after 3.8s
    LaunchedEffect(statusBannerText) {
        if (statusBannerText != null) {
            delay(3800)
            statusBannerText = null
        }
    }

    // Poll playback position
    LaunchedEffect(exoPlayer) {
        while (true) {
            if (pendingSeekJob?.isActive != true && !isRecovering) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                currentPosMs = pos
                if (pos > 0L) lastIntendedPosMs = pos
                durationMs = exoPlayer.duration.coerceAtLeast(0L)
            }
            isPlaying = exoPlayer.isPlaying
            delay(500)
        }
    }

    // Attach Media3 Player + Analytics Listeners (captures real HW/SW decoder, 4K/FHD & HDR10/HLG color space)
    DisposableEffect(exoPlayer, session.sessionId) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING || isRecovering
                if (playbackState == Player.STATE_READY) {
                    isRecovering = false
                    playbackError = null
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    applyAudioBoost(audioBoostGainMb)
                    val pendingTarget = pendingResumePosMs
                    if (!latestSession.isLiveStream &&
                        pendingTarget != null &&
                        pendingTarget > 5_000L &&
                        kotlin.math.abs(exoPlayer.currentPosition - pendingTarget) > 8_000L
                    ) {
                        pendingResumePosMs = null
                        val safeTarget = if (durationMs > 0L) {
                            pendingTarget.coerceAtMost((durationMs - 5_000L).coerceAtLeast(0L))
                        } else pendingTarget
                        exoPlayer.seekTo(safeTarget)
                    } else {
                        pendingResumePosMs = null
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
                playbackError = null
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val badge = formatVideoResolutionBadge(videoSize.width, videoSize.height)
                if (badge.isNotBlank()) resolutionBadge = badge
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracksObj = tracks
                audioTracks = extractTracks(tracks, C.TRACK_TYPE_AUDIO)
                subtitleTracks = extractTracks(tracks, C.TRACK_TYPE_TEXT)
                colorSpaceBadge = extractVideoColorBadge(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                val failedId = activeStreamId
                val liveStreams = latestSession.streams
                val failedStream = streamOverride?.takeIf { it.id == failedId }
                    ?: liveStreams.firstOrNull { it.id == failedId }

                // Self-healing Stalker & IPTV seek/token recovery BEFORE blacklisting a working stream!
                val maxRecoveries = when {
                    failedStream?.stalkerMeta != null -> 3
                    failedStream?.engine == SourceEngine.XTREAM || failedStream?.engine == SourceEngine.CLOUD -> 1
                    else -> 0
                }

                if (failedStream != null && recoveryAttempt < maxRecoveries) {
                    val attempt = recoveryAttempt + 1
                    recoveryAttempt = attempt
                    isRecovering = true
                    isBuffering = true
                    playbackError = null
                    val resumeTarget = if (latestSession.isLiveStream) {
                        0L
                    } else {
                        maxOf(lastIntendedPosMs, currentPosMs, exoPlayer.currentPosition).coerceAtLeast(0L)
                    }
                    pendingResumePosMs = resumeTarget

                    recoveryJob?.cancel()
                    recoveryJob = coroutineScope.launch {
                        // Cleanly close existing sockets so single-connection Stalker servers release the slot
                        runCatching { exoPlayer.stop() }
                        runCatching {
                            playerHttpClient.dispatcher.cancelAll()
                            playerHttpClient.connectionPool.evictAll()
                        }
                        dataSourceFactory.clearRedirects()
                        delay(350L)

                        if (failedStream.stalkerMeta != null) {
                            statusBannerText = if (resumeTarget > 5_000L) {
                                "Refreshing Stalker link & resuming at ${formatPlayerTime(resumeTarget)}…"
                            } else {
                                "Refreshing Stalker stream (retry $attempt/3)…"
                            }
                            val forceReAuth = attempt >= 2
                            val useFullHeaders = attempt == 2
                            val refreshed = latestRefreshStream(failedStream, forceReAuth, useFullHeaders)
                            if (refreshed != null) {
                                streamOverride = refreshed
                                reloadNonce++
                                return@launch
                            }
                        } else {
                            statusBannerText = "Reconnecting IPTV stream…"
                            reloadNonce++
                            return@launch
                        }

                        // Refresh itself failed -> advance to backup source
                        isRecovering = false
                        val updatedFailed = if (failedId != null) failedStreamIds + failedId else failedStreamIds
                        failedStreamIds = updatedFailed
                        val nextBackup = latestSession.streams.firstOrNull { it.id !in updatedFailed }
                        if (nextBackup != null) {
                            recoveryAttempt = 0
                            streamOverride = null
                            statusBannerText = "Switching to ${nextBackup.engine.badge}: ${nextBackup.sourceName}"
                            playbackError = null
                            activeStreamId = nextBackup.id
                        } else if (latestSession.isResolvingMore) {
                            activeStreamId = null
                            isBuffering = true
                            playbackError = null
                            statusBannerText = "Waiting for Xtream / next working server…"
                        } else {
                            isBuffering = false
                            playbackError = "Playback error (${error.errorCodeName}). Press DOWN to choose another source."
                        }
                    }
                    return
                }

                isRecovering = false
                val updatedFailed = if (failedId != null) failedStreamIds + failedId else failedStreamIds
                failedStreamIds = updatedFailed

                val nextBackup = liveStreams.firstOrNull { it.id !in updatedFailed }
                if (nextBackup != null) {
                    recoveryAttempt = 0
                    streamOverride = null
                    statusBannerText = "Switching to ${nextBackup.engine.badge}: ${nextBackup.sourceName}"
                    playbackError = null
                    activeStreamId = nextBackup.id
                } else if (latestSession.isResolvingMore) {
                    activeStreamId = null
                    isBuffering = true
                    playbackError = null
                    statusBannerText = "Waiting for Xtream / next working server…"
                } else {
                    isBuffering = false
                    playbackError = "Playback error (${error.errorCodeName}). Press DOWN to choose another source."
                }
            }
        }

        val analyticsListener = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                decoderNameText = decoderName
                val isSoftware = AdaptiveMediaCodecSelector.isSoftwareCodecName(decoderName)
                decoderBadge = if (isSoftware) "SW" else "HW"
            }
        }

        exoPlayer.addListener(listener)
        exoPlayer.addAnalyticsListener(analyticsListener)
        onDispose {
            recoveryJob?.cancel()
            pendingSeekJob?.cancel()
            exoPlayer.removeListener(listener)
            exoPlayer.removeAnalyticsListener(analyticsListener)
        }
    }

    // Load active stream when exoPlayer (e.g. decoder mode switch), activeStreamId, or reloadNonce changes
    LaunchedEffect(exoPlayer, activeStreamId, reloadNonce, session.sessionId) {
        val targetId = activeStreamId ?: return@LaunchedEffect
        val baseStream = streamOverride?.takeIf { it.id == targetId }
            ?: latestSession.streams.firstOrNull { it.id == targetId }
            ?: return@LaunchedEffect

        val resumePos = if (!latestSession.isLiveStream) {
            pendingResumePosMs
                ?: if (lastIntendedPosMs > 5_000L) lastIntendedPosMs
                else if (exoPlayer.currentPosition > 5_000L) exoPlayer.currentPosition
                else latestSession.startPositionMs
        } else 0L

        playbackError = null
        isBuffering = true
        hasRenderedFirstFrame = false

        val nextKey = "${baseStream.id}|${baseStream.url}|$reloadNonce"
        if (lastLoadedStreamKey != nextKey) {
            dataSourceFactory.clearRedirects()
            lastLoadedStreamKey = nextKey
        }

        // If this is a lazy Stalker backup candidate, mint its fresh create_link URL right now!
        val stream = if (baseStream.isLazyStalkerUrl && baseStream.stalkerMeta != null) {
            statusBannerText = "Activating Stalker link: ${baseStream.sourceName}…"
            val activated = latestRefreshStream(baseStream, false, false)
            if (activated == null) {
                failedStreamIds = failedStreamIds + targetId
                return@LaunchedEffect
            }
            streamOverride = activated
            lastLoadedStreamKey = "${activated.id}|${activated.url}|$reloadNonce"
            activated
        } else {
            baseStream
        }

        val defaultUa = if (stream.engine == SourceEngine.STREMIO) {
            StremioClient.BROWSER_USER_AGENT
        } else {
            "Lavf/58.76.100"
        }
        val mergedHeaders = buildMap {
            put("User-Agent", defaultUa)
            putAll(stream.headers)
        }
        dataSourceFactory.setDefaultRequestProperties(mergedHeaders)

        val itemBuilder = Media3Item.Builder().setUri(Uri.parse(stream.url))
        val lowerUrl = stream.url.lowercase(Locale.US)
        when {
            lowerUrl.contains(".m3u8") -> itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            lowerUrl.contains(".mpd") -> itemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        if (stream.subtitleUrls.isNotEmpty()) {
            val subConfigs = stream.subtitleUrls.mapIndexed { idx, subUrl ->
                Media3Item.SubtitleConfiguration.Builder(Uri.parse(subUrl))
                    .setMimeType(if (subUrl.endsWith(".vtt", true)) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                    .setLabel("External CC ${idx + 1}")
                    .setLanguage("en")
                    .build()
            }
            itemBuilder.setSubtitleConfigurations(subConfigs)
        }

        exoPlayer.setMediaItem(itemBuilder.build(), if (resumePos > 5_000L) resumePos else 0L)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    // Release ExoPlayer + audio enhancer whenever decoder mode switches or player exits
    DisposableEffect(exoPlayer) {
        onDispose {
            runCatching {
                onSaveProgress(exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L))
            }
            runCatching {
                loudnessEnhancer?.enabled = false
                loudnessEnhancer?.release()
            }
            loudnessEnhancer = null
            runCatching {
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                exoPlayer.release()
            }
        }
    }

    // Release OkHttp sockets only when leaving the playback session
    DisposableEffect(playerHttpClient) {
        onDispose {
            runCatching {
                playerHttpClient.dispatcher.cancelAll()
                playerHttpClient.connectionPool.evictAll()
            }
        }
    }

    val effectiveError = playbackError ?: session.resolutionError

    // Move D-Pad focus onto the error overlay buttons when playback fails / zero sources found
    LaunchedEffect(effectiveError, showDrawer) {
        if (effectiveError != null && !showDrawer) {
            delay(80L)
            runCatching { errorActionFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerRootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (showDrawer) {
                    return@onPreviewKeyEvent false
                }
                // Let D-Pad navigate Retry Scan / Open Sources / Decoder / Exit freely when an error overlay is shown
                if (effectiveError != null && activeStream == null) {
                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Menu) {
                        showDrawer = true
                        showHud = true
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.DirectionLeft, Key.MediaRewind -> {
                            performDebouncedTvSeek(-10_000L)
                            true
                        }
                        Key.DirectionRight, Key.MediaFastForward -> {
                            performDebouncedTvSeek(10_000L)
                            true
                        }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                            } else {
                                exoPlayer.play()
                            }
                            showHud = true
                            hudTrigger++
                            true
                        }
                        // TV Remote UP button -> Instantly cycle Screen Size / Aspect Crop (Fit -> Crop/Zoom -> Stretch -> Fit Width -> Fit Height)
                        Key.DirectionUp -> {
                            cycleAspectCropMode()
                            true
                        }
                        // TV Remote DOWN / MENU -> Open Sources, Picture & Size, Audio, Subtitles drawer
                        Key.DirectionDown, Key.Menu -> {
                            showDrawer = true
                            showHud = true
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .testTag("tv_video_player_screen")
    ) {
        // Native Hardware SurfaceView Video Output (preserves true HDR10 / HLG / Dolby Vision / Wide Color Gamut)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = aspectMode.resizeMode
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    setKeepContentOnPlayerReset(false)
                    keepScreenOn = true
                    isFocusable = false
                    isFocusableInTouchMode = false
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) view.player = exoPlayer
                if (view.resizeMode != aspectMode.resizeMode) {
                    view.resizeMode = aspectMode.resizeMode
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Status toast banner (e.g. "Switched to XTREAM", "Xtream IPTV source ready")
        AnimatedVisibility(
            visible = statusBannerText != null && !showDrawer,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 86.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xE0141418),
                border = BorderStroke(1.5.dp, TvColors.MatchGreen)
            ) {
                Text(
                    text = statusBannerText.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }

        // Aspect / Crop Mode Pill shown when pressing Remote UP
        AnimatedVisibility(
            visible = aspectIndicatorText != null && !showDrawer,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = Color(0xE6141418),
                border = BorderStroke(2.dp, Color.White)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
                ) {
                    Icon(
                        imageVector = TvIcons.AspectRatio,
                        contentDescription = null,
                        tint = TvColors.NetflixRed,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "SCREEN SIZE / CROP",
                            style = MaterialTheme.typography.labelSmall,
                            color = TvColors.TextSecondary
                        )
                        Text(
                            text = aspectIndicatorText.orEmpty(),
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Buffering / Resolving / Error Center Overlay
        if ((isBuffering || activeStream == null || effectiveError != null) && !showDrawer) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xE80D0D10))
                    .padding(horizontal = 28.dp, vertical = 22.dp)
            ) {
                if (effectiveError == null) {
                    CircularProgressIndicator(
                        color = TvColors.NetflixRed,
                        modifier = Modifier.size(42.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                }
                Text(
                    text = effectiveError ?: session.resolutionStatus.ifBlank { "Buffering stream…" },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (effectiveError != null) Color(0xFFFF7A7A) else Color.White
                )
                if (session.streams.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    val xtreamCount = session.streams.count { it.engine == SourceEngine.XTREAM }
                    val summary = if (xtreamCount > 0) {
                        "${session.streams.size} source(s) ($xtreamCount Xtream) • Press ▼ DOWN for Sources"
                    } else {
                        "${session.streams.size} source(s) • Press ▼ DOWN for Sources / Picture / Audio / Subtitles"
                    }
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TvColors.TextSecondary
                    )
                } else if (session.checkedSources.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Checked ${session.checkedSources.size}/${session.totalSources.coerceAtLeast(session.checkedSources.size)} source(s) • Open Sources to view per-server scan details",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TvColors.TextSecondary
                    )
                }
                if (effectiveError != null) {
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvActionButton(
                            text = "Open Sources (${session.streams.size})",
                            icon = TvIcons.Tune,
                            isPrimary = session.streams.isNotEmpty(),
                            focusRequester = if (session.streams.isNotEmpty()) errorActionFocusRequester else null,
                            onClick = {
                                activeDrawerTab = TvDrawerTab.SOURCES
                                showDrawer = true
                            },
                            testTagName = "tv_error_open_sources"
                        )
                        if (!session.isLiveStream) {
                            TvActionButton(
                                text = "Retry Scan",
                                icon = Icons.Rounded.Refresh,
                                isPrimary = session.streams.isEmpty(),
                                focusRequester = if (session.streams.isEmpty()) errorActionFocusRequester else null,
                                onClick = {
                                    recoveryJob?.cancel()
                                    isRecovering = false
                                    recoveryAttempt = 0
                                    streamOverride = null
                                    failedStreamIds = emptySet()
                                    playbackError = null
                                    userManuallyPickedStream = false
                                    onRetry()
                                },
                                testTagName = "tv_error_retry_scan"
                            )
                        }
                        TvActionButton(
                            text = "Decoder (${decoderMode.shortLabel})",
                            icon = TvIcons.Hd,
                            isPrimary = false,
                            onClick = {
                                activeDrawerTab = TvDrawerTab.PICTURE
                                showDrawer = true
                            },
                            testTagName = "tv_error_decoder_button"
                        )
                        TvActionButton(
                            text = "Exit",
                            icon = Icons.Rounded.Close,
                            isPrimary = false,
                            onClick = { exitPlayerCleanly() },
                            testTagName = "tv_error_exit_button"
                        )
                    }
                }
            }
        }

        // Seek -10s / +10s Visual Feedback Pill
        AnimatedVisibility(
            visible = seekIndicatorText != null && aspectIndicatorText == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = Color(0xDD141414),
                border = BorderStroke(2.dp, TvColors.NetflixRed)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = if (seekIndicatorText?.startsWith("-") == true) TvIcons.Replay10 else TvIcons.Forward10,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = seekIndicatorText.orEmpty(),
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                }
            }
        }

        // Top & Bottom OSD Overlay when HUD visible & Drawer closed
        AnimatedVisibility(
            visible = showHud && !showDrawer,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Info Bar with Live HW / Resolution / HDR Badges
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xDF000000), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 24.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.displayTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(5.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Hardware / Software / Auto Decoder Badge
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (decoderBadge == "HW") TvColors.MatchGreen else TvColors.GoldAccent)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (decoderMode == VideoDecoderMode.AUTO) {
                                        "AUTO • $decoderBadge"
                                    } else {
                                        "$decoderBadge DECODER"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.Black,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (resolutionBadge.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.White.copy(alpha = 0.2f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = resolutionBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            if (colorSpaceBadge.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(TvColors.GoldAccent)
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = colorSpaceBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Black,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            if (activeStream != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(engineBadgeColor(activeStream.engine))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = activeStream.engine.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Black
                                    )
                                }
                                if (activeStream.isHindiPriority) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(TvColors.MatchGreen)
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = activeStream.languageLabel.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.Black
                                        )
                                    }
                                }
                                Text(
                                    text = activeStream.sourceName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TvColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (session.isLiveStream) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(TvColors.NetflixRed)
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "LIVE TV",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }
                }

                // Bottom Playback Progress & Remote Key Legend
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color(0xEE0A0A0C))
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 24.dp)
                ) {
                    if (!session.isLiveStream && durationMs > 0L) {
                        val fraction = (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = formatPlayerTime(currentPosMs),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                            Text(
                                text = formatPlayerTime(durationMs),
                                style = MaterialTheme.typography.labelLarge,
                                color = TvColors.TextSecondary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { fraction },
                            color = TvColors.NetflixRed,
                            trackColor = Color.White.copy(alpha = 0.25f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Spacer(Modifier.height(14.dp))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            TvRemoteHint(
                                icon = if (isPlaying) TvIcons.Pause else Icons.Rounded.PlayArrow,
                                text = "OK: ${if (isPlaying) "Pause" else "Play"}"
                            )
                            if (!session.isLiveStream) {
                                TvRemoteHint(
                                    icon = TvIcons.Forward10,
                                    text = "◀/▶: ±10s"
                                )
                            }
                            TvRemoteHint(
                                icon = TvIcons.AspectRatio,
                                text = "▲ UP: Size (${aspectMode.shortLabel})"
                            )
                            val iptvReadyCount = session.streams.count {
                                it.engine == SourceEngine.XTREAM || it.engine == SourceEngine.STALKER
                            }
                            val sourcesHint = if (iptvReadyCount > 0) {
                                "▼ DOWN: Sources (${session.streams.size} • $iptvReadyCount IPTV) • Picture • Audio"
                            } else {
                                "▼ DOWN: Sources (${session.streams.size}) • Picture • Audio • CC"
                            }
                            TvRemoteHint(
                                icon = TvIcons.Tune,
                                text = sourcesHint
                            )
                        }

                        if (session.isResolvingMore) {
                            Text(
                                text = session.resolutionStatus.ifBlank { "Scanning Xtream…" },
                                style = MaterialTheme.typography.labelMedium,
                                color = TvColors.MatchGreen,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // D-Pad Focused Sources / Picture & Size / Audio / Subtitles Bottom Panel (Opened via DPAD_DOWN)
        AnimatedVisibility(
            visible = showDrawer,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = Color(0xF5141418),
                border = BorderStroke(1.5.dp, TvColors.SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(366.dp)
                    .testTag("tv_player_drawer")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp, vertical = 18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TvDrawerTab.entries.forEachIndexed { idx, tab ->
                                val iptvCount = session.streams.count {
                                    it.engine == SourceEngine.XTREAM || it.engine == SourceEngine.STALKER
                                }
                                val label = when (tab) {
                                    TvDrawerTab.SOURCES -> if (iptvCount > 0) {
                                        "Sources (${session.streams.size} • $iptvCount IPTV)"
                                    } else {
                                        "Sources (${session.streams.size})"
                                    }
                                    TvDrawerTab.PICTURE -> "Picture & Size"
                                    TvDrawerTab.AUDIO -> "Audio (${audioTracks.size})"
                                    TvDrawerTab.SUBTITLES -> "Subtitles (${subtitleTracks.size})"
                                }
                                TvFilterChip(
                                    label = label,
                                    selected = activeDrawerTab == tab,
                                    focusRequester = if (idx == 0) drawerTabFocusRequester else null,
                                    onClick = { activeDrawerTab = tab },
                                    testTagName = "tv_drawer_tab_${tab.name.lowercase()}"
                                )
                            }
                            if (session.nextEpisode != null) {
                                TvActionButton(
                                    text = "Next Ep",
                                    icon = TvIcons.SkipNext,
                                    isPrimary = false,
                                    onClick = {
                                        showDrawer = false
                                        onPlayNextEpisode()
                                    }
                                )
                            }
                        }

                        TvActionButton(
                            text = "Close",
                            icon = Icons.Rounded.Close,
                            isPrimary = false,
                            onClick = { showDrawer = false },
                            testTagName = "tv_drawer_close"
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    when (activeDrawerTab) {
                        TvDrawerTab.SOURCES -> {
                            if (session.streams.isEmpty()) {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(bottom = 12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    item(key = "empty_sources_summary") {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = if (session.isResolvingMore) {
                                                    session.resolutionStatus.ifBlank { "Scanning Xtream, Stalker & Stremio sources…" }
                                                } else {
                                                    session.resolutionError ?: "No working sources matched '${session.mediaItem.title}'."
                                                },
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (session.isResolvingMore) TvColors.MatchGreen else Color(0xFFFF8A8A),
                                                modifier = Modifier.weight(1f).padding(end = 12.dp)
                                            )
                                            if (!session.isLiveStream && !session.isResolvingMore) {
                                                TvActionButton(
                                                    text = "Retry Scan",
                                                    icon = Icons.Rounded.Refresh,
                                                    isPrimary = true,
                                                    onClick = {
                                                        showDrawer = false
                                                        recoveryJob?.cancel()
                                                        isRecovering = false
                                                        recoveryAttempt = 0
                                                        streamOverride = null
                                                        failedStreamIds = emptySet()
                                                        playbackError = null
                                                        userManuallyPickedStream = false
                                                        onRetry()
                                                    },
                                                    testTagName = "tv_drawer_retry_scan"
                                                )
                                            }
                                        }
                                    }
                                    if (session.checkedSources.isNotEmpty()) {
                                        itemsIndexed(
                                            session.checkedSources,
                                            key = { idx, entry -> "scan_${entry.engine}_${entry.sourceName}_$idx" }
                                        ) { _, entry ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = TvColors.Surface,
                                                border = BorderStroke(1.dp, TvColors.SubtleBorder),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(engineBadgeColor(entry.engine))
                                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                                        ) {
                                                            Text(
                                                                text = entry.engine.badge,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = Color.Black,
                                                                fontWeight = FontWeight.Bold
                                                            )
                                                        }
                                                        Text(
                                                            text = entry.sourceName,
                                                            style = MaterialTheme.typography.titleSmall,
                                                            color = Color.White,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Text(
                                                        text = entry.note.ifBlank { "0 links" },
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = if (entry.foundCount > 0) TvColors.MatchGreen else TvColors.TextSecondary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(bottom = 12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsIndexed(session.streams, key = { i, s -> "${s.id}_$i" }) { index, stream ->
                                        TvStreamSourceRow(
                                            stream = stream,
                                            isActive = stream.id == activeStreamId,
                                            isFailed = stream.id in failedStreamIds,
                                            onClick = {
                                                userManuallyPickedStream = true
                                                recoveryJob?.cancel()
                                                isRecovering = false
                                                recoveryAttempt = 0
                                                streamOverride = null
                                                failedStreamIds = failedStreamIds - stream.id
                                                playbackError = null
                                                activeStreamId = stream.id
                                                reloadNonce++
                                                onSelectStream(index)
                                                showDrawer = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        TvDrawerTab.PICTURE -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(bottom = 12.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                item(key = "aspect_modes_row") {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = TvIcons.AspectRatio,
                                                contentDescription = null,
                                                tint = TvColors.NetflixRed,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = "Screen Size & Crop (Shortcut: Remote ▲ UP)",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = Color.White
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            TvAspectMode.entries.forEach { mode ->
                                                TvFilterChip(
                                                    label = mode.shortLabel,
                                                    selected = aspectMode == mode,
                                                    onClick = {
                                                        aspectMode = mode
                                                        aspectIndicatorText = mode.fullLabel
                                                    },
                                                    testTagName = "tv_aspect_${mode.name.lowercase()}"
                                                )
                                            }
                                        }
                                    }
                                }

                                item(key = "hw_status_card") {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = TvColors.Surface,
                                        border = BorderStroke(1.dp, TvColors.SubtleBorder),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(
                                                        imageVector = TvIcons.Hd,
                                                        contentDescription = null,
                                                        tint = if (decoderBadge == "HW") TvColors.MatchGreen else TvColors.GoldAccent,
                                                        modifier = Modifier.size(28.dp)
                                                    )
                                                    Column {
                                                        Text(
                                                            text = "Video Decoder: ${decoderMode.title} • Active: $decoderBadge (${resolutionBadge.ifBlank { "Auto" }} ${colorSpaceBadge.ifBlank { "Wide Color" }})",
                                                            style = MaterialTheme.typography.titleMedium,
                                                            color = Color.White
                                                        )
                                                        Text(
                                                            text = "Active Codec: $decoderNameText • Saved permanently across all movies",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = TvColors.TextSecondary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }

                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                VideoDecoderMode.entries.forEach { mode ->
                                                    TvFilterChip(
                                                        label = mode.title,
                                                        selected = decoderMode == mode,
                                                        onClick = { selectDecoderMode(mode) },
                                                        testTagName = "tv_decoder_mode_${mode.name.lowercase()}"
                                                    )
                                                }
                                                TvFilterChip(
                                                    label = if (hwTunnelingEnabled) "HW Tunnel: ON" else "HW Tunnel: OFF",
                                                    selected = hwTunnelingEnabled && decoderMode != VideoDecoderMode.SW,
                                                    onClick = { applyHwTunneling(!hwTunnelingEnabled) },
                                                    testTagName = "tv_hw_tunnel_toggle"
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        TvDrawerTab.AUDIO -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 12.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                item(key = "audio_boost_row") {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = TvIcons.GraphicEq,
                                            contentDescription = null,
                                            tint = TvColors.NetflixRed
                                        )
                                        Text(
                                            text = "Audio Boost:",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Color.White
                                        )
                                        listOf(0 to "Normal (100%)", 600 to "Boost (150%)", 1200 to "Max (200%)").forEach { (gain, label) ->
                                            TvFilterChip(
                                                label = label,
                                                selected = audioBoostGainMb == gain,
                                                onClick = { applyAudioBoost(gain) }
                                            )
                                        }
                                    }
                                }

                                if (audioTracks.isEmpty()) {
                                    item(key = "no_audio_tracks") {
                                        Text(
                                            text = "Default stream audio track active.",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = TvColors.TextSecondary,
                                            modifier = Modifier.padding(top = 8.dp)
                                        )
                                    }
                                } else {
                                    itemsIndexed(audioTracks, key = { _, t -> t.id }) { _, track ->
                                        TvTrackOptionRow(
                                            title = track.label,
                                            subtitle = track.subtitle,
                                            isSelected = track.isSelected,
                                            onClick = {
                                                selectTrack(exoPlayer, currentTracksObj, C.TRACK_TYPE_AUDIO, track.groupIndex, track.trackIndex)
                                                showDrawer = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        TvDrawerTab.SUBTITLES -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 12.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                item(key = "sub_off") {
                                    val anySubSelected = subtitleTracks.any { it.isSelected }
                                    TvTrackOptionRow(
                                        title = "Subtitles Off",
                                        subtitle = "Disable all closed captions and subtitle tracks",
                                        isSelected = !anySubSelected,
                                        onClick = {
                                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                .buildUpon()
                                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                                .build()
                                            showDrawer = false
                                        }
                                    )
                                }
                                itemsIndexed(subtitleTracks, key = { _, t -> t.id }) { _, track ->
                                    TvTrackOptionRow(
                                        title = track.label,
                                        subtitle = track.subtitle,
                                        isSelected = track.isSelected,
                                        onClick = {
                                            selectTrack(exoPlayer, currentTracksObj, C.TRACK_TYPE_TEXT, track.groupIndex, track.trackIndex)
                                            showDrawer = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvStreamSourceRow(
    stream: ResolvedStream,
    isActive: Boolean,
    isFailed: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = when {
            isFocused -> Color.White
            isActive -> TvColors.NetflixRed.copy(alpha = 0.22f)
            else -> TvColors.Surface
        },
        contentColor = if (isFocused) Color(0xFF141414) else Color.White,
        border = BorderStroke(
            width = if (isFocused) 3.dp else 1.dp,
            color = when {
                isFocused -> TvColors.NetflixRed
                isActive -> TvColors.NetflixRed
                else -> TvColors.SubtleBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tv_stream_source_${stream.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(engineBadgeColor(stream.engine))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = stream.engine.badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Black,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (stream.isHindiPriority) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(TvColors.MatchGreen)
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = stream.languageLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.Black,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stream.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildString {
                        append("${stream.sourceName} • ${stream.quality} • ${stream.languageLabel}")
                        if (isFailed) append(" • Failed (tap to retry)")
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isFocused) Color(0xFF404040) else if (isFailed) Color(0xFFFF8A8A) else TvColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isActive) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Active stream",
                    tint = if (isFocused) TvColors.NetflixRed else TvColors.MatchGreen,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun TvTrackOptionRow(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = when {
            isFocused -> Color.White
            isSelected -> TvColors.NetflixRed.copy(alpha = 0.22f)
            else -> TvColors.Surface
        },
        contentColor = if (isFocused) Color(0xFF141414) else Color.White,
        border = BorderStroke(
            width = if (isFocused) 3.dp else 1.dp,
            color = if (isFocused) TvColors.NetflixRed else if (isSelected) TvColors.NetflixRed else TvColors.SubtleBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = TvIcons.ClosedCaption,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(text = title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isFocused) Color(0xFF404040) else TvColors.TextSecondary
                        )
                    }
                }
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected",
                    tint = if (isFocused) TvColors.NetflixRed else TvColors.MatchGreen
                )
            }
        }
    }
}

@Composable
private fun TvRemoteHint(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = TvColors.NetflixRed,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.9f)
        )
    }
}

private fun formatVideoResolutionBadge(width: Int, height: Int): String = when {
    height >= 2100 || width >= 3800 -> "4K UHD"
    height >= 1400 || width >= 2500 -> "2K QHD"
    height >= 1000 || width >= 1900 -> "1080p FHD"
    height >= 700 || width >= 1200 -> "720p HD"
    height > 0 -> "${height}p"
    else -> ""
}

@OptIn(UnstableApi::class)
private fun extractVideoColorBadge(tracks: Tracks): String {
    for (group in tracks.groups) {
        if (group.type == C.TRACK_TYPE_VIDEO) {
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    val format = group.getTrackFormat(i)
                    if (format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) return "DOLBY VISION"
                    val colorInfo = format.colorInfo
                    if (colorInfo != null && ColorInfo.isTransferHdr(colorInfo)) {
                        return when (colorInfo.colorTransfer) {
                            C.COLOR_TRANSFER_HLG -> "HLG HDR"
                            C.COLOR_TRANSFER_ST2084 -> "HDR10"
                            else -> "HDR"
                        }
                    }
                    if (colorInfo?.colorSpace == C.COLOR_SPACE_BT2020) return "BT.2020"
                }
            }
        }
    }
    return ""
}

private fun extractTracks(tracks: Tracks, trackType: Int): List<TvMediaTrackOption> {
    val result = mutableListOf<TvMediaTrackOption>()
    tracks.groups.forEachIndexed { groupIdx, group ->
        if (group.type == trackType) {
            for (trackIdx in 0 until group.length) {
                val format = group.getTrackFormat(trackIdx)
                val lang = format.language?.let { code ->
                    Locale.forLanguageTag(code).displayLanguage.takeIf { it.isNotBlank() } ?: code.uppercase()
                } ?: "Track ${result.size + 1}"
                val label = format.label?.takeIf { it.isNotBlank() } ?: lang
                val meta = listOfNotNull(
                    format.sampleMimeType?.substringAfter("/")?.uppercase(),
                    if (format.channelCount > 0) "${format.channelCount}ch" else null
                ).joinToString(" • ")
                result.add(
                    TvMediaTrackOption(
                        id = "${trackType}_${groupIdx}_$trackIdx",
                        label = label,
                        subtitle = meta,
                        groupIndex = groupIdx,
                        trackIndex = trackIdx,
                        isSelected = group.isTrackSelected(trackIdx)
                    )
                )
            }
        }
    }
    return result
}

private fun selectTrack(
    player: ExoPlayer,
    tracks: Tracks,
    trackType: Int,
    groupIndex: Int,
    trackIndex: Int
) {
    val group = tracks.groups.getOrNull(groupIndex) ?: return
    val params = player.trackSelectionParameters
        .buildUpon()
        .setTrackTypeDisabled(trackType, false)
        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(trackIndex)))
        .build()
    player.trackSelectionParameters = params
}

private fun formatPlayerTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
