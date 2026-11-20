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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.model.PlaybackSession
import com.example.data.model.ResolvedStream
import com.example.data.remote.NetworkClients
import com.example.ui.theme.NetflixGold
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary
import kotlinx.coroutines.delay

private enum class AspectMode(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    CROP("Crop", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    STRETCH("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL)
}

@OptIn(UnstableApi::class)
@Composable
fun MobileVideoPlayerScreen(
    session: PlaybackSession,
    onClose: () -> Unit,
    onSaveProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onNextEpisode: () -> Unit,
    onRetry: () -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxSystemVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val latestSession by rememberUpdatedState(session)
    var activeStreamUrl by remember(session.sessionId) {
        mutableStateOf(session.streams.getOrNull(session.activeStreamIndex)?.url)
    }
    var failedUrls by remember(session.sessionId) { mutableStateOf<Set<String>>(emptySet()) }
    val currentStream: ResolvedStream? = remember(session.streams, activeStreamUrl) {
        session.streams.firstOrNull { it.url == activeStreamUrl }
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
    var aspectMode by remember { mutableStateOf(AspectMode.FIT) }

    // Live diagnostics badges
    var decoderBadge by remember { mutableStateOf("HW") }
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

    // Lightweight per-session OkHttp client so sockets & connections are cancelled immediately on exit
    val okHttpClient = remember { NetworkClients.createPlayerHttpClient() }
    val okHttpFactory = remember(okHttpClient) { OkHttpDataSource.Factory(okHttpClient) }

    // Build ExoPlayer with tight low-RAM buffer ceiling (16 MB max buffer)
    val exoPlayer = remember {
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

        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(okHttpFactory))
            .build().apply {
                playWhenReady = true
            }
    }

    // Enter fullscreen landscape immersive mode & keep screen on; release ALL player resources immediately on exit/back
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
            onSaveProgress(exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L))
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
            runCatching {
                okHttpClient.dispatcher.cancelAll()
                okHttpClient.connectionPool.evictAll()
            }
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
    LaunchedEffect(session.sessionId, session.streams, failedUrls) {
        val currentUrl = activeStreamUrl
        if (currentUrl == null || currentUrl in failedUrls) {
            val nextCandidate = session.streams.firstOrNull { it.url !in failedUrls }
            if (nextCandidate != null) {
                activeStreamUrl = nextCandidate.url
            }
        }
    }

    // Attach ExoPlayer Listeners keyed ONLY on exoPlayer + sessionId so live stream arrivals don't reset listeners
    DisposableEffect(exoPlayer, session.sessionId) {
        val playerListener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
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
                val failedUrl = activeStreamUrl
                val updatedFailed = if (failedUrl != null) failedUrls + failedUrl else failedUrls
                failedUrls = updatedFailed

                val liveStreams = latestSession.streams
                val nextBackup = liveStreams.firstOrNull { it.url !in updatedFailed }
                if (nextBackup != null) {
                    val backupPos = liveStreams.indexOfFirst { it.url == nextBackup.url } + 1
                    statusToast = "Switching to backup source ($backupPos/${liveStreams.size}): ${nextBackup.sourceName}"
                    activeStreamUrl = nextBackup.url
                } else if (latestSession.isResolvingMore) {
                    activeStreamUrl = null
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
                val lower = decoderName.lowercase()
                val isSoftware = lower.contains("omx.google") ||
                    lower.contains("c2.android") ||
                    lower.contains("sw") ||
                    lower.contains("ffmpeg")
                decoderBadge = if (isSoftware) "SW" else "HW"
            }
        }

        exoPlayer.addListener(playerListener)
        exoPlayer.addAnalyticsListener(analyticsListener)
        onDispose {
            exoPlayer.removeListener(playerListener)
            exoPlayer.removeAnalyticsListener(analyticsListener)
        }
    }

    // Load stream ONLY when activeStreamUrl changes (never disrupted when additional sources arrive!)
    LaunchedEffect(activeStreamUrl, session.sessionId) {
        val targetUrl = activeStreamUrl ?: return@LaunchedEffect
        val stream = latestSession.streams.firstOrNull { it.url == targetUrl } ?: return@LaunchedEffect
        val resumePos = if (exoPlayer.currentPosition > 5_000L) exoPlayer.currentPosition else latestSession.startPositionMs
        isBuffering = true

        // Apply per-stream headers (Stalker MAC/DeviceID cookie/auth, Xtream UA, Stremio proxyHeaders)
        val mergedHeaders = buildMap {
            put("User-Agent", "Mozilla/5.0 (Linux; Android 14) NetflixProPlayer/1.0")
            putAll(stream.headers)
        }
        okHttpFactory.setDefaultRequestProperties(mergedHeaders)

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

        exoPlayer.setMediaItem(itemBuilder.build())
        exoPlayer.prepare()
        if (resumePos > 5_000L) {
            exoPlayer.seekTo(resumePos)
        }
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
            if (!isSeeking) {
                currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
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
    LaunchedEffect(controlsVisible, isPlaying, showStreamsDrawer, isLocked) {
        if (controlsVisible && isPlaying && !showStreamsDrawer && !isLocked) {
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
                                exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                                statusToast = "-10s"
                            } else {
                                exoPlayer.seekTo(exoPlayer.currentPosition + 10_000L)
                                statusToast = "+10s"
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
                view.resizeMode = aspectMode.resizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        // Buffering / Live Progressive Resolving / Empty State Overlay
        if (currentStream == null && session.isResolvingMore) {
            Surface(
                color = Color.Black.copy(alpha = 0.80f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, NetflixRed.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.Center)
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
        } else if (currentStream == null && !session.isResolvingMore) {
            Surface(
                color = NetflixSurface.copy(alpha = 0.95f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, NetflixRed.copy(alpha = 0.65f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp)
                    .testTag("player_no_streams_card")
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)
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
                            ?: "No matching working source was found. Verify your Gist URL or individual Stalker/Xtream/Stremio sources.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NetflixTextSecondary
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                failedUrls = emptySet()
                                onRetry()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NetflixRed),
                            modifier = Modifier.testTag("player_retry_button")
                        ) {
                            Text("Retry", color = Color.White)
                        }
                        OutlinedButton(
                            onClick = onOpenSettings,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("player_open_settings_button")
                        ) {
                            Text("Sources & Settings", color = Color.White)
                        }
                    }
                }
            }
        } else if (isBuffering) {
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

        // Full Interactive Controls Overlay
        AnimatedVisibility(
            visible = controlsVisible && !isLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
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

                    // HW / SW Decoder Badge
                    PlayerInfoBadge(
                        text = decoderBadge,
                        accent = if (decoderBadge == "HW") NetflixMatchGreen else NetflixGold,
                        modifier = Modifier.testTag("player_decoder_badge")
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

                // CENTER CONTROLS: -10s | Play/Pause | +10s
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(38.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) },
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
                            .background(NetflixRed.copy(alpha = 0.92f))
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
                        onClick = { exoPlayer.seekTo(exoPlayer.currentPosition + 10_000L) },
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

                // BOTTOM CONTROLS: Seek bar + Lock + Aspect + Audio + CC + Next Episode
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
                                exoPlayer.seekTo((seekSliderValue * durationMs).toLong())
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

        // Right Slide-Out Drawer: Live Progressive "Sources"
        AnimatedVisibility(
            visible = showStreamsDrawer,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            AvailableStreamsDrawer(
                streams = session.streams,
                activeStreamUrl = activeStreamUrl,
                isResolvingMore = session.isResolvingMore,
                resolutionStatus = session.resolutionStatus,
                onSelectStream = { selectedStream ->
                    failedUrls = failedUrls - selectedStream.url
                    activeStreamUrl = selectedStream.url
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
