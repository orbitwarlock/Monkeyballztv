package com.cineo.core.player

import android.app.Activity
import android.app.ActivityManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cineo.core.metadata.OpenSubtitlesClient
import com.cineo.core.metadata.SubtitleResult
import com.cineo.core.model.PlaybackRequest
import com.cineo.core.model.WatchProgress
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

private data class SelectableTrack(
    val label: String,
    val selected: Boolean,
    val override: TrackSelectionOverride,
)

/**
 * Shared Media3 ExoPlayer surface for both Mobile and Android TV.
 * Includes resume positioning, multi-source fallback switching, embedded audio & subtitle
 * track picker, OpenSubtitles SRT search/loader, external player fallback (VLC/MX/Nova),
 * cancelable Next-Episode countdown, Mobile PiP, double-tap seek, and brightness/volume swipe gestures.
 */
@OptIn(UnstableApi::class)
@Composable
fun CineoPlayerScreen(
    request: PlaybackRequest,
    accentColor: Color,
    isTv: Boolean = false,
    onProgressUpdate: (WatchProgress) -> Unit,
    onNextEpisode: (() -> Unit)? = null,
    onResizeModeChanged: ((Int) -> Unit)? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val openSubtitles = remember { OpenSubtitlesClient() }

    var currentSourceIndex by remember(request.streamUrl) { mutableIntStateOf(0) }
    val activeUrl = remember(request, currentSourceIndex) {
        request.sources.getOrNull(currentSourceIndex)?.streamUrl ?: request.streamUrl
    }

    val player = remember(context, isTv) { buildExoPlayer(context, isTv) }

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(request.startPositionMs) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var controlsVisible by remember { mutableStateOf(true) }
    var subtitlesEnabled by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var externalSubtitleFile by remember(request.streamUrl) { mutableStateOf<File?>(null) }

    // 0 = Fit, 1 = Fill (Crop edge-to-edge), 2 = Stretch (Full screen)
    var resizeModeIndex by remember(request.initialResizeMode) { mutableIntStateOf(request.initialResizeMode.coerceIn(0, 2)) }
    val resizeMode = when (resizeModeIndex) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val resizeLabel = when (resizeModeIndex) {
        1 -> "Fill"
        2 -> "Stretch"
        else -> "Fit"
    }

    // Track picker & OpenSubtitles state
    var showTracksDialog by remember { mutableStateOf(false) }
    var onlineSubs by remember { mutableStateOf<List<SubtitleResult>>(emptyList()) }
    var subStatus by remember { mutableStateOf<String?>(null) }
    var searchingSubs by remember { mutableStateOf(false) }

    // Cancelable Next-Episode countdown state
    var nextCountdownSec by remember(request.streamUrl) { mutableStateOf<Int?>(null) }
    var nextCanceled by remember(request.streamUrl) { mutableStateOf(false) }

    // Mobile gesture HUD state
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var gestureIsBrightness by remember { mutableStateOf(true) }
    var seekFlashText by remember { mutableStateOf<String?>(null) }

    // Hide status bar & navigation bar while playing (immersive edge-to-edge including display cutout)
    DisposableEffect(context) {
        val activity = context as? Activity
        val window = activity?.window
        val previousCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && window != null) {
            window.attributes.layoutInDisplayCutoutMode
        } else 0
        if (window != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (window != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = previousCutoutMode
                    }
                }
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(activeUrl, retryNonce, externalSubtitleFile) {
        errorMessage = null
        isBuffering = true
        val resumePos = if (externalSubtitleFile != null && player.currentPosition > 0L) player.currentPosition else request.startPositionMs
        val builder = MediaItem.Builder().setUri(activeUrl)
        externalSubtitleFile?.let { sub ->
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(sub))
                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                .setLanguage(request.preferredSubtitleLang.ifBlank { "en" })
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .setLabel("OpenSubtitles")
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }
        val mediaItem = builder.build()
        if (resumePos > 0L) {
            player.setMediaItem(mediaItem, resumePos)
        } else {
            player.setMediaItem(mediaItem)
        }
        player.prepare()
        player.playWhenReady = true
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED) {
                    val safeDuration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 1L
                    onProgressUpdate(
                        WatchProgress(
                            mediaKey = request.mediaKey,
                            itemId = request.itemId,
                            episodeId = request.episodeId,
                            kind = request.kind,
                            title = request.title,
                            subtitle = request.subtitle,
                            artworkUrl = request.artworkUrl,
                            positionMs = safeDuration,
                            durationMs = safeDuration,
                            completed = true,
                        ),
                    )
                    if (request.nextEpisode != null && onNextEpisode != null && request.autoPlayNext && !nextCanceled) {
                        nextCountdownSec = 8
                    }
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val rootCause = generateSequence<Throwable>(error.cause) { it.cause }
                    .lastOrNull()?.message?.takeIf { it.isNotBlank() }
                errorMessage = if (rootCause != null) {
                    "Playback error (${error.errorCodeName}): $rootCause"
                } else {
                    "Playback error (${error.errorCodeName}). Check network or try External Player."
                }
            }
        }
        player.addListener(listener)
        onDispose {
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val pos = player.currentPosition.coerceAtLeast(0L)
            if (dur > 0L && pos > 3_000L) {
                onProgressUpdate(
                    WatchProgress(
                        mediaKey = request.mediaKey,
                        itemId = request.itemId,
                        episodeId = request.episodeId,
                        kind = request.kind,
                        title = request.title,
                        subtitle = request.subtitle,
                        artworkUrl = request.artworkUrl,
                        positionMs = pos,
                        durationMs = dur,
                        completed = (pos.toFloat() / dur.toFloat()) > 0.94f,
                    ),
                )
            }
            player.removeListener(listener)
            player.release()
        }
    }

    // Track playback position, auto-save every 10s while playing, and trigger next-episode countdown near end
    LaunchedEffect(player) {
        var tick = 0
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            if (tick % 10 == 0 && player.isPlaying && durationMs > 0L && positionMs > 3_000L) {
                onProgressUpdate(
                    WatchProgress(
                        mediaKey = request.mediaKey,
                        itemId = request.itemId,
                        episodeId = request.episodeId,
                        kind = request.kind,
                        title = request.title,
                        subtitle = request.subtitle,
                        artworkUrl = request.artworkUrl,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        completed = (positionMs.toFloat() / durationMs.toFloat()) > 0.94f,
                    ),
                )
            }
            if (
                request.autoPlayNext &&
                !nextCanceled &&
                request.nextEpisode != null &&
                onNextEpisode != null &&
                durationMs > 30_000L &&
                (durationMs - positionMs) in 1..15_000L &&
                nextCountdownSec == null
            ) {
                nextCountdownSec = 10
            }
            tick++
            delay(1_000L)
        }
    }

    // Countdown ticker for Next Episode
    LaunchedEffect(nextCountdownSec) {
        val current = nextCountdownSec ?: return@LaunchedEffect
        if (current <= 0) {
            nextCountdownSec = null
            onNextEpisode?.invoke()
            return@LaunchedEffect
        }
        delay(1_000L)
        if (nextCountdownSec != null && !nextCanceled) {
            nextCountdownSec = current - 1
        }
    }

    // Clear transient gesture HUDs
    LaunchedEffect(gestureHudText) {
        if (gestureHudText != null) {
            delay(900L)
            gestureHudText = null
        }
    }
    LaunchedEffect(seekFlashText) {
        if (seekFlashText != null) {
            delay(650L)
            seekFlashText = null
        }
    }

    // Auto-hide controls while playing
    LaunchedEffect(controlsVisible, isPlaying, showTracksDialog) {
        if (controlsVisible && isPlaying && errorMessage == null && !showTracksDialog) {
            delay(if (isTv) 5_500L else 4_000L)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewSize = it }
            .pointerInput(isTv, durationMs) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { offset ->
                        if (isTv) return@detectTapGestures
                        val forward = offset.x > viewSize.width / 2f
                        val delta = if (forward) 10_000L else -10_000L
                        val nextPos = (player.currentPosition + delta).coerceIn(0L, durationMs.coerceAtLeast(0L))
                        player.seekTo(nextPos)
                        seekFlashText = if (forward) "+10s" else "-10s"
                    },
                )
            }
            .pointerInput(isTv, viewSize) {
                if (isTv) return@pointerInput
                detectVerticalDragGestures { change, dragAmount ->
                    val width = viewSize.width.toFloat().coerceAtLeast(1f)
                    val height = viewSize.height.toFloat().coerceAtLeast(1f)
                    val isLeft = change.position.x < width * 0.4f
                    val isRight = change.position.x > width * 0.6f
                    val deltaFrac = -dragAmount / height
                    if (isLeft) {
                        val activity = context as? Activity
                        val win = activity?.window ?: return@detectVerticalDragGestures
                        val cur = if (win.attributes.screenBrightness < 0f) 0.5f else win.attributes.screenBrightness
                        val next = (cur + deltaFrac * 1.4f).coerceIn(0.05f, 1f)
                        win.attributes = win.attributes.apply { screenBrightness = next }
                        gestureIsBrightness = true
                        gestureHudText = "Brightness ${(next * 100).toInt()}%"
                    } else if (isRight && audioManager != null) {
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val nextVol = (curVol + deltaFrac * maxVol * 1.4f).toInt().coerceIn(0, maxVol)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                        gestureIsBrightness = false
                        gestureHudText = "Volume ${(nextVol * 100) / maxVol}%"
                    }
                }
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    this.resizeMode = resizeMode
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { view ->
                if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
            },
        )

        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(
                color = accentColor,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(if (isTv) 56.dp else 44.dp),
            )
        }

        // Brief gesture HUD pill (Brightness / Volume / Double-tap seek)
        (gestureHudText ?: seekFlashText)?.let { hud ->
            Surface(
                color = Color(0xAA0F172A),
                shape = RoundedCornerShape(50),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (gestureHudText != null) {
                        Icon(
                            if (gestureIsBrightness) Icons.Rounded.Brightness6 else Icons.Rounded.VolumeUp,
                            null,
                            tint = accentColor,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(hud, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }

        // Cancelable Next-Episode Auto-Play Countdown
        val countdown = nextCountdownSec
        val nextEp = request.nextEpisode
        if (countdown != null && nextEp != null && onNextEpisode != null) {
            Surface(
                color = Color(0xE6111827),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .safeDrawingPadding()
                    .padding(24.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Up Next in ${countdown}s", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("S${nextEp.seasonNumber}:E${nextEp.episodeNumber} • ${nextEp.title}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            color = accentColor,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clickable {
                                nextCountdownSec = null
                                onNextEpisode()
                            },
                        ) {
                            Text("Play Now", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                        Surface(
                            color = Color(0xFF334155),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clickable {
                                nextCanceled = true
                                nextCountdownSec = null
                            },
                        ) {
                            Text("Cancel", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }

        errorMessage?.let { msg ->
            Surface(
                color = Color(0xCC111827),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(msg, color = Color.White, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            color = accentColor,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clickable { retryNonce++ },
                        ) {
                            Text("Retry", color = Color.White, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp), fontWeight = FontWeight.SemiBold)
                        }
                        Surface(
                            color = Color(0xFF334155),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clickable { openExternalPlayer(context, activeUrl) },
                        ) {
                            Text("Open External", color = Color.White, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp), fontWeight = FontWeight.SemiBold)
                        }
                        if (request.sources.size > 1) {
                            Surface(
                                color = Color(0xFF334155),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clickable { currentSourceIndex = (currentSourceIndex + 1) % request.sources.size },
                            ) {
                                Text("Switch Source", color = Color.White, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible || errorMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xB3000000), Color.Transparent, Color(0xCC000000)),
                        ),
                    ),
            ) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .padding(horizontal = if (isTv) 36.dp else 16.dp, vertical = if (isTv) 20.dp else 12.dp)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0x66000000)),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = request.title,
                            color = Color.White,
                            fontSize = if (isTv) 22.sp else 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (request.subtitle.isNotBlank()) {
                            Text(
                                text = request.subtitle,
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = if (isTv) 14.sp else 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    if (!isTv && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        IconButton(
                            onClick = {
                                val act = context as? Activity ?: return@IconButton
                                runCatching {
                                    act.enterPictureInPictureMode(
                                        PictureInPictureParams.Builder()
                                            .setAspectRatio(Rational(16, 9))
                                            .build(),
                                    )
                                }
                            },
                        ) {
                            Icon(Icons.Rounded.PictureInPictureAlt, "Picture in Picture", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { openExternalPlayer(context, activeUrl) }) {
                        Icon(Icons.Rounded.OpenInNew, "Open in External Player", tint = Color.White)
                    }
                    if (request.sources.size > 1) {
                        Surface(
                            color = Color(0x771E293B),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clickable {
                                currentSourceIndex = (currentSourceIndex + 1) % request.sources.size
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                val src = request.sources.getOrNull(currentSourceIndex)
                                Text(
                                    text = listOfNotNull(
                                        src?.qualityLabel?.takeIf { it.isNotBlank() },
                                        src?.languageCode?.takeIf { it != "OTHER" },
                                    ).joinToString(" • ").ifBlank { "Source" },
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Surface(
                        color = Color(0x771E293B),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clickable {
                            resizeModeIndex = (resizeModeIndex + 1) % 3
                            onResizeModeChanged?.invoke(resizeModeIndex)
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.AspectRatio, "Screen Fill", tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(resizeLabel, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Center playback controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(if (isTv) 36.dp else 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) },
                        modifier = Modifier
                            .size(if (isTv) 64.dp else 52.dp)
                            .clip(CircleShape)
                            .background(Color(0x66000000)),
                    ) {
                        Icon(Icons.Rounded.Replay10, "Back 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    IconButton(
                        onClick = { if (player.isPlaying) player.pause() else player.play() },
                        modifier = Modifier
                            .size(if (isTv) 82.dp else 68.dp)
                            .clip(CircleShape)
                            .background(accentColor),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = Color.White,
                            modifier = Modifier.size(if (isTv) 44.dp else 36.dp),
                        )
                    }
                    IconButton(
                        onClick = { player.seekTo((player.currentPosition + 10_000L).coerceAtMost(durationMs.coerceAtLeast(0L))) },
                        modifier = Modifier
                            .size(if (isTv) 64.dp else 52.dp)
                            .clip(CircleShape)
                            .background(Color(0x66000000)),
                    ) {
                        Icon(Icons.Rounded.Forward10, "Forward 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }

                // Bottom scrubber & actions
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .safeDrawingPadding()
                        .padding(horizontal = if (isTv) 36.dp else 20.dp, vertical = if (isTv) 20.dp else 12.dp),
                ) {
                    Slider(
                        value = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                        onValueChange = { frac ->
                            if (durationMs > 0L) player.seekTo((frac * durationMs).toLong())
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = accentColor,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${formatTime(positionMs)} / ${formatTime(durationMs)}",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { showTracksDialog = true }) {
                            Icon(Icons.Rounded.Audiotrack, "Audio & Subtitles", tint = Color.White)
                        }
                        IconButton(onClick = {
                            subtitlesEnabled = !subtitlesEnabled
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled)
                                .build()
                        }) {
                            Icon(
                                Icons.Rounded.Subtitles,
                                contentDescription = "Subtitles",
                                tint = if (subtitlesEnabled) accentColor else Color.White.copy(alpha = 0.5f),
                            )
                        }
                        if (nextEp != null && onNextEpisode != null) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clickable { onNextEpisode() },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.SkipNext, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Next E${nextEp.episodeNumber}",
                                        color = Color.Black,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTracksDialog) {
        val audioTracks = remember(player.currentTracks, showTracksDialog) { extractTracks(player, C.TRACK_TYPE_AUDIO) }
        val textTracks = remember(player.currentTracks, showTracksDialog) { extractTracks(player, C.TRACK_TYPE_TEXT) }
        AlertDialog(
            onDismissRequest = { showTracksDialog = false },
            containerColor = Color(0xFF111827),
            title = { Text("Audio & Subtitles", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(300.dp)) {
                    item { Text("Audio Tracks", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    if (audioTracks.isEmpty()) {
                        item { Text("Default stream audio", color = Color(0xFF94A3B8), fontSize = 12.sp) }
                    } else {
                        items(audioTracks) { track ->
                            Surface(
                                color = if (track.selected) accentColor.copy(alpha = 0.25f) else Color(0xFF1E293B),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                        .setOverrideForType(track.override)
                                        .build()
                                    showTracksDialog = false
                                },
                            ) {
                                Text(track.label, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(10.dp))
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("Embedded Subtitles", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    item {
                        Surface(
                            color = if (!subtitlesEnabled) accentColor.copy(alpha = 0.25f) else Color(0xFF1E293B),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                subtitlesEnabled = false
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                                showTracksDialog = false
                            },
                        ) {
                            Text("Off", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(10.dp))
                        }
                    }
                    items(textTracks) { track ->
                        Surface(
                            color = if (track.selected && subtitlesEnabled) accentColor.copy(alpha = 0.25f) else Color(0xFF1E293B),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                subtitlesEnabled = true
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(track.override)
                                    .build()
                                showTracksDialog = false
                            },
                        ) {
                            Text(track.label, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(10.dp))
                        }
                    }
                    item {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("OpenSubtitles (SRT)", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            TextButton(onClick = {
                                if (searchingSubs) return@TextButton
                                searchingSubs = true
                                subStatus = "Searching OpenSubtitles..."
                                scope.launch {
                                    val res = openSubtitles.search(
                                        query = request.title,
                                        year = request.year,
                                        language = request.preferredSubtitleLang,
                                        apiKey = request.openSubtitlesApiKey,
                                    )
                                    searchingSubs = false
                                    res.onSuccess { list ->
                                        onlineSubs = list
                                        subStatus = if (list.isEmpty()) "No subtitles found" else "Tap one to load"
                                    }.onFailure { err -> subStatus = err.message }
                                }
                            }) { Text(if (searchingSubs) "Searching..." else "Search", color = Color.White) }
                        }
                        subStatus?.let { Text(it, color = Color(0xFFCBD5E1), fontSize = 11.sp) }
                    }
                    items(onlineSubs) { sub ->
                        Surface(
                            color = Color(0xFF1E293B),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                subStatus = "Downloading subtitle..."
                                scope.launch {
                                    openSubtitles.downloadSrt(context, sub.fileId, request.openSubtitlesApiKey)
                                        .onSuccess { file ->
                                            externalSubtitleFile = file
                                            subtitlesEnabled = true
                                            showTracksDialog = false
                                        }
                                        .onFailure { err -> subStatus = err.message }
                                }
                            },
                        ) {
                            Text("${sub.language.uppercase()} • ${sub.releaseName}", color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(10.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTracksDialog = false }) { Text("Close", color = accentColor) } },
        )
    }
}

@OptIn(UnstableApi::class)
private fun extractTracks(player: ExoPlayer, trackType: Int): List<SelectableTrack> {
    val result = mutableListOf<SelectableTrack>()
    var idx = 1
    player.currentTracks.groups.forEach { group ->
        if (group.type == trackType) {
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val format = group.getTrackFormat(i)
                val lang = format.language?.uppercase() ?: "Track $idx"
                val label = listOfNotNull(
                    format.label?.takeIf { it.isNotBlank() },
                    lang,
                    format.sampleMimeType?.substringAfter("/")?.uppercase(),
                ).distinct().joinToString(" • ")
                result.add(
                    SelectableTrack(
                        label = label.ifBlank { "Track $idx" },
                        selected = group.isTrackSelected(i),
                        override = TrackSelectionOverride(group.mediaTrackGroup, listOf(i)),
                    ),
                )
                idx++
            }
        }
    }
    return result
}

private fun openExternalPlayer(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), "video/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open stream in external player"))
    }
}

@OptIn(UnstableApi::class)
private fun buildExoPlayer(context: Context, isTv: Boolean): ExoPlayer {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val lowRam = isTv || (am?.isLowRamDevice == true)

    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            if (lowRam) 15_000 else 20_000,
            if (lowRam) 30_000 else 45_000,
            1_500,
            if (lowRam) 3_000 else 3_500,
        )
        .setTargetBufferBytes(if (lowRam) 24 * 1024 * 1024 else 48 * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    val cookieStore = java.util.concurrent.ConcurrentHashMap<String, List<okhttp3.Cookie>>()
    val okHttp = OkHttpClient.Builder()
        .cookieJar(
            object : okhttp3.CookieJar {
                override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
                    if (cookies.isNotEmpty()) cookieStore[url.host] = cookies
                }
                override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> =
                    cookieStore[url.host].orEmpty()
            },
        )
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    val dataSourceFactory = OkHttpDataSource.Factory(okHttp)
        .setUserAgent("VLC/3.0.20 LibVLC/3.0.20")
    val renderersFactory = DefaultRenderersFactory(context)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
    return ExoPlayer.Builder(context, renderersFactory)
        .setLoadControl(loadControl)
        .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}
