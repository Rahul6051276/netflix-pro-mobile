package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.runtime.rememberCoroutineScope
import androidx.media3.common.C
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
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.local.VideoDecoderMode
import com.example.data.model.PlaybackSession
import com.example.data.model.ResolvedStream
import com.example.data.model.SourceEngine
import com.example.data.remote.NetworkClients
import com.example.data.remote.RedirectCachingDataSource
import com.example.data.remote.StremioClient
import com.example.player.AdaptiveMediaCodecSelector
import com.example.ui.theme.NetflixDivider
import com.example.ui.theme.NetflixGold
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixSurfaceVariant
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class AspectMode(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    CROP("Crop", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    STRETCH("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL)
}

@OptIn(UnstableApi::class)
@Composable
fun MobileVideoPlayerScreen(
    session: PlaybackSession,
    decoderMode: VideoDecoderMode = VideoDecoderMode.AUTO,
    hwTunnelingEnabled: Boolean = false,
    onSetDecoderMode: (VideoDecoderMode) -> Unit = {},
    onSetHwTunneling: (Boolean) -> Unit = {},
    onClose: () -> Unit,
    onSaveProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onNextEpisode: () -> Unit,
    onRetry: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onRefreshStream: suspend (stream: ResolvedStream, forceReAuth: Boolean, useFullStbHeaders: Boolean) -> ResolvedStream? = { _, _, _ -> null }
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val coroutineScope = rememberCoroutineScope()
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxSystemVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val latestSession by rememberUpdatedState(session)
    val latestRefreshStream by rememberUpdatedState(onRefreshStream)

    // Track by stable stream.id so refreshing a Stalker play_token URL stays on the same source seamlessly
    var activeStreamId by remember(session.sessionId) {
        mutableStateOf(session.streams.getOrNull(session.activeStreamIndex)?.id)
    }
    var failedStreamIds by remember(session.sessionId) { mutableStateOf<Set<String>>(emptySet()) }
    var streamOverride by remember(session.sessionId) { mutableStateOf<ResolvedStream?>(null) }
    var reloadNonce by remember(session.sessionId) { mutableIntStateOf(0) }
    var recoveryAttempt by remember(session.sessionId) { mutableIntStateOf(0) }
    var isRecovering by remember(session.sessionId) { mutableStateOf(false) }
    var recoveryJob by remember(session.sessionId) { mutableStateOf<Job?>(null) }
    var pendingSeekJob by remember(session.sessionId) { mutableStateOf<Job?>(null) }
    var lastIntendedPositionMs by remember(session.sessionId) { mutableLongStateOf(session.startPositionMs) }
    var pendingResumePositionMs by remember(session.sessionId) { mutableStateOf<Long?>(null) }

    val currentStream: ResolvedStream? = remember(session.streams, activeStreamId, streamOverride) {
        val override = streamOverride
        if (override != null && override.id == activeStreamId) {
            override
        } else {
            session.streams.firstOrNull { it.id == activeStreamId }
        }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPositionMs by remember { mutableLongStateOf(session.startPositionMs) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekSliderValue by remember { mutableFloatStateOf(0f) }

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showUnlockHint by remember { mutableStateOf(false) }
    var showStreamsDrawer by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showDecoderDialog by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(AspectMode.FIT) }

    // Live diagnostics badges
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
    var statusToast by remember { mutableStateOf<String?>(null) }

    // Track lists
    var audioTracks by remember { mutableStateOf<List<PlayerTrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<PlayerTrackOption>>(emptyList()) }
    var subtitlesDisabled by remember { mutableStateOf(false) }

    // Brightness (5%..100%) and Volume + Boost (0%..200%)
    var brightnessPercent by remember {
        val current = activity?.window?.attributes?.screenBrightness ?: -1f
        val init = if (current in 0.05f..1.0f) (current * 100).toInt() else 65
        mutableIntStateOf(init)
    }
    var volumePercent by remember {
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableIntStateOf(((curVol.toFloat() / maxSystemVolume.toFloat()) * 100f).toInt().coerceIn(0, 100))
    }
    var hudType by remember { mutableStateOf<GestureHudType?>(null) }
    var hudValue by remember { mutableIntStateOf(0) }
    var loudnessEnhancer by remember { mutableStateOf<LoudnessEnhancer?>(null) }

    // Dedicated HTTP/1.1 OkHttp client + RedirectCachingDataSource so Stalker VOD Range seeks
    // route straight to the resolved edge server instead of hitting a consumed single-use play_token.
    val okHttpClient = remember(session.sessionId) { NetworkClients.createPlayerHttpClient() }
    val dataSourceFactory = remember(okHttpClient) {
        RedirectCachingDataSource.Factory(OkHttpDataSource.Factory(okHttpClient))
    }

    // TrackSelector with persistent HW Video Tunneling preference
    val trackSelector = remember(session.sessionId, decoderMode) {
        DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTunnelingEnabled(hwTunnelingEnabled && decoderMode != VideoDecoderMode.SW)
                .build()
        }
    }

    LaunchedEffect(trackSelector, hwTunnelingEnabled, decoderMode) {
        val effectiveTunnel = hwTunnelingEnabled && decoderMode != VideoDecoderMode.SW
        trackSelector.parameters = trackSelector.buildUponParameters()
            .setTunnelingEnabled(effectiveTunnel)
            .build()
    }

    // Build ExoPlayer with permanent AdaptiveMediaCodecSelector (AUTO / HW / SW) + CBR-seeking extractors
    val exoPlayer = remember(session.sessionId, decoderMode) {
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setMediaCodecSelector(AdaptiveMediaCodecSelector(decoderMode))
            .setEnableDecoderFallback(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                10_000, // minBufferMs
                24_000, // maxBufferMs
                2_000,  // bufferForPlaybackMs
                4_000   // bufferForPlaybackAfterRebufferMs
            )
            .setTargetBufferBytes(16 * 1024 * 1024)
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
            .build().apply {
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
                playWhenReady = true
            }
    }

    var lastLoadedStreamKey by remember(session.sessionId) { mutableStateOf<String?>(null) }

    fun selectDecoderMode(newMode: VideoDecoderMode) {
        if (newMode == decoderMode) return
        val savedPos = exoPlayer.currentPosition.coerceAtLeast(currentPositionMs)
        if (savedPos > 0L) {
            pendingResumePositionMs = savedPos
            lastIntendedPositionMs = savedPos
        }
        onSetDecoderMode(newMode)
        statusToast = "Decoder: ${newMode.title} (Saved Permanently)"
    }

    fun toggleHwTunneling(enabled: Boolean) {
        onSetHwTunneling(enabled)
        if (enabled && decoderMode == VideoDecoderMode.SW) {
            val savedPos = exoPlayer.currentPosition.coerceAtLeast(currentPositionMs)
            if (savedPos > 0L) {
                pendingResumePositionMs = savedPos
                lastIntendedPositionMs = savedPos
            }
            onSetDecoderMode(VideoDecoderMode.HW)
            statusToast = "HW Mode + HW Tunnel ON (Saved Permanently)"
        } else {
            statusToast = if (enabled) {
                "HW Video Tunneling ON (Saved Permanently)"
            } else {
                "HW Video Tunneling OFF (Saved Permanently)"
            }
        }
    }

    // Coalesced relative seek (rapid +10s / -10s taps issue ONE clean Range request on single-connection IPTV servers)
    fun performDebouncedRelativeSeek(deltaMs: Long) {
        val base = if (pendingSeekJob?.isActive == true) lastIntendedPositionMs else exoPlayer.currentPosition.coerceAtLeast(0L)
        val maxPos = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (base + deltaMs).coerceIn(0L, maxPos)
        lastIntendedPositionMs = target
        currentPositionMs = target
        if (durationMs > 0L) {
            seekSliderValue = (target.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        }
        statusToast = if (deltaMs >= 0) "+${deltaMs / 1000}s → ${formatTimeMs(target)}" else "${deltaMs / 1000}s → ${formatTimeMs(target)}"
        pendingSeekJob?.cancel()
        pendingSeekJob = coroutineScope.launch {
            delay(260L)
            exoPlayer.seekTo(target)
        }
    }

    fun performDirectSeek(targetMs: Long) {
        pendingSeekJob?.cancel()
        val maxPos = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val clamped = targetMs.coerceIn(0L, maxPos)
        lastIntendedPositionMs = clamped
        currentPositionMs = clamped
        exoPlayer.seekTo(clamped)
    }

    // Release ExoPlayer & LoudnessEnhancer whenever decoderMode switches or player exits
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

    // Release OkHttp sockets only when exiting this session
    DisposableEffect(okHttpClient) {
        onDispose {
            runCatching {
                okHttpClient.dispatcher.cancelAll()
                okHttpClient.connectionPool.evictAll()
            }
        }
    }

    // Enter fullscreen landscape immersive mode & keep screen on; restore orientation on exit
    DisposableEffect(Unit) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.let { act ->
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity?.let { act ->
                act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val lp = act.window.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                act.window.attributes = lp
                act.requestedOrientation = prevOrientation
                val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Auto-pick the highest-priority non-failed stream as soon as streams arrive progressively
    LaunchedEffect(session.sessionId, session.streams, failedStreamIds) {
        val currentId = activeStreamId
        if (currentId == null || currentId in failedStreamIds) {
            val nextCandidate = session.streams.firstOrNull { it.id !in failedStreamIds }
            if (nextCandidate != null) {
                recoveryAttempt = 0
                streamOverride = null
                activeStreamId = nextCandidate.id
            }
        }
    }

    // Reset recovery counter after stable continuous playback so future seeks also get full 3 retries
    LaunchedEffect(isPlaying, isBuffering, activeStreamId) {
        if (isPlaying && !isBuffering && recoveryAttempt > 0) {
            delay(5_000L)
            if (exoPlayer.isPlaying) {
                recoveryAttempt = 0
            }
        }
    }

    // Attach ExoPlayer Listeners keyed ONLY on exoPlayer + sessionId so live stream arrivals don't reset listeners
    DisposableEffect(exoPlayer, session.sessionId) {
        val playerListener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING || isRecovering
                if (playbackState == Player.STATE_READY) {
                    isRecovering = false
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    val pendingTarget = pendingResumePositionMs
                    if (pendingTarget != null && pendingTarget > 5_000L && kotlin.math.abs(exoPlayer.currentPosition - pendingTarget) > 8_000L) {
                        pendingResumePositionMs = null
                        val safeTarget = if (durationMs > 0L) pendingTarget.coerceAtMost((durationMs - 5_000L).coerceAtLeast(0L)) else pendingTarget
                        exoPlayer.seekTo(safeTarget)
                    } else {
                        pendingResumePositionMs = null
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val badge = formatResolutionBadge(videoSize.width, videoSize.height)
                if (badge.isNotBlank()) resolutionBadge = badge
            }

            override fun onTracksChanged(tracks: Tracks) {
                audioTracks = extractTracks(tracks, C.TRACK_TYPE_AUDIO)
                subtitleTracks = extractTracks(tracks, C.TRACK_TYPE_TEXT)
                subtitlesDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
                    runCatching {
                        loudnessEnhancer?.release()
                        loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                            val gainMb = ((volumePercent - 100).coerceAtLeast(0) * 15)
                            setTargetGain(gainMb)
                            enabled = volumePercent > 100
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val failedId = activeStreamId
                val liveStreams = latestSession.streams
                val failedStream = streamOverride?.takeIf { it.id == failedId }
                    ?: liveStreams.firstOrNull { it.id == failedId }

                // Self-healing Stalker & IPTV seek/token recovery BEFORE marking a working stream failed!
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
                    val resumeTarget = maxOf(lastIntendedPositionMs, currentPositionMs, exoPlayer.currentPosition).coerceAtLeast(0L)
                    pendingResumePositionMs = resumeTarget

                    recoveryJob?.cancel()
                    recoveryJob = coroutineScope.launch {
                        // Cleanly close existing sockets so single-connection IPTV servers release the slot
                        runCatching { exoPlayer.stop() }
                        runCatching {
                            okHttpClient.dispatcher.cancelAll()
                            okHttpClient.connectionPool.evictAll()
                        }
                        dataSourceFactory.clearRedirects()
                        delay(350L)

                        if (failedStream.stalkerMeta != null) {
                            statusToast = if (resumeTarget > 5_000L) {
                                "Refreshing Stalker link & resuming at ${formatTimeMs(resumeTarget)}…"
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
                            statusToast = "Reconnecting stream…"
                            reloadNonce++
                            return@launch
                        }

                        // Refresh itself failed -> fall through to backup source
                        isRecovering = false
                        val updatedFailed = if (failedId != null) failedStreamIds + failedId else failedStreamIds
                        failedStreamIds = updatedFailed
                        val nextBackup = latestSession.streams.firstOrNull { it.id !in updatedFailed }
                        if (nextBackup != null) {
                            recoveryAttempt = 0
                            streamOverride = null
                            activeStreamId = nextBackup.id
                            statusToast = "Switching to backup source: ${nextBackup.sourceName}"
                        } else if (latestSession.isResolvingMore) {
                            activeStreamId = null
                            isBuffering = true
                            statusToast = "Waiting for next working source…"
                        } else {
                            isBuffering = false
                            statusToast = "Playback error (${error.errorCodeName}). Open Sources to try another stream."
                        }
                    }
                    return
                }

                isRecovering = false
                val updatedFailed = if (failedId != null) failedStreamIds + failedId else failedStreamIds
                failedStreamIds = updatedFailed

                val nextBackup = liveStreams.firstOrNull { it.id !in updatedFailed }
                if (nextBackup != null) {
                    val backupPos = liveStreams.indexOfFirst { it.id == nextBackup.id } + 1
                    recoveryAttempt = 0
                    streamOverride = null
                    statusToast = "Switching to backup source ($backupPos/${liveStreams.size}): ${nextBackup.sourceName}"
                    activeStreamId = nextBackup.id
                } else if (latestSession.isResolvingMore) {
                    activeStreamId = null
                    isBuffering = true
                    statusToast = "Waiting for next working source…"
                } else {
                    isBuffering = false
                    statusToast = "Playback error (${error.errorCodeName}). Open Sources to try another stream."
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

        exoPlayer.addListener(playerListener)
        exoPlayer.addAnalyticsListener(analyticsListener)
        onDispose {
            recoveryJob?.cancel()
            pendingSeekJob?.cancel()
            exoPlayer.removeListener(playerListener)
            exoPlayer.removeAnalyticsListener(analyticsListener)
        }
    }

    // Load stream when exoPlayer (e.g. decoder mode change), activeStreamId, or reloadNonce changes
    LaunchedEffect(exoPlayer, activeStreamId, reloadNonce, session.sessionId) {
        val targetId = activeStreamId ?: return@LaunchedEffect
        val baseStream = streamOverride?.takeIf { it.id == targetId }
            ?: latestSession.streams.firstOrNull { it.id == targetId }
            ?: return@LaunchedEffect

        val resumePos = pendingResumePositionMs
            ?: if (lastIntendedPositionMs > 5_000L) lastIntendedPositionMs
            else if (exoPlayer.currentPosition > 5_000L) exoPlayer.currentPosition
            else latestSession.startPositionMs

        isBuffering = true
        val nextKey = "${baseStream.id}|${baseStream.url}|$reloadNonce"
        if (lastLoadedStreamKey != nextKey) {
            dataSourceFactory.clearRedirects()
            lastLoadedStreamKey = nextKey
        }

        // If this is a lazy Stalker backup candidate, mint its fresh create_link URL right now!
        val stream = if (baseStream.isLazyStalkerUrl && baseStream.stalkerMeta != null) {
            statusToast = "Activating Stalker link: ${baseStream.sourceName}…"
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

        // Apply per-stream headers (Stalker Lavf/STB headers, Xtream UA, Stremio proxyHeaders)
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
        val lowerUrl = stream.url.lowercase()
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

        // Attach LoudnessEnhancer if audio session is already ready
        if (exoPlayer.audioSessionId != C.AUDIO_SESSION_ID_UNSET && exoPlayer.audioSessionId > 0) {
            runCatching {
                loudnessEnhancer?.release()
                loudnessEnhancer = LoudnessEnhancer(exoPlayer.audioSessionId).apply {
                    val gainMb = ((volumePercent - 100).coerceAtLeast(0) * 15)
                    setTargetGain(gainMb)
                    enabled = volumePercent > 100
                }
            }
        }
    }

    // Periodic position update + progress persistence
    LaunchedEffect(exoPlayer) {
        var tick = 0
        while (true) {
            if (!isSeeking && pendingSeekJob?.isActive != true && !isRecovering) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                currentPositionMs = pos
                if (pos > 0L) lastIntendedPositionMs = pos
                durationMs = exoPlayer.duration.coerceAtLeast(0L)
                if (durationMs > 0L) {
                    seekSliderValue = (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                }
            }
            tick++
            if (tick % 10 == 0 && currentPositionMs > 5_000L) {
                onSaveProgress(currentPositionMs, durationMs)
            }
            delay(500L)
        }
    }

    // Auto-hide controls while playing
    LaunchedEffect(controlsVisible, isPlaying, showStreamsDrawer, showDecoderDialog, isLocked) {
        if (controlsVisible && isPlaying && !showStreamsDrawer && !showDecoderDialog && !isLocked) {
            delay(4500L)
            controlsVisible = false
        }
    }

    // Auto-hide gesture HUD & status toast
    LaunchedEffect(hudType, hudValue) {
        if (hudType != null) {
            delay(1100L)
            hudType = null
        }
    }
    LaunchedEffect(statusToast) {
        if (statusToast != null) {
            delay(3500L)
            statusToast = null
        }
    }
    LaunchedEffect(showUnlockHint) {
        if (showUnlockHint) {
            delay(2500L)
            showUnlockHint = false
        }
    }

    fun applyBrightness(newPercent: Int) {
        val clamped = newPercent.coerceIn(5, 100)
        brightnessPercent = clamped
        activity?.let { act ->
            val lp = act.window.attributes
            lp.screenBrightness = clamped / 100f
            act.window.attributes = lp
        }
        hudType = GestureHudType.BRIGHTNESS
        hudValue = clamped
    }

    fun applyVolumeAndBoost(newPercent: Int) {
        val clamped = newPercent.coerceIn(0, 200)
        volumePercent = clamped
        if (clamped <= 100) {
            val volIndex = ((clamped / 100f) * maxSystemVolume).toInt().coerceIn(0, maxSystemVolume)
            runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volIndex, 0) }
            runCatching {
                loudnessEnhancer?.setTargetGain(0)
                loudnessEnhancer?.enabled = false
            }
        } else {
            runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxSystemVolume, 0) }
            val gainMb = ((clamped - 100) * 15).coerceIn(0, 1500) // Safe up to +15dB (200%)
            runCatching {
                if (loudnessEnhancer == null && exoPlayer.audioSessionId > 0) {
                    loudnessEnhancer = LoudnessEnhancer(exoPlayer.audioSessionId)
                }
                loudnessEnhancer?.setTargetGain(gainMb)
                loudnessEnhancer?.enabled = true
            }
        }
        hudType = GestureHudType.VOLUME
        hudValue = clamped
    }

    BackHandler {
        when {
            isLocked -> showUnlockHint = true
            showStreamsDrawer -> showStreamsDrawer = false
            else -> onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isLocked) {
                detectTapGestures(
                    onTap = {
                        if (isLocked) {
                            showUnlockHint = !showUnlockHint
                        } else if (showStreamsDrawer) {
                            showStreamsDrawer = false
                        } else {
                            controlsVisible = !controlsVisible
                        }
                    },
                    onDoubleTap = { offset ->
                        if (!isLocked) {
                            if (offset.x < size.width / 2f) {
                                performDebouncedRelativeSeek(-10_000L)
                            } else {
                                performDebouncedRelativeSeek(10_000L)
                            }
                        }
                    }
                )
            }
            .pointerInput(isLocked) {
                var dragAccum = 0f
                var isLeftSide = true
                detectVerticalDragGestures(
                    onDragStart = { startOffset ->
                        dragAccum = 0f
                        isLeftSide = startOffset.x < size.width / 2f
                    },
                    onVerticalDrag = { _, dragAmount ->
                        if (isLocked) return@detectVerticalDragGestures
                        dragAccum -= dragAmount
                        val stepThreshold = (size.height / 45f).coerceAtLeast(10f)
                        val steps = (dragAccum / stepThreshold).toInt()
                        if (steps != 0) {
                            dragAccum -= steps * stepThreshold
                            if (isLeftSide) {
                                applyBrightness(brightnessPercent + steps * 3)
                            } else {
                                applyVolumeAndBoost(volumePercent + steps * 4)
                            }
                        }
                    }
                )
            }
    ) {
        // ExoPlayer Video Surface
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = aspectMode.resizeMode
                    keepScreenOn = true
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

        // Buffering spinner only when an active stream is buffering (empty/resolving overlays render above controls so buttons are never blocked)
        if (currentStream != null && isBuffering) {
            CircularProgressIndicator(
                color = NetflixRed,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp)
            )
        }

        // Brightness / Volume+Boost Gesture HUD
        hudType?.let { type ->
            GestureHudOverlay(
                type = type,
                percent = hudValue,
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("player_gesture_hud")
            )
        }

        // Status / Auto-Fallback Toast
        statusToast?.let { msg ->
            Surface(
                color = Color.Black.copy(alpha = 0.8f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, NetflixRed.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp)
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        // Screen Locked Overlay
        if (isLocked) {
            AnimatedVisibility(
                visible = showUnlockHint,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 24.dp)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, NetflixRed),
                    modifier = Modifier
                        .clickable {
                            isLocked = false
                            controlsVisible = true
                        }
                        .testTag("player_unlock_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = "Unlock screen", tint = NetflixRed)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text("Screen Locked", style = MaterialTheme.typography.labelLarge, color = Color.White)
                            Text("Tap to Unlock", style = MaterialTheme.typography.labelSmall, color = NetflixTextSecondary)
                        }
                    }
                }
            }
        }

        // Full Interactive Controls Overlay (Top bar stays accessible even when resolving or 0 sources found)
        AnimatedVisibility(
            visible = (controlsVisible || currentStream == null) && !isLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (currentStream == null) 0.55f else 0.42f))
            ) {
                // TOP BAR: Back, Title, HW/SW Badge, Resolution Badge, Sources (N)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("player_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Exit player", tint = Color.White)
                    }

                    Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(
                            text = session.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitleLine = listOfNotNull(
                            session.episodeTitle?.takeIf { it.isNotBlank() },
                            currentStream?.let { "${it.engine.badge} • ${it.sourceName}" }
                        ).joinToString("  •  ")
                        if (subtitleLine.isNotBlank()) {
                            Text(
                                text = subtitleLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = NetflixTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Clickable HW / SW / AUTO Decoder Badge (opens permanent decoder settings)
                    PlayerInfoBadge(
                        text = if (decoderMode == VideoDecoderMode.AUTO) "AUTO • $decoderBadge" else decoderBadge,
                        accent = if (decoderBadge == "HW") NetflixMatchGreen else NetflixGold,
                        modifier = Modifier
                            .clickable { showDecoderDialog = true }
                            .testTag("player_decoder_badge")
                    )

                    // Live Video Resolution Badge (4K, 1080p, 720p...)
                    if (resolutionBadge.isNotBlank()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        PlayerInfoBadge(
                            text = resolutionBadge,
                            accent = Color.White,
                            modifier = Modifier.testTag("player_resolution_badge")
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    // Sources (N) button -> opens live right slide-out drawer
                    Surface(
                        color = NetflixRed,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .clickable { showStreamsDrawer = true }
                            .testTag("player_sources_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            if (session.isResolvingMore) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Layers,
                                    contentDescription = "Available Streams",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Sources (${session.streams.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // CENTER CONTROLS: -10s | Play/Pause | +10s (only when a stream is loaded so it never overlaps No-Source card)
                if (currentStream != null) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(38.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { performDebouncedRelativeSeek(-10_000L) },
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                                .testTag("player_rewind_10_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay10,
                                contentDescription = "Rewind 10 seconds",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            },
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(NetflixRed.copy(alpha = 0.9f))
                                .testTag("player_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(40.dp)
                            )
                        }

                        IconButton(
                            onClick = { performDebouncedRelativeSeek(10_000L) },
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                                .testTag("player_forward_10_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Forward10,
                                contentDescription = "Forward 10 seconds",
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }

                // BOTTOM CONTROLS: Seek bar + Lock + Aspect + Audio + CC + Next Episode (only when a stream is active)
                if (currentStream != null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = formatTimeMs(currentPositionMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                            Slider(
                                value = seekSliderValue,
                                onValueChange = { fraction ->
                                    isSeeking = true
                                    seekSliderValue = fraction
                                    currentPositionMs = (fraction * durationMs).toLong()
                                },
                                onValueChangeFinished = {
                                    performDirectSeek((seekSliderValue * durationMs).toLong())
                                    isSeeking = false
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = NetflixRed,
                                    activeTrackColor = NetflixRed,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp)
                                    .testTag("player_seek_slider")
                            )
                            Text(
                                text = formatTimeMs(durationMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = NetflixTextSecondary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlayerBottomAction(
                                icon = Icons.Default.LockOpen,
                                label = "Lock",
                                onClick = {
                                    isLocked = true
                                    controlsVisible = false
                                    showUnlockHint = true
                                },
                                modifier = Modifier.testTag("player_lock_button")
                            )
                            PlayerBottomAction(
                                icon = Icons.Default.AspectRatio,
                                label = aspectMode.label,
                                onClick = {
                                    val modes = AspectMode.entries
                                    aspectMode = modes[(aspectMode.ordinal + 1) % modes.size]
                                    statusToast = "Aspect Ratio: ${aspectMode.label}"
                                },
                                modifier = Modifier.testTag("player_aspect_button")
                            )
                            PlayerBottomAction(
                                icon = Icons.Default.Tune,
                                label = decoderMode.shortLabel,
                                accent = if (decoderBadge == "HW") NetflixMatchGreen else NetflixGold,
                                onClick = { showDecoderDialog = true },
                                modifier = Modifier.testTag("player_decoder_button")
                            )
                            PlayerBottomAction(
                                icon = Icons.Default.Audiotrack,
                                label = "Audio",
                                onClick = { showAudioDialog = true },
                                modifier = Modifier.testTag("player_audio_button")
                            )
                            PlayerBottomAction(
                                icon = Icons.Default.ClosedCaption,
                                label = "Subtitles",
                                onClick = { showSubtitleDialog = true },
                                modifier = Modifier.testTag("player_subtitle_button")
                            )
                            if (session.nextEpisode != null) {
                                PlayerBottomAction(
                                    icon = Icons.Default.SkipNext,
                                    label = "Next Ep",
                                    accent = NetflixRed,
                                    onClick = {
                                        onSaveProgress(exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L))
                                        onNextEpisode()
                                    },
                                    modifier = Modifier.testTag("player_next_episode_button")
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Progressive Resolving / No-Source Card (rendered cleanly ABOVE controls overlay so buttons are never blocked)
        if (currentStream == null && session.isResolvingMore && !showStreamsDrawer) {
            Surface(
                color = Color.Black.copy(alpha = 0.86f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, NetflixRed.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .testTag("player_resolving_overlay")
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)
                ) {
                    CircularProgressIndicator(
                        color = NetflixRed,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = session.resolutionStatus.ifBlank { "Resolving Hindi & Dubbed streams…" },
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (session.totalSources > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Sources checked: ${session.completedSources}/${session.totalSources}",
                            style = MaterialTheme.typography.labelSmall,
                            color = NetflixTextSecondary
                        )
                    }
                }
            }
        } else if (currentStream == null && !session.isResolvingMore && !showStreamsDrawer) {
            Surface(
                color = NetflixSurface.copy(alpha = 0.96f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, NetflixRed.copy(alpha = 0.65f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .testTag("player_no_streams_card")
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp)
                ) {
                    Text(
                        text = "No Playable Stream Found",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = session.resolutionError
                            ?: "No matching working source was found. Tap Sources to inspect checked servers or open Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NetflixTextSecondary
                    )
                    if (session.checkedSources.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Checked ${session.checkedSources.size} source(s): " +
                                session.checkedSources.take(3).joinToString(" • ") { "${it.engine.badge}: ${it.sourceName}" },
                            style = MaterialTheme.typography.labelSmall,
                            color = NetflixGold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                failedStreamIds = emptySet()
                                recoveryAttempt = 0
                                streamOverride = null
                                onRetry()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NetflixRed),
                            modifier = Modifier.testTag("player_retry_button")
                        ) {
                            Text("Retry", color = Color.White)
                        }
                        OutlinedButton(
                            onClick = { showStreamsDrawer = true },
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("player_open_sources_from_empty")
                        ) {
                            Text("Sources (${session.streams.size})", color = Color.White)
                        }
                        OutlinedButton(
                            onClick = onOpenSettings,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("player_open_settings_button")
                        ) {
                            Text("Settings", color = Color.White)
                        }
                    }
                }
            }
        }

        // Right Slide-Out Drawer: Live Progressive "Sources"
        AnimatedVisibility(
            visible = showStreamsDrawer,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            AvailableStreamsDrawer(
                streams = session.streams,
                activeStreamUrl = currentStream?.url,
                isResolvingMore = session.isResolvingMore,
                resolutionStatus = session.resolutionStatus,
                checkedSources = session.checkedSources,
                onRetryScan = {
                    showStreamsDrawer = false
                    failedStreamIds = emptySet()
                    recoveryAttempt = 0
                    streamOverride = null
                    onRetry()
                },
                onSelectStream = { selectedStream ->
                    recoveryJob?.cancel()
                    isRecovering = false
                    recoveryAttempt = 0
                    streamOverride = null
                    failedStreamIds = failedStreamIds - selectedStream.id
                    activeStreamId = selectedStream.id
                    reloadNonce++
                    showStreamsDrawer = false
                    statusToast = "Switched to ${selectedStream.sourceName}"
                },
                onDismiss = { showStreamsDrawer = false }
            )
        }
    }

    // Audio Track Selector Dialog
    if (showAudioDialog) {
        TrackSelectorDialog(
            title = "Audio Track",
            options = audioTracks,
            includeOffOption = false,
            onSelectOption = { chosen ->
                chosen?.group?.let { group ->
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                        .addOverride(TrackSelectionOverride(group, listOf(chosen.trackIndex)))
                        .build()
                }
                showAudioDialog = false
            },
            onDismiss = { showAudioDialog = false }
        )
    }

    // Subtitles / CC Selector Dialog
    if (showSubtitleDialog) {
        TrackSelectorDialog(
            title = "Subtitles / CC",
            options = subtitleTracks,
            includeOffOption = true,
            isOffSelected = subtitlesDisabled,
            onSelectOption = { chosen ->
                if (chosen == null) {
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                    subtitlesDisabled = true
                } else {
                    chosen.group?.let { group ->
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .addOverride(TrackSelectionOverride(group, listOf(chosen.trackIndex)))
                            .build()
                        subtitlesDisabled = false
                    }
                }
                showSubtitleDialog = false
            },
            onDismiss = { showSubtitleDialog = false }
        )
    }

    // Permanent Video Decoder (AUTO / HW / SW) + HW Tunneling Dialog
    if (showDecoderDialog) {
        DecoderSettingsDialog(
            selectedMode = decoderMode,
            activeBadge = decoderBadge,
            activeCodecName = decoderNameText,
            hwTunnelingEnabled = hwTunnelingEnabled,
            onSelectMode = { mode ->
                selectDecoderMode(mode)
                showDecoderDialog = false
            },
            onToggleHwTunneling = { enabled ->
                toggleHwTunneling(enabled)
            },
            onDismiss = { showDecoderDialog = false }
        )
    }
}

@Composable
private fun DecoderSettingsDialog(
    selectedMode: VideoDecoderMode,
    activeBadge: String,
    activeCodecName: String,
    hwTunnelingEnabled: Boolean,
    onSelectMode: (VideoDecoderMode) -> Unit,
    onToggleHwTunneling: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = NetflixSurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, NetflixDivider),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_decoder_dialog")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(18.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Video Decoder (Permanent)",
                            style = MaterialTheme.typography.titleMedium,
                            color = NetflixTextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Active: $activeBadge • $activeCodecName",
                            style = MaterialTheme.typography.labelSmall,
                            color = NetflixTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                VideoDecoderMode.entries.forEach { mode ->
                    val isSelected = selectedMode == mode
                    Surface(
                        color = if (isSelected) NetflixRed.copy(alpha = 0.18f) else NetflixSurfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) NetflixRed else NetflixDivider
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectMode(mode) }
                            .testTag("player_decoder_mode_${mode.name.lowercase()}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isSelected) Color.White else NetflixTextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NetflixTextSecondary
                                )
                            }
                            if (isSelected) {
                                Text(
                                    text = "ACTIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NetflixMatchGreen,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(start = 8.dp)
                                )
                            }
                        }
                    }
                }

                Surface(
                    color = NetflixSurfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, NetflixDivider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "HW Video Tunneling",
                                style = MaterialTheme.typography.titleSmall,
                                color = NetflixTextPrimary
                            )
                            Text(
                                text = "Stays permanently ON or OFF for all movies (HW / Auto mode)",
                                style = MaterialTheme.typography.labelSmall,
                                color = NetflixTextSecondary
                            )
                        }
                        Switch(
                            checked = hwTunnelingEnabled && selectedMode != VideoDecoderMode.SW,
                            onCheckedChange = onToggleHwTunneling,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = NetflixRed
                            ),
                            modifier = Modifier.testTag("player_hw_tunnel_switch")
                        )
                    }
                }

                OutlinedButton(
                    onClick = onDismiss,
                    border = BorderStroke(1.dp, NetflixDivider),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("player_decoder_dialog_close")
                ) {
                    Text("Done", color = NetflixTextPrimary)
                }
            }
        }
    }
}

@Composable
private fun PlayerInfoBadge(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color.Black.copy(alpha = 0.65f),
        shape = RoundedCornerShape(5.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun PlayerBottomAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = NetflixTextPrimary
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@OptIn(UnstableApi::class)
private fun extractTracks(tracks: Tracks, trackType: Int): List<PlayerTrackOption> {
    val result = mutableListOf<PlayerTrackOption>()
    var counter = 1
    for (group in tracks.groups) {
        if (group.type != trackType) continue
        for (i in 0 until group.length) {
            val format = group.getTrackFormat(i)
            val lang = format.language?.uppercase()?.takeIf { it != "UND" }
            val labelPart = format.label?.takeIf { it.isNotBlank() }
            val channels = if (trackType == C.TRACK_TYPE_AUDIO && format.channelCount > 0) {
                "${format.channelCount}ch"
            } else null
            val display = listOfNotNull(labelPart, lang, channels)
                .distinct()
                .joinToString(" • ")
                .ifBlank { if (trackType == C.TRACK_TYPE_AUDIO) "Audio Track $counter" else "Subtitle $counter" }

            result.add(
                PlayerTrackOption(
                    id = "${trackType}_${group.hashCode()}_$i",
                    label = display,
                    group = group.mediaTrackGroup,
                    trackIndex = i,
                    isSelected = group.isTrackSelected(i)
                )
            )
            counter++
        }
    }
    return result
}
