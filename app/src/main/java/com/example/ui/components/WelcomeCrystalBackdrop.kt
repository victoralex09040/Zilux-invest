package com.example.ui.components

import android.net.Uri
import android.os.Build
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.example.R
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.EmeraldGreen

private val StarryVoidBlack = Color(0xFF030B08)

/**
 * Full-screen emerald starry sky backdrop used across the welcome sequence
 * and behind all application screens for cohesive visual continuity.
 */
@Composable
fun WelcomeStarrySkyBackground(
    modifier: Modifier = Modifier,
    dimAlpha: Float = 0.0f,
    showEdgeScrim: Boolean = true
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StarryVoidBlack)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_welcome_starry_sky),
            contentDescription = stringResource(id = R.string.welcome_starry_backdrop_desc),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        if (dimAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StarryVoidBlack.copy(alpha = dimAlpha.coerceIn(0f, 0.9f)))
            )
        }

        if (showEdgeScrim) {
            // Top and bottom deep-obsidian scrims for crisp HUD & onboarding caption legibility
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to DeepObsidian.copy(alpha = 0.68f),
                            0.20f to Color.Transparent,
                            0.68f to Color.Transparent,
                            0.85f to DeepObsidian.copy(alpha = 0.76f),
                            1.0f to DeepObsidian.copy(alpha = 0.92f)
                        )
                    )
            )
        }
    }
}

/**
 * Plays the bundled 3D crystal MP4 once on a TextureView so it composites
 * cleanly inside Compose with feathered edges over the starry sky backdrop.
 */
@Composable
fun WelcomeCrystalVideoStage(
    isMuted: Boolean,
    isStopped: Boolean,
    fallbackEmblem: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isInspectionOrTest = LocalInspectionMode.current ||
        Build.FINGERPRINT.contains("robolectric", ignoreCase = true)

    var videoAspectRatio by remember { mutableFloatStateOf(16f / 9f) }
    var isFirstFrameRendered by remember { mutableStateOf(false) }
    var hasVideoError by remember { mutableStateOf(isInspectionOrTest) }

    val exoPlayer = remember(context, isInspectionOrTest) {
        if (isInspectionOrTest) {
            null
        } else {
            try {
                val videoUri = Uri.parse(
                    "android.resource://${context.packageName}/${R.raw.zelox_welcome_crystal}"
                )
                ExoPlayer.Builder(context).build().apply {
                    repeatMode = Player.REPEAT_MODE_OFF
                    volume = 0f
                    playWhenReady = true
                    setMediaItem(MediaItem.fromUri(videoUri))
                    prepare()
                }
            } catch (_: Throwable) {
                hasVideoError = true
                null
            }
        }
    }

    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer?.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(exoPlayer, isStopped) {
        if (isStopped && exoPlayer != null) {
            try {
                exoPlayer.pause()
            } catch (_: Throwable) {
            }
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val player = exoPlayer
        if (player == null) {
            onDispose {}
        } else {
            val playerListener = object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    isFirstFrameRendered = true
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) /
                            videoSize.height.toFloat()
                        if (ratio in 0.4f..3.0f) {
                            videoAspectRatio = ratio
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    hasVideoError = true
                }
            }
            player.addListener(playerListener)

            val lifecycleObserver = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> {
                        try {
                            player.pause()
                        } catch (_: Throwable) {
                        }
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        if (!isStopped && !hasVideoError && player.playbackState != Player.STATE_ENDED) {
                            try {
                                player.play()
                            } catch (_: Throwable) {
                            }
                        }
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

            onDispose {
                lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
                player.removeListener(playerListener)
                try {
                    player.stop()
                    player.release()
                } catch (_: Throwable) {
                }
            }
        }
    }

    // Subtle ambient pulse used only while frame 1 buffers or if decoder falls back
    val fallbackPulseTransition = rememberInfiniteTransition(label = "crystal_fallback_pulse")
    val fallbackScale by fallbackPulseTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "fallback_scale"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(videoAspectRatio)
            .testTag("welcome_crystal_video_stage"),
        contentAlignment = Alignment.Center
    ) {
        if (exoPlayer != null && !hasVideoError) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        isOpaque = false
                        exoPlayer.setVideoTextureView(this)
                    }
                },
                update = { textureView ->
                    exoPlayer.setVideoTextureView(textureView)
                },
                onRelease = { textureView ->
                    try {
                        exoPlayer.clearVideoTextureView(textureView)
                    } catch (_: Throwable) {
                    }
                }
            )
        }

        // Soft vertical and horizontal edge feather masks so the 16:9 video frame
        // melts seamlessly into the emerald starry sky background
        if (isFirstFrameRendered && !hasVideoError) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to StarryVoidBlack.copy(alpha = 0.82f),
                            0.14f to StarryVoidBlack.copy(alpha = 0.24f),
                            0.26f to Color.Transparent,
                            0.74f to Color.Transparent,
                            0.86f to StarryVoidBlack.copy(alpha = 0.24f),
                            1.0f to StarryVoidBlack.copy(alpha = 0.82f)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to StarryVoidBlack.copy(alpha = 0.72f),
                            0.08f to Color.Transparent,
                            0.92f to Color.Transparent,
                            1.0f to StarryVoidBlack.copy(alpha = 0.72f)
                        )
                    )
            )
        }

        // Static crystal emblem visible smoothly until frame 1 draws or on decoder fallback
        AnimatedVisibility(
            visible = !isFirstFrameRendered || hasVideoError,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(320))
        ) {
            Box(
                modifier = Modifier
                    .size(160.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                EmeraldGreen.copy(alpha = 0.16f),
                                Color.Transparent
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                fallbackEmblem(
                    Modifier
                        .size(104.dp)
                        .graphicsLayer {
                            scaleX = fallbackScale
                            scaleY = fallbackScale
                        }
                )
            }
        }
    }
}
