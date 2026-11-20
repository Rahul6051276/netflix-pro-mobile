package com.example.ui.components

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BebasNeueFontFamily
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixRedDark
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Cinematic Netflix-style launch intro featuring:
 * 1. Animated 3D folded crimson "N" ribbon assembly with realistic drop shadows
 * 2. Prismatic vertical cinema light-beam burst
 * 3. Bold "NETFLIX PRO" wordmark reveal with specular glint sweep
 * 4. Subtle synthesized cinematic dual-pulse bass chime (safe, zero-permission)
 * 5. Smooth zoom-fade handoff into the Home screen (tap anywhere to skip)
 */
@Composable
fun NetflixIntroScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val leftBarProgress = remember { Animatable(0f) }
    val rightBarProgress = remember { Animatable(0f) }
    val diagonalProgress = remember { Animatable(0f) }
    val glowIntensity = remember { Animatable(0f) }
    val spectrumBurst = remember { Animatable(0f) }
    val monogramScale = remember { Animatable(0.86f) }
    val monogramAlpha = remember { Animatable(1f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val wordmarkScale = remember { Animatable(0.88f) }
    val glintProgress = remember { Animatable(-0.4f) }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }

    val dramaticEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }

    LaunchedEffect(Unit) {
        coroutineScope {
            // Fire subtle synthesized cinematic dual-pulse chime asynchronously
            launch(Dispatchers.Default) {
                playCinematicIntroChime()
            }

            // Phase 1: Assemble the 3D crimson "N" ribbon
            launch {
                leftBarProgress.animateTo(1f, tween(340, easing = dramaticEase))
            }
            launch {
                delay(90)
                rightBarProgress.animateTo(1f, tween(340, easing = dramaticEase))
            }
            launch {
                delay(180)
                diagonalProgress.animateTo(1f, tween(420, easing = dramaticEase))
            }
            launch {
                delay(120)
                glowIntensity.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
            }
            launch {
                monogramScale.animateTo(1.04f, tween(680, easing = dramaticEase))
            }

            // Phase 2: Prismatic vertical spectrum burst & zoom through the N
            delay(680)
            launch {
                spectrumBurst.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
            }
            launch {
                monogramScale.animateTo(1.65f, tween(520, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)))
            }
            launch {
                delay(140)
                monogramAlpha.animateTo(0f, tween(360, easing = LinearEasing))
            }

            // Phase 3: Bold "NETFLIX PRO" wordmark reveal + light glint sweep
            delay(360)
            launch {
                wordmarkAlpha.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
            }
            launch {
                wordmarkScale.animateTo(1f, tween(480, easing = dramaticEase))
            }
            launch {
                delay(160)
                glintProgress.animateTo(1.4f, tween(620, easing = FastOutSlowInEasing))
            }

            // Hold beat on full wordmark
            delay(880)

            // Phase 4: Smooth cinematic zoom-fade into the Home screen
            launch {
                exitScale.animateTo(1.08f, tween(360, easing = FastOutSlowInEasing))
            }
            exitAlpha.animateTo(0f, tween(360, easing = FastOutSlowInEasing))
            onFinished()
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = exitAlpha.value
                scaleX = exitScale.value
                scaleY = exitScale.value
            }
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished
            )
            .testTag("netflix_intro_screen")
    ) {
        // Ambient crimson cinema bloom & prismatic vertical spectrum rays
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.maxDimension * 0.62f

            // Radial crimson theater glow
            if (glowIntensity.value > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            NetflixRed.copy(alpha = 0.28f * glowIntensity.value),
                            NetflixRedDark.copy(alpha = 0.12f * glowIntensity.value),
                            Color.Transparent
                        ),
                        center = center,
                        radius = maxRadius * (0.75f + 0.25f * glowIntensity.value)
                    ),
                    radius = maxRadius,
                    center = center
                )
            }

            // Signature vertical spectrum light ribbons radiating outward during transition
            val burst = spectrumBurst.value
            if (burst > 0.01f && burst < 0.99f) {
                val burstAlpha = sin(burst * PI).toFloat().coerceIn(0f, 1f)
                val stripeColors = listOf(
                    Color(0xFFE50914),
                    Color(0xFFFF3D2E),
                    Color(0xFFFF8A00),
                    Color(0xFFB20710),
                    Color(0xFFFF1E56),
                    Color(0xFFE50914),
                    Color(0xFFFFFFFF),
                    Color(0xFFE50914),
                    Color(0xFFFF6B35),
                    Color(0xFFB20710),
                    Color(0xFFFF2E63),
                    Color(0xFFE50914)
                )
                val spreadWidth = size.width * (0.28f + burst * 0.95f)
                val startX = center.x - spreadWidth / 2f
                val stripeWidth = spreadWidth / stripeColors.size

                stripeColors.forEachIndexed { idx, color ->
                    val x = startX + idx * stripeWidth
                    val distanceFromCenter = kotlin.math.abs((idx + 0.5f) / stripeColors.size - 0.5f) * 2f
                    val alpha = burstAlpha * (0.72f - distanceFromCenter * 0.35f).coerceAtLeast(0.12f)
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                color.copy(alpha = alpha * 0.65f),
                                color.copy(alpha = alpha),
                                color.copy(alpha = alpha * 0.65f),
                                Color.Transparent
                            )
                        ),
                        topLeft = Offset(x, 0f),
                        size = Size(stripeWidth * 0.72f, size.height)
                    )
                }
            }
        }

        // Iconic 3D folded crimson "N" ribbon
        if (monogramAlpha.value > 0.01f) {
            Canvas(
                modifier = Modifier
                    .size(width = 124.dp, height = 196.dp)
                    .graphicsLayer {
                        scaleX = monogramScale.value
                        scaleY = monogramScale.value
                        alpha = monogramAlpha.value
                    }
            ) {
                val w = size.width
                val h = size.height
                val barW = w * 0.285f

                // 1. Left vertical pillar (rises from bottom)
                val leftP = leftBarProgress.value
                if (leftP > 0f) {
                    val leftTop = h * (1f - leftP)
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFC10912),
                                NetflixRedDark,
                                Color(0xFF8C050C)
                            ),
                            startY = leftTop,
                            endY = h
                        ),
                        topLeft = Offset(0f, leftTop),
                        size = Size(barW, h - leftTop)
                    )
                }

                // 2. Right vertical pillar (rises from bottom)
                val rightP = rightBarProgress.value
                if (rightP > 0f) {
                    val rightTop = h * (1f - rightP)
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFC10912),
                                NetflixRedDark,
                                Color(0xFF8C050C)
                            ),
                            startY = rightTop,
                            endY = h
                        ),
                        topLeft = Offset(w - barW, rightTop),
                        size = Size(barW, h - rightTop)
                    )
                }

                // 3. Center folded diagonal ribbon with deep 3D shadow cast onto pillars
                val diagP = diagonalProgress.value
                if (diagP > 0f) {
                    val fullDiagPath = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(barW, 0f)
                        lineTo(w, h)
                        lineTo(w - barW, h)
                        close()
                    }

                    val clipRectPath = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(w, 0f)
                        lineTo(w, h * diagP)
                        lineTo(0f, h * diagP)
                        close()
                    }

                    // Drop shadow behind diagonal ribbon for 3D folded look
                    clipPath(clipRectPath) {
                        val shadowPath = Path().apply {
                            moveTo(-w * 0.04f, 0f)
                            lineTo(barW + w * 0.06f, 0f)
                            lineTo(w + w * 0.04f, h)
                            lineTo(w - barW - w * 0.06f, h)
                            close()
                        }
                        drawPath(
                            path = shadowPath,
                            color = Color.Black.copy(alpha = 0.48f)
                        )

                        // Vibrant front diagonal ribbon
                        drawPath(
                            path = fullDiagPath,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFFFF1F2A),
                                    NetflixRed,
                                    Color(0xFFD90712)
                                ),
                                start = Offset(0f, 0f),
                                end = Offset(w, h)
                            )
                        )
                    }
                }
            }
        }

        // Bold "NETFLIX PRO" cinematic wordmark reveal
        if (wordmarkAlpha.value > 0.01f) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .graphicsLayer {
                        alpha = wordmarkAlpha.value
                        scaleX = wordmarkScale.value
                        scaleY = wordmarkScale.value
                    }
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "NETFLIX",
                            fontFamily = BebasNeueFontFamily,
                            fontSize = 54.sp,
                            letterSpacing = 6.sp,
                            color = NetflixRed
                        )
                        Box(
                            modifier = Modifier
                                .background(NetflixRed, RoundedCornerShape(5.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "PRO",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 15.sp,
                                letterSpacing = 1.8.sp,
                                color = NetflixTextPrimary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "CINEMA  •  STREAMING",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        letterSpacing = 4.sp,
                        color = NetflixTextSecondary.copy(alpha = 0.85f)
                    )
                }

                // Specular diagonal light glint sweeping across the wordmark
                Canvas(
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(if (glintProgress.value in -0.2f..1.2f) 0.55f else 0f)
                ) {
                    val xCenter = size.width * glintProgress.value
                    val glintWidth = size.width * 0.28f
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.35f),
                                Color.Transparent
                            ),
                            startX = xCenter - glintWidth,
                            endX = xCenter + glintWidth
                        )
                    )
                }
            }
        }
    }
}

/**
 * Generates and plays a brief, resonant cinematic dual-pulse bass chime ("ta-dum" cadence)
 * using Android's built-in AudioTrack without requiring external audio assets or permissions.
 */
private fun playCinematicIntroChime() {
    runCatching {
        val sampleRate = 22050
        val durationSec = 1.45
        val totalSamples = (sampleRate * durationSec).toInt()
        val pcm = ShortArray(totalSamples)

        // Two deep warm orchestral-style hits: first soft pulse at 0.08s, resonant main hit at 0.36s
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            var sample = 0.0

            // Pulse 1 ("Ta"): 0.08s..0.38s
            if (t >= 0.08) {
                val dt1 = t - 0.08
                val env1 = (1.0 - exp(-dt1 * 90.0)) * exp(-dt1 * 7.5)
                val tone1 = sin(2.0 * PI * 73.42 * dt1) * 0.55 +  // D2
                    sin(2.0 * PI * 146.83 * dt1) * 0.30 +         // D3
                    sin(2.0 * PI * 220.0 * dt1) * 0.15            // A3
                sample += tone1 * env1 * 0.42
            }

            // Pulse 2 ("Dum"): 0.36s..1.45s rich harmonic swell
            if (t >= 0.36) {
                val dt2 = t - 0.36
                val env2 = (1.0 - exp(-dt2 * 70.0)) * exp(-dt2 * 2.6)
                val tone2 = sin(2.0 * PI * 55.0 * dt2) * 0.48 +   // A1 deep sub
                    sin(2.0 * PI * 110.0 * dt2) * 0.32 +          // A2
                    sin(2.0 * PI * 164.81 * dt2) * 0.16 +         // E3 fifth
                    sin(2.0 * PI * 220.0 * dt2) * 0.12 +          // A3
                    sin(2.0 * PI * 277.18 * dt2) * 0.08           // C#4 cinema shimmer
                sample += tone2 * env2 * 0.65
            }

            pcm[i] = (sample.coerceIn(-0.92, 0.92) * Short.MAX_VALUE * 0.55).toInt().toShort()
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.write(pcm, 0, pcm.size)
        track.play()
        Thread.sleep(1550)
        track.stop()
        track.release()
    }
}
