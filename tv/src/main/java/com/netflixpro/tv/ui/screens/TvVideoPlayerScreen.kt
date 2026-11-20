package com.netflixpro.tv.ui.screens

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
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Tune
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
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.netflixpro.tv.data.model.PlaybackSession
import com.netflixpro.tv.data.model.ResolvedStream
import com.netflixpro.tv.data.remote.NetworkClients
import com.netflixpro.tv.ui.components.TvActionButton
import com.netflixpro.tv.ui.components.TvFilterChip
import com.netflixpro.tv.ui.components.engineBadgeColor
import com.netflixpro.tv.ui.theme.TvColors
import kotlinx.coroutines.delay
import java.util.Locale

private enum class TvDrawerTab(val label: String) {
    SOURCES("Sources"),
    AUDIO("Audio"),
    SUBTITLES("Subtitles")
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
    onSelectStream: (Int) -> Unit,
    onPlayNextEpisode: () -> Unit,
    onSaveProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val playerRootFocusRequester = remember { FocusRequester() }
    val drawerTabFocusRequester = remember { FocusRequester() }

    var showDrawer by remember { mutableStateOf(false) }
    var activeDrawerTab by remember { mutableStateOf(TvDrawerTab.SOURCES) }
    var showHud by remember { mutableStateOf(true) }
    var hudTrigger by remember { mutableIntStateOf(0) }
    var seekIndicatorText by remember { mutableStateOf<String?>(null) }

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPosMs by remember { mutableLongStateOf(session.startPositionMs) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var audioBoostGainMb by remember { mutableIntStateOf(0) }

    var audioTracks by remember { mutableStateOf<List<TvMediaTrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<TvMediaTrackOption>>(emptyList()) }
    var currentTracksObj by remember { mutableStateOf<Tracks>(Tracks.EMPTY) }

    val activeStream = session.streams.getOrNull(session.activeStreamIndex)
    val triedUrls = remember(session.sessionId) { mutableSetOf<String>() }
    val playerHttpClient = remember(session.sessionId) { NetworkClients.createPlayerHttpClient() }

    // Low-RAM Media3 ExoPlayer (16 MB target buffer)
    val exoPlayer = remember(session.sessionId) {
        val loadControl = DefaultLoadControl.Builder()
            .setTargetBufferBytes(16 * 1024 * 1024)
            .setBufferDurationsMs(10_000, 22_000, 1_500, 3_000)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build()
            .apply {
                playWhenReady = true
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

    // Poll playback position
    LaunchedEffect(exoPlayer) {
        while (true) {
            currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            isPlaying = exoPlayer.isPlaying
            delay(500)
        }
    }

    // Attach Media3 Listener & release on dispose
    DisposableEffect(exoPlayer, session.streams, session.activeStreamIndex) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    playbackError = null
                    applyAudioBoost(audioBoostGainMb)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracksObj = tracks
                audioTracks = extractTracks(tracks, C.TRACK_TYPE_AUDIO)
                subtitleTracks = extractTracks(tracks, C.TRACK_TYPE_TEXT)
            }

            override fun onPlayerError(error: PlaybackException) {
                val failedUrl = activeStream?.url
                if (failedUrl != null) triedUrls.add(failedUrl)
                val nextIndex = session.streams.indices.firstOrNull { idx ->
                    idx != session.activeStreamIndex && session.streams[idx].url !in triedUrls
                }
                if (nextIndex != null) {
                    playbackError = "Source failed, switching to backup server…"
                    onSelectStream(nextIndex)
                } else {
                    playbackError = error.localizedMessage ?: "Stream playback failed. Press Down to pick another source."
                    isBuffering = false
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    // Load active stream into ExoPlayer when activeStream changes
    LaunchedEffect(activeStream?.url) {
        val stream = activeStream ?: return@LaunchedEffect
        playbackError = null
        isBuffering = true
        val httpFactory = OkHttpDataSource.Factory(playerHttpClient).apply {
            val ua = stream.headers["User-Agent"]
                ?: stream.headers["user-agent"]
                ?: "NetflixProTvPlayer/1.0 (Linux; Android TV)"
            setUserAgent(ua)
            if (stream.headers.isNotEmpty()) {
                setDefaultRequestProperties(stream.headers)
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory)
        val mediaItem = Media3Item.fromUri(Uri.parse(stream.url))
        val mediaSource = mediaSourceFactory.createMediaSource(mediaItem)

        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        if (!session.isLiveStream && session.startPositionMs > 5_000L && currentPosMs <= session.startPositionMs) {
            exoPlayer.seekTo(session.startPositionMs)
        }
        exoPlayer.playWhenReady = true
    }

    // Release player and audio enhancer immediately on exit
    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                onSaveProgress(exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L))
            }
            runCatching { loudnessEnhancer?.release() }
            loudnessEnhancer = null
            runCatching {
                exoPlayer.stop()
                exoPlayer.release()
            }
            runCatching {
                playerHttpClient.dispatcher.cancelAll()
                playerHttpClient.connectionPool.evictAll()
            }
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
                    // Let drawer handle Up/Down/Left/Right/Select naturally; Back handled by BackHandler
                    return@onPreviewKeyEvent false
                }
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.DirectionLeft, Key.MediaRewind -> {
                            if (!session.isLiveStream) {
                                val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                                exoPlayer.seekTo(target)
                                currentPosMs = target
                                seekIndicatorText = "-10s"
                                showHud = true
                                hudTrigger++
                            }
                            true
                        }
                        Key.DirectionRight, Key.MediaFastForward -> {
                            if (!session.isLiveStream) {
                                val maxPos = exoPlayer.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                                val target = (exoPlayer.currentPosition + 10_000L).coerceAtMost(maxPos)
                                exoPlayer.seekTo(target)
                                currentPosMs = target
                                seekIndicatorText = "+10s"
                                showHud = true
                                hudTrigger++
                            }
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
                        Key.DirectionDown, Key.Menu -> {
                            showDrawer = true
                            showHud = true
                            true
                        }
                        Key.DirectionUp -> {
                            showHud = !showHud
                            hudTrigger++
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
        // Video Surface
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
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
            },
            modifier = Modifier.fillMaxSize()
        )

        // Buffering / Resolving Center Overlay
        if (isBuffering || activeStream == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xCC0D0D10))
                    .padding(horizontal = 28.dp, vertical = 22.dp)
            ) {
                if (session.resolutionError == null && playbackError == null) {
                    CircularProgressIndicator(
                        color = TvColors.NetflixRed,
                        modifier = Modifier.size(42.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                }
                Text(
                    text = playbackError ?: session.resolutionError ?: session.resolutionStatus.ifBlank { "Buffering stream…" },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (playbackError != null || session.resolutionError != null) Color(0xFFFF7A7A) else Color.White
                )
                if (session.streams.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${session.streams.size} source(s) available • Press DOWN for Sources / Audio / Subtitles",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TvColors.TextSecondary
                    )
                }
            }
        }

        // Seek -10s / +10s Visual Feedback Pill
        AnimatedVisibility(
            visible = seekIndicatorText != null,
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
                        imageVector = if (seekIndicatorText?.startsWith("-") == true) Icons.Rounded.Replay10 else Icons.Rounded.Forward10,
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
                // Top Info Bar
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
                        if (activeStream != null) {
                            Spacer(Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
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
                                    text = "${activeStream.sourceName} • ${activeStream.quality}",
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
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            TvRemoteHint(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                text = "OK: ${if (isPlaying) "Pause" else "Play"}"
                            )
                            if (!session.isLiveStream) {
                                TvRemoteHint(
                                    icon = Icons.Rounded.Forward10,
                                    text = "◀ / ▶ : ±10s Seek"
                                )
                            }
                            TvRemoteHint(
                                icon = Icons.Rounded.Tune,
                                text = "▼ DOWN: Sources (${session.streams.size}) • Audio • Subtitles"
                            )
                        }

                        if (session.isResolvingMore) {
                            Text(
                                text = "Finding more sources…",
                                style = MaterialTheme.typography.labelMedium,
                                color = TvColors.MatchGreen
                            )
                        }
                    }
                }
            }
        }

        // D-Pad Focused Sources / Audio / Subtitles Bottom Panel (Opened via DPAD_DOWN)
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
                    .height(350.dp)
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
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvDrawerTab.entries.forEachIndexed { idx, tab ->
                                val label = when (tab) {
                                    TvDrawerTab.SOURCES -> "Sources (${session.streams.size})"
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
                                    text = "Next Episode",
                                    icon = Icons.Rounded.SkipNext,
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
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Text(
                                        text = if (session.isResolvingMore) {
                                            session.resolutionStatus.ifBlank { "Scanning Xtream, Stalker & Stremio sources…" }
                                        } else {
                                            session.resolutionError ?: "No working sources found for this title."
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TvColors.TextSecondary
                                    )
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
                                            isActive = index == session.activeStreamIndex,
                                            onClick = {
                                                onSelectStream(index)
                                                showDrawer = false
                                            }
                                        )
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
                                            imageVector = Icons.Rounded.GraphicEq,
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
                    Text(
                        text = "${stream.sourceName} • ${stream.quality} • ${stream.languageLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isFocused) Color(0xFF404040) else TvColors.TextSecondary,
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
                    imageVector = Icons.Rounded.ClosedCaption,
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
