package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import com.example.ui.components.AniLabIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil.size.Scale
import com.example.R
import com.example.data.local.UserPreferences
import com.example.data.model.AnimeComment
import com.example.data.model.AudioType
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.model.VideoAspectMode
import com.example.data.player.PlayerMediaCache
import com.example.data.player.StreamPlaylistParser
import com.example.data.player.StreamRefusalLoadErrorPolicy
import com.example.data.player.VttCue
import com.example.data.player.VttSubtitleParser
import com.example.data.player.mediaRequestHeaders
import com.example.data.model.SharedAnimeCard
import com.example.ui.components.AniLabErrorState
import com.example.ui.components.AsyncPosterImage
import com.example.ui.components.CommentAvatarBadge
import com.example.ui.components.LocalReduceAnimations
import com.example.ui.components.PosterResolver
import com.example.ui.theme.AniLabAvatarBg
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabChipInactive
import com.example.ui.theme.AniLabDialog
import com.example.ui.theme.AniLabFiller
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.theme.AniLabTextSecondary
import com.example.ui.viewmodel.PlayerAudioOption
import com.example.ui.viewmodel.PlayerSubtitleOption
import com.example.ui.viewmodel.PlayerVideoQualityOption
import com.example.ui.viewmodel.PlayerViewModel
import com.example.util.AniLabCrashReporter
import com.example.util.AniLabDiagnosticLogger
import com.example.util.DiagnosticScreen
import com.example.util.NetworkUtils
import com.example.util.TrackLazyListScrollPerformance
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private val PlayerEpisodeCellShape = RoundedCornerShape(8.dp)
private val PlayerChipPillShape = RoundedCornerShape(100.dp)
private val PlayerSearchBoxShape = RoundedCornerShape(12.dp)
private val PlayerSavedGreen = Color(0xFF4CAF50)
private val PlayerOvershootEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
private val PlayerSubtitleBoxShape = RoundedCornerShape(4.dp)
private val PlayerEpisodeCellTextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = 17.sp,
    fontWeight = FontWeight.Bold,
    color = Color.White
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun formatLanguageLabel(code: String?): String {
    if (code.isNullOrBlank()) return "Unknown"
    val locale = Locale.forLanguageTag(code)
    val display = locale.getDisplayLanguage(Locale.ENGLISH)
    return display.ifBlank { code.uppercase(Locale.ENGLISH) }
}

private fun detectMimeType(url: String, kind: String? = null): String? {
    val clean = url.substringBefore('?').lowercase(Locale.ENGLISH)
    return when {
        kind.equals("hls", ignoreCase = true) -> MimeTypes.APPLICATION_M3U8
        kind.equals("dash", ignoreCase = true) -> MimeTypes.APPLICATION_MPD
        clean.endsWith(".m3u8") || url.contains(".m3u8", ignoreCase = true) -> MimeTypes.APPLICATION_M3U8
        clean.endsWith(".mpd") || url.contains(".mpd", ignoreCase = true) -> MimeTypes.APPLICATION_MPD
        else -> null // Auto-detect MP4, MKV, WebM, TS, etc.
    }
}

private fun filterDisplayedServers(
    servers: List<StreamServer>,
    onlyReadyOrEmbed: Boolean
): List<StreamServer> {
    if (!onlyReadyOrEmbed) return servers
    return servers.filter {
        it.url.isNotBlank() && !it.kind.equals("ondemand", ignoreCase = true)
    }
}

private fun applyPlayerSystemBars(activity: Activity, fullscreen: Boolean) {
    val window = activity.window ?: return
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    if (fullscreen) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        }
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                )
        }
    }
}

internal fun shouldPlayerKeepScreenOn(
    hasStream: Boolean,
    hasError: Boolean,
    uiPlaying: Boolean,
    exoIsPlaying: Boolean,
    exoPlaybackState: Int
): Boolean {
    if (!hasStream || hasError) return false
    if (exoIsPlaying) return true
    return uiPlaying && exoPlaybackState != Player.STATE_ENDED
}

internal fun applyPlayerKeepScreenOn(
    activity: Activity?,
    hostView: View?,
    keepScreenOn: Boolean
) {
    runCatching {
        if (hostView != null) {
            hostView.keepScreenOn = keepScreenOn
        }
        val window = activity?.window
        if (window != null) {
            if (keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    onBack: () -> Unit,
    onAnimeCardClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val hostView = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isTv = LocalIsTv.current
    val tvFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }

    var controlsVisible by remember { mutableStateOf(true) }
    var controlsInteractionNonce by remember { mutableIntStateOf(0) }
    var suppressNextCenterKeyUp by remember { mutableStateOf(false) }
    var lastControlsVisibleForFocus by remember { mutableStateOf(false) }
    var lockIndicatorVisible by remember { mutableStateOf(false) }
    var lockIndicatorNonce by remember { mutableIntStateOf(0) }
    var embedControlsVisible by remember { mutableStateOf(true) }
    var embedTouchNonce by remember { mutableIntStateOf(0) }
    var activePanel by remember { mutableStateOf(PlayerOverlayPanel.NONE) }
    var showVolumeSlider by remember { mutableStateOf(false) }
    var showCommentsPanel by remember { mutableStateOf(false) }
    var isCommentInputFocused by remember { mutableStateOf(false) }
    var castStatusBanner by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(showCommentsPanel) {
        if (!showCommentsPanel) isCommentInputFocused = false
    }

    LaunchedEffect(controlsVisible, controlsInteractionNonce, state.controlsLocked, state.isUsingEmbedPlayer, activePanel, showVolumeSlider, state.isPlaying) {
        if (controlsVisible && !state.controlsLocked && !state.isUsingEmbedPlayer && activePanel == PlayerOverlayPanel.NONE && !showVolumeSlider && state.isPlaying) {
            delay(3_500L)
            controlsVisible = false
        }
    }

    LaunchedEffect(state.controlsLocked, lockIndicatorNonce) {
        if (state.controlsLocked) {
            lockIndicatorVisible = true
            delay(2_600L)
            lockIndicatorVisible = false
        } else {
            lockIndicatorVisible = false
        }
    }

    LaunchedEffect(state.isUsingEmbedPlayer, state.selectedServer?.id, embedControlsVisible, embedTouchNonce) {
        if (state.isUsingEmbedPlayer && embedControlsVisible) {
            delay(3_500L)
            embedControlsVisible = false
        }
    }

    var previousCachedEpisode by remember { mutableIntStateOf(state.currentEpisodeNumber) }
    LaunchedEffect(state.currentEpisodeNumber) {
        if (previousCachedEpisode != state.currentEpisodeNumber) {
            previousCachedEpisode = state.currentEpisodeNumber
            runCatching { PlayerMediaCache.clearCache(context) }
        }
    }

    // Gesture visual indicators (YouTube-style 2x long-press & double-tap +/-10s or center play/pause)
    var isSpeedHold by remember { mutableStateOf(false) }
    var seekFeedbackLabel by remember { mutableStateOf<String?>(null) }
    var seekFeedbackIsLeft by remember { mutableStateOf(false) }
    var seekFeedbackIsCenter by remember { mutableStateOf(false) }
    var seekFeedbackNonce by remember { mutableIntStateOf(0) }
    var aspectFeedbackLabel by remember { mutableStateOf<String?>(null) }
    var aspectFeedbackNonce by remember { mutableIntStateOf(0) }
    val embeddedCueFlow = remember { MutableStateFlow("") }
    var parsedVttCues by remember { mutableStateOf<List<VttCue>>(emptyList()) }
    var externalSubLoadFailed by remember { mutableStateOf(false) }
    val vttCueFlow = remember { MutableStateFlow("") }
    var hasRenderedFirstFrame by remember { mutableStateOf(false) }
    var lastPreparedMediaKey by remember { mutableStateOf<String?>(null) }
    var lastRetriedQualityMediaKey by remember { mutableStateOf<String?>(null) }
    var exoIsPlaying by remember { mutableStateOf(false) }
    var exoPlaybackState by remember { mutableIntStateOf(Player.STATE_IDLE) }

    val keepScreenOn = shouldPlayerKeepScreenOn(
        hasStream = state.stream != null,
        hasError = state.playerErrorMessage != null,
        uiPlaying = state.isPlaying,
        exoIsPlaying = exoIsPlaying,
        exoPlaybackState = exoPlaybackState
    )
    val latestKeepScreenOn by rememberUpdatedState(keepScreenOn)

    val activeHeadersRef = remember { AtomicReference<Map<String, String>>(emptyMap()) }
    val activePlaylistKeyRef = remember { AtomicReference<String?>(null) }
    SideEffect {
        activeHeadersRef.set(
            mediaRequestHeaders(
                referer = state.effectiveReferer.takeIf { it.isNotBlank() },
                userAgent = PlayerMediaCache.STREAM_USER_AGENT,
                extraHeaders = state.effectiveHeaders
            )
        )
        activePlaylistKeyRef.set(state.selectedServer?.playlistKey?.takeIf { it.isNotBlank() })
    }

    // Media3 ExoPlayer backed by 25 MB SimpleCache + OkHttp + DoH/LegacyTLS + Flixcloud/UniqueStream/Kwik DataSources
    val exoPlayer = remember(context) {
        val cdnClient = viewModel.mediaOkHttpClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val reqBuilder = original.newBuilder()
                    .header(
                        com.example.data.remote.network.CloudflareInterceptor.NO_CF_PROMPT_HEADER,
                        "1"
                    )
                val headersMap = activeHeadersRef.get()
                headersMap.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank() && original.header(k) == null) {
                        reqBuilder.header(k, v)
                    }
                }
                chain.proceed(reqBuilder.build())
            }
            .build()
        val dataSourceFactory = PlayerMediaCache.buildDataSourceFactory(
            context = context,
            okHttpClient = cdnClient,
            activeHeadersProvider = { activeHeadersRef.get() },
            activePlaylistKeyProvider = { activePlaylistKeyRef.get() }
        )
        val extractorsFactory = DefaultExtractorsFactory()
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,
                45_000,
                1_500,
                3_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                    .setLoadErrorHandlingPolicy(StreamRefusalLoadErrorPolicy())
            )
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setSeekParameters(SeekParameters.CLOSEST_SYNC)
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            }
    }

    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    val applyUserVolume: (Float) -> Unit = { fraction ->
        val clamped = fraction.coerceIn(0f, 1f)
        viewModel.setVolume(clamped)
        audioManager?.let { mgr ->
            val maxVol = mgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val minVol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                mgr.getStreamMinVolume(AudioManager.STREAM_MUSIC)
            } else {
                0
            }
            val targetVol = if (clamped <= 0.01f) {
                minVol
            } else {
                kotlin.math.round(clamped * maxVol).toInt().coerceIn(minVol, maxVol)
            }
            runCatching { mgr.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0) }
        }
    }

    val toggleUserMute: () -> Unit = {
        val currentState = viewModel.uiState.value
        val nextMuted = !currentState.isMuted
        viewModel.toggleMute()
        audioManager?.let { mgr ->
            val maxVol = mgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val minVol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                mgr.getStreamMinVolume(AudioManager.STREAM_MUSIC)
            } else {
                0
            }
            val targetVol = if (nextMuted) {
                minVol
            } else {
                val restored = viewModel.uiState.value.volume.coerceIn(0.15f, 1f)
                kotlin.math.round(restored * maxVol).toInt().coerceIn(minVol, maxVol)
            }
            runCatching { mgr.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0) }
        }
    }

    // Read-only sync from device STREAM_MUSIC and observe hardware volume key changes (never overwrites device volume)
    DisposableEffect(audioManager, viewModel) {
        if (audioManager != null) {
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            viewModel.syncSystemVolume(currentVol.toFloat() / maxVol, currentVol <= 0)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val mgr = audioManager ?: return
                val streamType = intent?.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", AudioManager.STREAM_MUSIC)
                    ?: AudioManager.STREAM_MUSIC
                if (streamType == AudioManager.STREAM_MUSIC) {
                    val maxVol = mgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val curVol = mgr.getStreamVolume(AudioManager.STREAM_MUSIC)
                    viewModel.syncSystemVolume(curVol.toFloat() / maxVol, curVol <= 0)
                }
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // Keep display awake and unlocked during active playback (critical for Samsung / One UI adaptive timeout)
    DisposableEffect(context, hostView, keepScreenOn) {
        val activity = context.findActivity()
        applyPlayerKeepScreenOn(activity, hostView, keepScreenOn)
        onDispose {
            applyPlayerKeepScreenOn(activity, hostView, false)
        }
    }

    // Keep ExoPlayer controls hidden in embed mode so iframe receives video taps cleanly
    LaunchedEffect(state.isUsingEmbedPlayer, state.selectedServer?.id) {
        controlsVisible = !state.isUsingEmbedPlayer
        if (state.isUsingEmbedPlayer) {
            showVolumeSlider = false
            embedControlsVisible = true
            embedTouchNonce++
        }
    }

    // Auto-enter fullscreen immediately on Android TV so remote playback is always full screen
    LaunchedEffect(isTv) {
        if (isTv && !viewModel.uiState.value.isFullscreen) {
            viewModel.setFullscreen(true)
        }
    }

    // Apply requested orientation + strictly enforce transient system bars in landscape fullscreen
    LaunchedEffect(state.isFullscreen, isTv) {
        val activity = context.findActivity() ?: return@LaunchedEffect
        activity.requestedOrientation = if (isTv || state.isFullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        applyPlayerSystemBars(activity, state.isFullscreen || isTv)
    }

    // Allow physical rotation (when device auto-rotate is enabled) while watching embed player
    DisposableEffect(context, state.isUsingEmbedPlayer, viewModel) {
        if (!state.isUsingEmbedPlayer) {
            onDispose { }
        } else {
            var lastSensorLandscape: Boolean? = null
            val orientationListener = object : OrientationEventListener(context) {
                override fun onOrientationChanged(orientation: Int) {
                    if (orientation == ORIENTATION_UNKNOWN) return
                    val autoRotateOn = runCatching {
                        Settings.System.getInt(
                            context.contentResolver,
                            Settings.System.ACCELEROMETER_ROTATION,
                            0
                        ) == 1
                    }.getOrDefault(false)
                    if (!autoRotateOn) return
                    val isLandscapeAngle = (orientation in 60..120) || (orientation in 240..300)
                    val isPortraitAngle = (orientation <= 25) || (orientation >= 335)
                    val nextLandscape = when {
                        isLandscapeAngle -> true
                        isPortraitAngle -> false
                        else -> return
                    }
                    if (lastSensorLandscape == null) {
                        lastSensorLandscape = nextLandscape
                        if (nextLandscape && !viewModel.uiState.value.isFullscreen) {
                            viewModel.setFullscreen(true)
                        }
                    } else if (nextLandscape != lastSensorLandscape) {
                        lastSensorLandscape = nextLandscape
                        viewModel.setFullscreen(nextLandscape)
                    }
                }
            }
            if (orientationListener.canDetectOrientation()) {
                orientationListener.enable()
            }
            onDispose {
                orientationListener.disable()
            }
        }
    }

    // Re-hide system bars on Android 9 / API < 30 whenever panels or controls toggle in fullscreen
    LaunchedEffect(state.isFullscreen, activePanel, controlsVisible, showVolumeSlider) {
        if (state.isFullscreen) {
            val activity = context.findActivity() ?: return@LaunchedEffect
            applyPlayerSystemBars(activity, true)
            delay(120L)
            applyPlayerSystemBars(activity, true)
        }
    }

    // Release ExoPlayer & restore orientation/system bars when leaving PlayerScreen
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
                AniLabDiagnosticLogger.logWatchingEpisode(
                    "EXO_FIRST_FRAME",
                    "ep=${viewModel.uiState.value.currentEpisodeNumber}"
                )
            }

            override fun onCues(cueGroup: CueGroup) {
                embeddedCueFlow.value = cueGroup.cues
                    .mapNotNull { it.text?.toString()?.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
            }

            override fun onTracksChanged(tracks: Tracks) {
                val heightMap = linkedMapOf<Int, Pair<Int, Int>>() // height -> (groupIdx, trackIdx)
                val audioList = mutableListOf<PlayerAudioOption>()
                val textList = mutableListOf<PlayerSubtitleOption>()

                tracks.groups.forEachIndexed { groupIdx, group ->
                    when (group.type) {
                        C.TRACK_TYPE_VIDEO -> {
                            for (trackIdx in 0 until group.length) {
                                if (!group.isTrackSupported(trackIdx)) continue
                                val h = group.getTrackFormat(trackIdx).height
                                if (h > 0 && h !in heightMap) {
                                    heightMap[h] = groupIdx to trackIdx
                                }
                            }
                        }

                        C.TRACK_TYPE_AUDIO -> {
                            for (trackIdx in 0 until group.length) {
                                if (!group.isTrackSupported(trackIdx)) continue
                                val fmt = group.getTrackFormat(trackIdx)
                                val baseLabel = fmt.label?.takeIf { it.isNotBlank() }
                                    ?: formatLanguageLabel(fmt.language)
                                val channelHint = when (fmt.channelCount) {
                                    6 -> "5.1"
                                    2 -> "Stereo"
                                    1 -> "Mono"
                                    else -> ""
                                }
                                audioList += PlayerAudioOption(
                                    id = "EMB_AUD_${groupIdx}_$trackIdx",
                                    label = baseLabel,
                                    subLabel = listOfNotNull(
                                        fmt.language?.uppercase(Locale.ENGLISH),
                                        channelHint.takeIf { it.isNotBlank() }
                                    ).joinToString(" • "),
                                    isServerTrack = false,
                                    groupIndex = groupIdx,
                                    trackIndex = trackIdx,
                                    isSelected = group.isTrackSelected(trackIdx)
                                )
                            }
                        }

                        C.TRACK_TYPE_TEXT -> {
                            for (trackIdx in 0 until group.length) {
                                if (!group.isTrackSupported(trackIdx)) continue
                                val fmt = group.getTrackFormat(trackIdx)
                                val label = fmt.label?.takeIf { it.isNotBlank() }
                                    ?: formatLanguageLabel(fmt.language)
                                val code = VttSubtitleParser.inferSubtitleCode(label, fmt.language.orEmpty())
                                textList += PlayerSubtitleOption(
                                    id = "EMB_SUB_${groupIdx}_$trackIdx",
                                    label = label,
                                    code = code,
                                    isEmbeddedTrack = true,
                                    groupIndex = groupIdx,
                                    trackIndex = trackIdx
                                )
                            }
                        }
                    }
                }

                val sortedQualities = if (heightMap.isNotEmpty()) {
                    listOf(PlayerVideoQualityOption(id = "AUTO", label = "AUTO", heightPx = 0)) +
                        heightMap.entries
                            .sortedByDescending { it.key }
                            .map { (height, indices) ->
                                PlayerVideoQualityOption(
                                    id = "H_$height",
                                    label = if (height >= 2160) "4K (${height}P)" else "${height}P",
                                    heightPx = height,
                                    groupIndex = indices.first,
                                    trackIndex = indices.second
                                )
                            }
                } else {
                    emptyList()
                }

                viewModel.updateDiscoveredTracks(
                    qualities = sortedQualities,
                    audioTracks = audioList,
                    subtitleTracks = textList
                )
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                exoIsPlaying = isPlaying
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                val curState = viewModel.uiState.value
                val durMs = exoPlayer.duration
                if (durMs > 0L && !curState.awaitingNewEpisodeMedia) {
                    val posSec = (exoPlayer.currentPosition.coerceAtLeast(0L) / 1000L).toInt()
                    val durSec = (durMs / 1000L).toInt()
                    viewModel.syncPlaybackProgress(posSec, durSec, curState.currentEpisodeNumber)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                exoPlaybackState = playbackState
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        viewModel.onBufferingChanged(true)
                        AniLabDiagnosticLogger.logWatchingEpisode(
                            "EXO_BUFFERING",
                            "ep=${viewModel.uiState.value.currentEpisodeNumber}"
                        )
                    }
                    Player.STATE_READY -> {
                        viewModel.onBufferingChanged(false)
                        viewModel.onPlayerError(null)
                        val curState = viewModel.uiState.value
                        val durMs = exoPlayer.duration
                        if (durMs > 0L && !curState.awaitingNewEpisodeMedia) {
                            val posSec = (exoPlayer.currentPosition.coerceAtLeast(0L) / 1000L).toInt()
                            val durSec = (durMs / 1000L).toInt()
                            viewModel.syncPlaybackProgress(posSec, durSec, curState.currentEpisodeNumber)
                        }
                        AniLabDiagnosticLogger.logWatchingEpisode(
                            "EXO_READY",
                            "ep=${curState.currentEpisodeNumber} durSec=${durMs / 1000L}"
                        )
                    }
                    Player.STATE_ENDED -> {
                        exoIsPlaying = false
                        viewModel.onBufferingChanged(false)
                        viewModel.onMediaEnded()
                    }
                    Player.STATE_IDLE -> viewModel.onBufferingChanged(false)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val curState = viewModel.uiState.value
                AniLabDiagnosticLogger.logWatchingEpisode(
                    "EXO_ERROR",
                    "ep=${curState.currentEpisodeNumber} quality=${curState.selectedQualityId} code=${error.errorCodeName} msg=${error.message}"
                )
                AniLabCrashReporter.addBreadcrumb(
                    "EXO_ERROR",
                    "ep=${curState.currentEpisodeNumber} code=${error.errorCodeName}"
                )
                if (!curState.isPlaying) {
                    viewModel.onBufferingChanged(false)
                    return
                }
                val currentMediaKey = lastPreparedMediaKey
                if (curState.selectedQualityId != "AUTO" && currentMediaKey != lastRetriedQualityMediaKey) {
                    lastRetriedQualityMediaKey = currentMediaKey
                    viewModel.selectQuality(com.example.data.model.VideoQuality.AUTO)
                    runCatching {
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = curState.isPlaying
                    }.onFailure { err ->
                        AniLabCrashReporter.recordHandledException("PLAYER_RETRY_PREPARE", err)
                        viewModel.onPlayerError(error.message ?: "Unable to play video")
                    }
                } else {
                    viewModel.onPlayerError(error.message ?: "Unable to play video")
                }
            }
        }
        exoPlayer.addListener(listener)

        onDispose {
            exoPlayer.removeListener(listener)
            runCatching { exoPlayer.release() }
            runCatching { PlayerMediaCache.clearCache(context) }
            viewModel.persistProgressNow()
            val activity = context.findActivity()
            applyPlayerKeepScreenOn(activity, hostView, false)
            if (activity != null) {
                activity.requestedOrientation = if (isTv) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
                applyPlayerSystemBars(activity, false)
            }
        }
    }

    // Pause on lifecycle ON_PAUSE, re-enforce fullscreen bars on ON_RESUME, save on ON_STOP
    DisposableEffect(lifecycleOwner, exoPlayer, state.isFullscreen) {
        val activity = context.findActivity()
        val decorView = activity?.window?.decorView
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && decorView != null && state.isFullscreen) {
            @Suppress("DEPRECATION")
            decorView.setOnSystemUiVisibilityChangeListener { visibility ->
                val barsVisible = (visibility and View.SYSTEM_UI_FLAG_FULLSCREEN) == 0 ||
                    (visibility and View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0
                if (barsVisible && state.isFullscreen) {
                    applyPlayerSystemBars(activity, true)
                }
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    applyPlayerKeepScreenOn(activity, hostView, latestKeepScreenOn)
                    if (state.isFullscreen && activity != null) {
                        applyPlayerSystemBars(activity, true)
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.setPlaying(false)
                    applyPlayerKeepScreenOn(activity, hostView, false)
                }
                Lifecycle.Event.ON_STOP -> viewModel.persistProgressNow()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && decorView != null) {
                @Suppress("DEPRECATION")
                decorView.setOnSystemUiVisibilityChangeListener(null)
            }
        }
    }

    // Immediately stop & clear ExoPlayer when switching episode so prior episode's timestamp cannot leak
    var preparedEpisodeNumber by remember { mutableIntStateOf(-1) }
    LaunchedEffect(state.currentEpisodeNumber) {
        if (preparedEpisodeNumber != state.currentEpisodeNumber) {
            preparedEpisodeNumber = -1
            lastPreparedMediaKey = null
            hasRenderedFirstFrame = false
            embeddedCueFlow.value = ""
            vttCueFlow.value = ""
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            exoPlayer.seekTo(0L)
        }
    }

    // Prepare MediaItem (decoupled from VTT subtitle changes so subtitle/delay switching never reloads video)
    val activeStreamUrl = state.effectiveStreamUrl
    val activeSubCode = state.selectedSubtitle?.code
    val activeSubUrl = state.selectedSubtitle?.url.orEmpty()
    LaunchedEffect(
        state.stream?.animeId,
        state.stream?.episodeNumber,
        state.selectedServer?.id,
        activeStreamUrl
    ) {
        val targetStream = state.stream ?: return@LaunchedEffect
        if (targetStream.episodeNumber != state.currentEpisodeNumber) return@LaunchedEffect
        val url = activeStreamUrl
        if (url == null) {
            lastPreparedMediaKey = null
            preparedEpisodeNumber = -1
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            return@LaunchedEffect
        }
        val srvId = state.selectedServer?.id.orEmpty()
        val mediaKey = "${targetStream.animeId}:${targetStream.episodeNumber}:$srvId:$url"
        if (mediaKey == lastPreparedMediaKey) return@LaunchedEffect
        lastPreparedMediaKey = mediaKey
        lastRetriedQualityMediaKey = null

        activeHeadersRef.set(
            com.example.data.player.mediaRequestHeaders(
                referer = state.effectiveReferer.takeIf { it.isNotBlank() },
                userAgent = PlayerMediaCache.STREAM_USER_AGENT,
                extraHeaders = state.effectiveHeaders
            )
        )
        activePlaylistKeyRef.set(state.selectedServer?.playlistKey?.takeIf { it.isNotBlank() })
        val mediaItemBuilder = MediaItem.Builder()
            .setUri(Uri.parse(url))
        detectMimeType(url, state.selectedServer?.kind)?.let { mime ->
            mediaItemBuilder.setMimeType(mime)
        }

        val startPositionMs = (viewModel.positionSeconds.value * 1000L).coerceAtLeast(0L)
        exoPlayer.setMediaItem(mediaItemBuilder.build(), startPositionMs)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = state.isPlaying
        preparedEpisodeNumber = targetStream.episodeNumber
        viewModel.onEpisodeMediaPrepared(targetStream.episodeNumber)
    }

    // Probe HLS master playlists for #EXT-X-MEDIA:TYPE=SUBTITLES tracks and merge into subtitle menu
    LaunchedEffect(activeStreamUrl, state.effectiveReferer, state.effectiveHeaders) {
        val url = activeStreamUrl.orEmpty()
        if (url.contains(".m3u8", ignoreCase = true) && !url.startsWith("file://")) {
            val master = StreamPlaylistParser.fetchAndParseHlsMaster(
                client = viewModel.mediaOkHttpClient,
                masterUrl = url,
                referer = state.effectiveReferer,
                headers = state.effectiveHeaders,
                playlistKey = state.selectedServer?.playlistKey.orEmpty()
            )
            val hlsSubs = master?.subtitleTracks.orEmpty()
                .filter { it.url.isNotBlank() }
                .map { sub ->
                    val labelText = sub.label.ifBlank { sub.language.ifBlank { "English" } }
                    SubtitleTrack(
                        language = labelText,
                        code = VttSubtitleParser.inferSubtitleCode(labelText, sub.language),
                        sampleCue = "",
                        url = sub.url,
                        providerId = state.selectedServer?.providerId.orEmpty(),
                        referer = state.effectiveReferer,
                        headers = state.effectiveHeaders
                    )
                }
            if (hlsSubs.isNotEmpty()) {
                viewModel.mergeHlsManifestSubtitles(hlsSubs)
            }
        }
    }

    // Fetch and parse external VTT/SRT/ASS cues seamlessly without reloading ExoPlayer
    LaunchedEffect(
        activeSubUrl,
        activeSubCode,
        state.effectiveSubtitleReferer,
        state.effectiveSubtitleHeaders
    ) {
        if (activeSubCode == "OFF" || activeSubUrl.isBlank()) {
            parsedVttCues = emptyList()
            externalSubLoadFailed = false
            vttCueFlow.value = ""
        } else {
            externalSubLoadFailed = false
            val fetched = VttSubtitleParser.fetchAndParse(
                client = viewModel.mediaOkHttpClient,
                url = activeSubUrl,
                referer = state.effectiveSubtitleReferer,
                headers = state.effectiveSubtitleHeaders,
                languageHint = state.selectedSubtitle?.code ?: state.selectedSubtitle?.language.orEmpty()
            )
            parsedVttCues = fetched
            if (fetched.isEmpty()) {
                externalSubLoadFailed = true
                vttCueFlow.value = ""
                viewModel.onExternalSubtitleLoadEmpty(activeSubUrl)
            }
        }
    }

    // Sync play/pause, speed (including 2x hold), volume/mute
    LaunchedEffect(state.isPlaying) {
        exoPlayer.playWhenReady = state.isPlaying
    }
    LaunchedEffect(state.effectiveSpeed) {
        exoPlayer.setPlaybackSpeed(state.effectiveSpeed)
    }
    LaunchedEffect(state.isMuted) {
        exoPlayer.volume = if (state.isMuted) 0f else 1f
    }

    // Sync TrackSelectionParameters for Quality + Embedded Audio + Subtitles across ALL formats
    LaunchedEffect(
        state.selectedQualityId,
        state.selectedEmbeddedAudioId,
        activeSubCode,
        state.selectedEmbeddedSubId,
        state.discoveredQualities,
        state.discoveredAudioTracks,
        state.discoveredSubtitleTracks
    ) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)

        // Video Quality
        val chosenQuality = state.availableQualityOptions.firstOrNull { it.id == state.selectedQualityId }
        if (chosenQuality == null || chosenQuality.heightPx <= 0) {
            builder.setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
        } else {
            val targetH = chosenQuality.heightPx
            builder.setMaxVideoSize(Int.MAX_VALUE, targetH)
            val tracks = exoPlayer.currentTracks
            for (group in tracks.groups) {
                if (group.type == C.TRACK_TYPE_VIDEO) {
                    val matchingIndices = (0 until group.length).filter { idx ->
                        group.isTrackSupported(idx) && group.getTrackFormat(idx).height == targetH
                    }
                    if (matchingIndices.isNotEmpty()) {
                        builder.setOverrideForType(
                            TrackSelectionOverride(group.mediaTrackGroup, matchingIndices)
                        )
                        break
                    }
                }
            }
        }

        // Embedded Audio
        val embAudioId = state.selectedEmbeddedAudioId
        if (embAudioId != null) {
            val chosenAudio = state.discoveredAudioTracks.firstOrNull { it.id == embAudioId }
            if (chosenAudio != null) {
                val audioGroup = exoPlayer.currentTracks.groups.getOrNull(chosenAudio.groupIndex)
                if (audioGroup != null && audioGroup.type == C.TRACK_TYPE_AUDIO && chosenAudio.trackIndex in 0 until audioGroup.length) {
                    builder.setOverrideForType(
                        TrackSelectionOverride(audioGroup.mediaTrackGroup, chosenAudio.trackIndex)
                    )
                }
            }
        }

        // Subtitles (Off vs Embedded vs Server VTT)
        if (activeSubCode == "OFF") {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            val embSubId = state.selectedEmbeddedSubId
            if (embSubId != null) {
                val chosenSub = state.discoveredSubtitleTracks.firstOrNull { it.id == embSubId }
                if (chosenSub != null) {
                    val subGroup = exoPlayer.currentTracks.groups.getOrNull(chosenSub.groupIndex)
                    if (subGroup != null && subGroup.type == C.TRACK_TYPE_TEXT && chosenSub.trackIndex in 0 until subGroup.length) {
                        builder.setOverrideForType(
                            TrackSelectionOverride(subGroup.mediaTrackGroup, chosenSub.trackIndex)
                        )
                    }
                }
            } else {
                builder.setPreferredTextLanguage("en")
                    .setSelectUndeterminedTextLanguage(true)
            }
        }

        val nextParams = builder.build()
        if (nextParams != exoPlayer.trackSelectionParameters) {
            exoPlayer.trackSelectionParameters = nextParams
        }
    }

    // Collect explicit user seeks (seekbar drag/tap, Skip Intro, D-pad/double-tap +/-10s)
    // Coalesce rapid back-to-back seeks while keeping single seeks instantaneous.
    LaunchedEffect(viewModel, exoPlayer) {
        var lastSeekDispatchMs = 0L
        viewModel.seekCommands.collectLatest { targetSec ->
            if (exoPlayer.playbackState == Player.STATE_IDLE) return@collectLatest
            val now = android.os.SystemClock.elapsedRealtime()
            val sinceLast = now - lastSeekDispatchMs
            if (sinceLast in 0L..220L) {
                delay(110L)
            }
            lastSeekDispatchMs = android.os.SystemClock.elapsedRealtime()
            val rawTargetMs = (targetSec * 1000L).coerceAtLeast(0L)
            val durMs = exoPlayer.duration
            val safeTargetMs = if (durMs > 2_000L) {
                rawTargetMs.coerceIn(0L, durMs - 1_000L)
            } else {
                rawTargetMs
            }
            exoPlayer.seekTo(safeTargetMs)
        }
    }

    // Poll ExoPlayer position cleanly for smooth UI progress, real duration sync, & decoupled VTT cue matching
    LaunchedEffect(exoPlayer, state.currentEpisodeNumber, preparedEpisodeNumber, parsedVttCues, state.subtitleDelaySeconds, activeSubCode) {
        while (isActive) {
            val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val durMs = exoPlayer.duration
            val readyToSync = preparedEpisodeNumber == state.currentEpisodeNumber &&
                exoPlayer.playbackState == Player.STATE_READY &&
                durMs > 0L
            if (readyToSync) {
                val posSec = (posMs / 1000L).toInt()
                val durSec = (durMs.coerceAtLeast(0L) / 1000L).toInt()
                viewModel.syncPlaybackProgress(posSec, durSec, preparedEpisodeNumber)
            }
            vttCueFlow.value = if (activeSubCode != "OFF" && parsedVttCues.isNotEmpty()) {
                VttSubtitleParser.findActiveCueText(
                    cues = parsedVttCues,
                    positionMs = posMs,
                    delaySeconds = state.subtitleDelaySeconds
                ).orEmpty()
            } else {
                ""
            }
            delay(150L)
        }
    }

    // Auto-clear double-tap seek indicator & aspect mode badge
    LaunchedEffect(seekFeedbackNonce) {
        if (seekFeedbackNonce > 0) {
            delay(700L)
            seekFeedbackLabel = null
        }
    }
    LaunchedEffect(aspectFeedbackNonce) {
        if (aspectFeedbackNonce > 0) {
            delay(900L)
            aspectFeedbackLabel = null
        }
    }

    BackHandler(enabled = isTv || activePanel != PlayerOverlayPanel.NONE || showCommentsPanel || state.isFullscreen) {
        when {
            activePanel != PlayerOverlayPanel.NONE -> activePanel = PlayerOverlayPanel.NONE
            showCommentsPanel -> showCommentsPanel = false
            isTv -> {
                viewModel.persistProgressNow()
                onBack()
            }
            state.isFullscreen -> viewModel.toggleFullscreen()
        }
    }

    when {
        state.isLoading && state.stream == null -> Box(
            modifier = modifier
                .fillMaxSize()
                .background(AniLabSurface)
        ) {
            FreakLoadingOverlay()
        }
        state.errorMessage != null || state.stream == null -> AniLabErrorState(
            message = state.errorMessage ?: "Stream unavailable.",
            onRetry = { viewModel.loadEpisode(state.currentEpisodeNumber) },
            onResetServerMode = viewModel::restoreNormalServerAndReload,
            modifier = modifier
        )
        else -> {
            val stream = state.stream ?: return
            val hasDub = state.hasDubOnServer
            val onlyReadyOrEmbed = state.subtitlePrefs.showOnlyReadyOrEmbedServers
            val slot1Servers = filterDisplayedServers(state.serversForSlot1(), onlyReadyOrEmbed)
            val slot2Servers = filterDisplayedServers(state.serversForSlot2(), onlyReadyOrEmbed)
            val slot1Server = state.serverForSlot1()
            val slot2Server = state.serverForSlot2()
            val firstComment = state.comments.firstOrNull()

            if (isTv) {
                LaunchedEffect(controlsVisible, activePanel, state.isUsingEmbedPlayer, stream.episodeNumber) {
                    if (activePanel != PlayerOverlayPanel.NONE || state.isUsingEmbedPlayer) return@LaunchedEffect
                    val transitionedToVisible = controlsVisible && !lastControlsVisibleForFocus
                    lastControlsVisibleForFocus = controlsVisible
                    if (transitionedToVisible) {
                        delay(80L)
                        runCatching { playPauseFocusRequester.requestFocus() }
                    } else if (!controlsVisible) {
                        runCatching { tvFocusRequester.requestFocus() }
                    }
                }
            }

            BoxWithConstraints(
                modifier = modifier
                    .fillMaxSize()
                    .background(if (state.isFullscreen) Color.Black else AniLabSurface)
                    .then(
                        if (isTv) {
                            Modifier
                                .focusRequester(tvFocusRequester)
                                .focusable()
                                .onPreviewKeyEvent { event ->
                                    if (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) {
                                        if (event.type == KeyEventType.KeyUp && suppressNextCenterKeyUp) {
                                            suppressNextCenterKeyUp = false
                                            return@onPreviewKeyEvent true
                                        }
                                    }
                                    if (event.type != KeyEventType.KeyDown || state.controlsLocked || state.isUsingEmbedPlayer) {
                                        return@onPreviewKeyEvent false
                                    }
                                    if (activePanel != PlayerOverlayPanel.NONE) {
                                        return@onPreviewKeyEvent false
                                    }
                                    if (controlsVisible) {
                                        controlsInteractionNonce++
                                    }
                                    when (event.key) {
                                        Key.MediaPlayPause -> {
                                            val nextPlaying = !viewModel.uiState.value.isPlaying
                                            viewModel.togglePlayPause()
                                            seekFeedbackIsCenter = true
                                            seekFeedbackLabel = if (nextPlaying) "Playing" else "Paused"
                                            seekFeedbackNonce++
                                            controlsVisible = true
                                            controlsInteractionNonce++
                                            true
                                        }
                                        Key.MediaPlay -> {
                                            if (!viewModel.uiState.value.isPlaying) viewModel.togglePlayPause()
                                            controlsVisible = true
                                            controlsInteractionNonce++
                                            true
                                        }
                                        Key.MediaPause -> {
                                            if (viewModel.uiState.value.isPlaying) viewModel.togglePlayPause()
                                            controlsVisible = true
                                            controlsInteractionNonce++
                                            true
                                        }
                                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                            // Only intercept OK/Enter when controls are hidden so focused buttons work normally,
                                            // and swallow the matching KeyUp so Play/Pause is never accidentally triggered.
                                            if (!controlsVisible) {
                                                suppressNextCenterKeyUp = true
                                                controlsVisible = true
                                                controlsInteractionNonce++
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        Key.MediaRewind -> {
                                            viewModel.seekBy(-10)
                                            seekFeedbackIsLeft = true
                                            seekFeedbackIsCenter = false
                                            seekFeedbackLabel = "« 10s"
                                            seekFeedbackNonce++
                                            controlsVisible = true
                                            controlsInteractionNonce++
                                            true
                                        }
                                        Key.DirectionLeft -> {
                                            if (!controlsVisible) {
                                                viewModel.seekBy(-10)
                                                seekFeedbackIsLeft = true
                                                seekFeedbackIsCenter = false
                                                seekFeedbackLabel = "« 10s"
                                                seekFeedbackNonce++
                                                controlsVisible = true
                                                controlsInteractionNonce++
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        Key.MediaFastForward -> {
                                            viewModel.seekBy(10)
                                            seekFeedbackIsLeft = false
                                            seekFeedbackIsCenter = false
                                            seekFeedbackLabel = "10s »"
                                            seekFeedbackNonce++
                                            controlsVisible = true
                                            controlsInteractionNonce++
                                            true
                                        }
                                        Key.DirectionRight -> {
                                            if (!controlsVisible) {
                                                viewModel.seekBy(10)
                                                seekFeedbackIsLeft = false
                                                seekFeedbackIsCenter = false
                                                seekFeedbackLabel = "10s »"
                                                seekFeedbackNonce++
                                                controlsVisible = true
                                                controlsInteractionNonce++
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        Key.DirectionUp, Key.DirectionDown -> {
                                            if (!controlsVisible) {
                                                controlsVisible = true
                                                controlsInteractionNonce++
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        else -> false
                                    }
                                }
                        } else {
                            Modifier
                        }
                    )
            ) {
                val imeBottomPx = WindowInsets.ime.getBottom(LocalDensity.current)
                val isCommentingCompact = !state.isFullscreen && showCommentsPanel
                val isKeyboardCommenting = isCommentingCompact && (imeBottomPx > 0 || isCommentInputFocused)
                val targetPortraitHeight = when {
                    isKeyboardCommenting -> (maxHeight * 0.15f).coerceIn(106.dp, 146.dp)
                    isCommentingCompact -> (maxHeight * 0.23f).coerceIn(155.dp, 205.dp)
                    else -> (maxHeight * 0.34f).coerceIn(240.dp, 310.dp)
                }
                val portraitPlayerHeight by animateDpAsState(
                    targetValue = targetPortraitHeight,
                    animationSpec = tween(durationMillis = 220),
                    label = "portrait_player_height"
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (state.isFullscreen) Color.Black else AniLabSurface)
                ) {
                    // Top Video Player Stage (TextureView ContentFrame clipped cleanly so gray surface below never turns black)
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (state.isFullscreen) Modifier.fillMaxSize()
                                else Modifier.height(portraitPlayerHeight)
                            )
                            .clipToBounds()
                            .background(Color.Black)
                            .pointerInput(state.controlsLocked, stream.episodeNumber) {
                                detectTapGestures(
                                    onPress = {
                                        try {
                                            tryAwaitRelease()
                                        } finally {
                                            if (isSpeedHold) {
                                                isSpeedHold = false
                                                viewModel.setSpeedOverride(null)
                                            }
                                        }
                                    },
                                    onLongPress = {
                                        if (!state.controlsLocked) {
                                            isSpeedHold = true
                                            viewModel.setSpeedOverride(2.0f)
                                        }
                                    },
                                    onDoubleTap = { offset ->
                                        if (!state.controlsLocked) {
                                            val w = size.width.toFloat().coerceAtLeast(1f)
                                            when {
                                                offset.x < w / 3f -> {
                                                    viewModel.seekBy(-10)
                                                    seekFeedbackIsLeft = true
                                                    seekFeedbackIsCenter = false
                                                    seekFeedbackLabel = "« 10s"
                                                }
                                                offset.x > (w * 2f) / 3f -> {
                                                    viewModel.seekBy(10)
                                                    seekFeedbackIsLeft = false
                                                    seekFeedbackIsCenter = false
                                                    seekFeedbackLabel = "10s »"
                                                }
                                                else -> {
                                                    val nextPlaying = !viewModel.uiState.value.isPlaying
                                                    viewModel.togglePlayPause()
                                                    seekFeedbackIsCenter = true
                                                    seekFeedbackLabel = if (nextPlaying) "Playing" else "Paused"
                                                }
                                            }
                                            seekFeedbackNonce++
                                        }
                                    },
                                    onTap = {
                                        if (state.controlsLocked) {
                                            lockIndicatorVisible = true
                                            lockIndicatorNonce++
                                        } else {
                                            controlsVisible = !controlsVisible
                                            if (!controlsVisible) showVolumeSlider = false
                                        }
                                    }
                                )
                            }
                            .testTag("player_video_stage")
                    ) {
                        val stageHeightDp = maxHeight.value
                        val stageRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else (16f / 9f)
                        val frameModifier: Modifier = when (state.aspectMode) {
                            VideoAspectMode.RATIO_16_9 -> if (stageRatio > (16f / 9f)) {
                                Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
                            } else {
                                Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(16f / 9f, matchHeightConstraintsFirst = false)
                            }
                            VideoAspectMode.RATIO_4_3 -> if (stageRatio > (4f / 3f)) {
                                Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(4f / 3f, matchHeightConstraintsFirst = true)
                            } else {
                                Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(4f / 3f, matchHeightConstraintsFirst = false)
                            }
                            else -> Modifier.fillMaxSize()
                        }
                        val frameScale: ContentScale = when (state.aspectMode) {
                            VideoAspectMode.FIT -> ContentScale.Fit
                            VideoAspectMode.FILL -> ContentScale.FillBounds
                            VideoAspectMode.RATIO_16_9 -> ContentScale.FillBounds
                            VideoAspectMode.RATIO_4_3 -> ContentScale.FillBounds
                            VideoAspectMode.CENTER -> ContentScale.None
                            VideoAspectMode.BEST_FIT -> ContentScale.Crop
                        }
                        LaunchedEffect(exoPlayer, state.aspectMode) {
                            exoPlayer.videoScalingMode = when (state.aspectMode) {
                                VideoAspectMode.BEST_FIT -> androidx.media3.common.C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
                                else -> androidx.media3.common.C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                            }
                        }

                        if (state.isUsingEmbedPlayer && state.selectedServer != null) {
                            PlayerEmbedWebView(
                                embedUrl = state.selectedServer!!.url,
                                headers = state.effectiveHeaders,
                                isFullscreen = state.isFullscreen,
                                onRequestFullscreen = viewModel::setFullscreen,
                                onUserInteraction = {
                                    embedControlsVisible = true
                                    embedTouchNonce++
                                    if (state.controlsLocked) {
                                        lockIndicatorVisible = true
                                        lockIndicatorNonce++
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("player_embed_webview")
                            )
                        } else {
                            ContentFrame(
                                player = exoPlayer,
                                modifier = frameModifier,
                                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                                contentScale = frameScale,
                                shutter = {
                                    if (!hasRenderedFirstFrame) {
                                        val shutterFallback = remember(stream.animeId) {
                                            PosterResolver.peekHomeCardPoster(stream.animeId)
                                                ?: PosterResolver.peekLastPoster(stream.animeId)
                                        }
                                        AsyncPosterImage(
                                            posterKeyOrUrl = stream.posterKey.ifBlank { shutterFallback.orEmpty() },
                                            fallbackKeyOrUrl = shutterFallback,
                                            contentDescription = stream.animeTitle,
                                            modifier = Modifier.fillMaxSize(),
                                            targetWidthPx = 720,
                                            targetHeightPx = 405,
                                            scale = Scale.FILL,
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                }
                            )
                        }

                        if ((state.isBuffering && state.isPlaying && state.playerErrorMessage == null && !state.isUsingEmbedPlayer) ||
                            state.resolvingServerId != null ||
                            state.isFindingWorkingServer
                        ) {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CircularProgressIndicator(
                                    color = AniLabRed,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(40.dp)
                                )
                                if (state.resolvingServerId != null || state.isFindingWorkingServer) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = if (state.resolvingServerId != null) {
                                            "Connecting to ${state.selectedServer?.name ?: "server"}..."
                                        } else {
                                            "Finding working server..."
                                        },
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(100.dp))
                                            .background(Color(0xAA121318))
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        // Clean borderless 2x Hold Speed text (no dark rounded background)
                        if (isSpeedHold) {
                            Text(
                                text = "2x >>",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    shadow = Shadow(color = Color.Black, blurRadius = 6f)
                                ),
                                color = Color.White,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .then(if (state.isFullscreen) Modifier else Modifier.statusBarsPadding())
                                    .padding(top = 18.dp)
                                    .testTag("player_2x_speed_pill")
                            )
                        }

                        // Clean borderless Double-tap -10s / +10s / Play-Pause feedback
                        seekFeedbackLabel?.let { label ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    shadow = Shadow(color = Color.Black, blurRadius = 6f)
                                ),
                                color = Color.White,
                                modifier = Modifier
                                    .align(
                                        when {
                                            seekFeedbackIsCenter -> Alignment.Center
                                            seekFeedbackIsLeft -> Alignment.CenterStart
                                            else -> Alignment.CenterEnd
                                        }
                                    )
                                    .padding(horizontal = 40.dp)
                                    .testTag("player_seek_feedback")
                            )
                        }

                        // Clean borderless Aspect Ratio cycle feedback
                        aspectFeedbackLabel?.let { label ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    shadow = Shadow(color = Color.Black, blurRadius = 6f)
                                ),
                                color = Color.White,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .testTag("player_aspect_feedback")
                            )
                        }

                        // Isolated Subtitle Cue overlay so 150ms VTT/embedded cue updates never recompose PlayerScreen or episode grid
                        PlayerSubtitleOverlay(
                            selectedSub = state.selectedSubtitle,
                            activeSubUrl = activeSubUrl,
                            externalSubLoadFailed = externalSubLoadFailed,
                            vttCueFlow = vttCueFlow,
                            embeddedCueFlow = embeddedCueFlow,
                            playerErrorMessage = state.playerErrorMessage,
                            subPrefs = state.subtitlePrefs,
                            subtitleDelaySeconds = state.subtitleDelaySeconds,
                            stageHeightDp = stageHeightDp,
                            controlsVisible = controlsVisible,
                            controlsLocked = state.controlsLocked,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )

                        val bannerText = castStatusBanner ?: state.serverSwitchNotice
                        LaunchedEffect(state.serverSwitchNotice) {
                            if (state.serverSwitchNotice != null) {
                                delay(3_500L)
                                viewModel.clearServerSwitchNotice()
                            }
                        }
                        if (bannerText != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .then(if (state.isFullscreen) Modifier else Modifier.statusBarsPadding())
                                    .padding(top = 56.dp)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(Color(0xCC1F222A))
                                    .clickable {
                                        castStatusBanner = null
                                        viewModel.clearServerSwitchNotice()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = bannerText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }

                        if (state.isUsingEmbedPlayer && (embedControlsVisible || !state.controlsLocked)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                                    .then(if (state.isFullscreen) Modifier else Modifier.statusBarsPadding())
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!isTv) {
                                    IconButton(
                                        onClick = {
                                            if (state.isFullscreen) {
                                                viewModel.toggleFullscreen()
                                            } else {
                                                viewModel.persistProgressNow()
                                                onBack()
                                            }
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(Color(0x88121318))
                                            .testTag("player_embed_back_button")
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_back),
                                            contentDescription = "Back",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .height(if (isTv) 38.dp else 34.dp)
                                        .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.08f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0x99121318))
                                        .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                        .clickable { activePanel = PlayerOverlayPanel.QUALITY_SETTINGS }
                                        .padding(horizontal = 12.dp)
                                        .testTag("player_embed_switch_server_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Switch Server",
                                        fontSize = if (isTv) 13.sp else 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                                if (!isTv) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    IconButton(
                                        onClick = viewModel::toggleFullscreen,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(Color(0x88121318))
                                            .testTag("player_embed_fullscreen_button")
                                    ) {
                                        Image(
                                            painter = painterResource(
                                                id = if (state.isFullscreen) {
                                                    R.drawable.exo_ic_fullscreen_exit
                                                } else {
                                                    R.drawable.exo_ic_fullscreen_enter
                                                }
                                            ),
                                            contentDescription = if (state.isFullscreen) {
                                                "Exit fullscreen"
                                            } else {
                                                "Rotate to fullscreen"
                                            },
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        } else if (state.controlsLocked && !state.isUsingEmbedPlayer) {
                            if (lockIndicatorVisible) {
                                Box(
                                    modifier = Modifier
                                        .then(if (state.isFullscreen) Modifier else Modifier.statusBarsPadding())
                                        .padding(start = 20.dp, top = 16.dp)
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(AniLabCard.copy(alpha = 0.85f))
                                        .clickable(onClick = viewModel::toggleLock)
                                        .testTag("player_unlock_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_unlock),
                                        contentDescription = "Unlock player controls",
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        } else if (controlsVisible && !state.isUsingEmbedPlayer) {
                            // Fully transparent overlay (no dark scrim alpha over video)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Transparent)
                                    .focusProperties { canFocus = !isTv || activePanel == PlayerOverlayPanel.NONE }
                                    .then(if (state.isFullscreen) Modifier else Modifier.statusBarsPadding())
                            ) {
                                // Top bar: Portrait (Back + EpTitle + Sub + Cast) | Fullscreen (+ Server pill + Speed + Episodes + Settings)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.TopCenter)
                                        .padding(
                                            horizontal = if (isCommentingCompact) 6.dp else 10.dp,
                                            vertical = if (isCommentingCompact) 2.dp else 8.dp
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!isTv) {
                                        IconButton(
                                            onClick = {
                                                if (state.isFullscreen) {
                                                    viewModel.toggleFullscreen()
                                                } else {
                                                    viewModel.persistProgressNow()
                                                    onBack()
                                                }
                                            },
                                            modifier = Modifier
                                                .size(42.dp)
                                                .minimumInteractiveComponentSize()
                                                .testTag("player_back_button")
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.ic_back),
                                                contentDescription = "Back",
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                    } else {
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }

                                    Text(
                                        text = stream.episodeTitle,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = if (isTv) 19.sp else 17.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )

                                    if (isTv) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .height(36.dp)
                                                    .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.07f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                                    .background(Color(0x99121318))
                                                    .clickable { activePanel = PlayerOverlayPanel.EPISODES }
                                                    .padding(horizontal = 12.dp)
                                                    .testTag("player_episodes_button"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "Episodes",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .height(36.dp)
                                                    .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.07f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                                    .background(Color(0x99121318))
                                                    .clickable { activePanel = PlayerOverlayPanel.QUALITY_SETTINGS }
                                                    .padding(horizontal = 12.dp)
                                                    .testTag("player_fullscreen_server_pill"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "Server • ${state.activeServerPillLabel}",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .height(36.dp)
                                                    .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.07f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                                    .background(Color(0x99121318))
                                                    .clickable { activePanel = PlayerOverlayPanel.SUBTITLES }
                                                    .padding(horizontal = 12.dp)
                                                    .testTag("player_subtitle_button"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "Subtitles",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .height(36.dp)
                                                    .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.07f)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                                    .background(Color(0x99121318))
                                                    .clickable { activePanel = PlayerOverlayPanel.SPEED }
                                                    .padding(horizontal = 12.dp)
                                                    .testTag("player_speed_button"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "Speed",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    } else {
                                        if (state.isFullscreen) {
                                            Box(
                                                modifier = Modifier
                                                    .padding(end = 6.dp)
                                                    .height(30.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .tvFocusGlow(shape = RoundedCornerShape(8.dp), focusedScale = 1.08f)
                                                    .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                                    .background(Color(0x55121318))
                                                    .clickable { activePanel = PlayerOverlayPanel.QUALITY_SETTINGS }
                                                    .padding(horizontal = 10.dp)
                                                    .testTag("player_fullscreen_server_pill"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = state.activeServerPillLabel,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                            }

                                            IconButton(
                                                onClick = { activePanel = PlayerOverlayPanel.SPEED },
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                    .testTag("player_speed_button")
                                            ) {
                                                Image(
                                                    painter = painterResource(id = R.drawable.exo_ic_speed),
                                                    contentDescription = "Playback speed",
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }

                                        IconButton(
                                            onClick = {
                                                if (!state.isUsingEmbedPlayer) {
                                                    activePanel = PlayerOverlayPanel.SUBTITLES
                                                }
                                            },
                                            enabled = !state.isUsingEmbedPlayer,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .tvFocusGlow(shape = CircleShape, focusedScale = 1.12f)
                                                .testTag("player_subtitle_button")
                                        ) {
                                            val subOn = !state.isUsingEmbedPlayer &&
                                                state.selectedSubtitle != null &&
                                                state.selectedSubtitle?.code != "OFF"
                                            Image(
                                                painter = painterResource(
                                                    id = if (subOn) R.drawable.exo_ic_subtitle_on else R.drawable.exo_ic_subtitle_off
                                                ),
                                                contentDescription = if (state.isUsingEmbedPlayer) "Subtitles off for embed" else "Subtitles and Audio",
                                                modifier = Modifier.size(22.dp),
                                                alpha = if (state.isUsingEmbedPlayer) 0.4f else 1f
                                            )
                                        }

                                        IconButton(
                                            onClick = {
                                                castStatusBanner = "Casting ${stream.animeTitle} Ep ${stream.episodeNumber} ready"
                                            },
                                            modifier = Modifier
                                                .size(38.dp)
                                                .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                .testTag("player_cast_button")
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.ic_cast),
                                                contentDescription = "Cast",
                                                modifier = Modifier.size(22.dp),
                                                colorFilter = ColorFilter.tint(Color.White)
                                            )
                                        }

                                        if (state.isFullscreen) {
                                            IconButton(
                                                onClick = { activePanel = PlayerOverlayPanel.EPISODES },
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                    .testTag("player_episodes_button")
                                            ) {
                                                Image(
                                                    painter = painterResource(id = R.drawable.ic_episode),
                                                    contentDescription = "Episodes",
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }

                                            IconButton(
                                                onClick = { activePanel = PlayerOverlayPanel.QUALITY_SETTINGS },
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                    .testTag("player_quality_button")
                                            ) {
                                                Image(
                                                    painter = painterResource(id = R.drawable.ic_settings),
                                                    contentDescription = "Quality settings",
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Optional Volume Slider
                                if (showVolumeSlider) {
                                    val volumeFocusRequester = remember { FocusRequester() }
                                    LaunchedEffect(isTv, showVolumeSlider) {
                                        if (isTv && showVolumeSlider) {
                                            delay(80L)
                                            runCatching { volumeFocusRequester.requestFocus() }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .padding(start = 18.dp)
                                            .width(if (isTv) 196.dp else 170.dp)
                                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = Color.White, focusedScale = 1.04f, borderWidth = 2.dp)
                                            .clip(RoundedCornerShape(100.dp))
                                            .background(Color(0xCC1F222A))
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                            .then(
                                                if (isTv) {
                                                    Modifier
                                                        .focusRequester(volumeFocusRequester)
                                                        .focusable()
                                                        .onPreviewKeyEvent { event ->
                                                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                                            when (event.key) {
                                                                Key.DirectionLeft -> {
                                                                    applyUserVolume(((if (state.isMuted) 0f else state.volume) - 0.1f).coerceIn(0f, 1f))
                                                                    true
                                                                }
                                                                Key.DirectionRight -> {
                                                                    applyUserVolume(((if (state.isMuted) 0f else state.volume) + 0.1f).coerceIn(0f, 1f))
                                                                    true
                                                                }
                                                                Key.DirectionUp,
                                                                Key.DirectionDown,
                                                                Key.Back,
                                                                Key.Escape,
                                                                Key.DirectionCenter,
                                                                Key.Enter -> {
                                                                    showVolumeSlider = false
                                                                    true
                                                                }
                                                                else -> false
                                                            }
                                                        }
                                                } else {
                                                    Modifier
                                                }
                                            ),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Image(
                                            painter = painterResource(
                                                id = if (state.isMuted) R.drawable.ic_vol_mute else R.drawable.ic_volume_up
                                            ),
                                            contentDescription = "Mute",
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clickable(onClick = toggleUserMute)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Slider(
                                            value = if (state.isMuted) 0f else state.volume,
                                            onValueChange = applyUserVolume,
                                            colors = SliderDefaults.colors(
                                                thumbColor = Color.White,
                                                activeTrackColor = AniLabRed,
                                                inactiveTrackColor = Color(0xFF3C3F4A)
                                            ),
                                            modifier = Modifier
                                                .height(24.dp)
                                                .focusProperties { canFocus = !isTv }
                                        )
                                    }
                                }

                                // Isolated Skip Intro / Outro button + Seekbar
                                val displayDurationSeconds = state.effectiveDurationSeconds
                                val introRange = state.effectiveIntroRange(displayDurationSeconds)
                                val outroRange = state.effectiveOutroRange(displayDurationSeconds)
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    if (state.skipIntroEnabled && (introRange != null || outroRange != null)) {
                                        PlayerSkipButton(
                                            positionFlow = viewModel.positionSeconds,
                                            durationSeconds = displayDurationSeconds,
                                            introStartSeconds = introRange?.first,
                                            introEndSeconds = introRange?.last,
                                            outroStartSeconds = outroRange?.first,
                                            outroEndSeconds = outroRange?.last,
                                            onSkipIntro = viewModel::skipIntro,
                                            onSkipOutro = viewModel::skipOutro,
                                            allowAutoFocus = isTv && activePanel == PlayerOverlayPanel.NONE && !showVolumeSlider,
                                            modifier = Modifier
                                                .align(Alignment.End)
                                                .padding(end = 2.dp, bottom = 10.dp)
                                        )
                                    }

                                    PlayerSeekBarSection(
                                        positionFlow = viewModel.positionSeconds,
                                        durationSeconds = displayDurationSeconds,
                                        introStartSeconds = introRange?.first,
                                        introEndSeconds = introRange?.last,
                                        outroStartSeconds = outroRange?.first,
                                        outroEndSeconds = outroRange?.last,
                                        onSeekTo = viewModel::seekTo
                                    )

                                    Spacer(modifier = Modifier.height(4.dp))

                                    // Bottom controls bar with TRUE horizontal centering for Play/Pause/Prev/Next
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.align(Alignment.CenterStart),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (!isTv) {
                                                IconButton(
                                                    onClick = viewModel::toggleLock,
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                        .testTag("player_lock_button")
                                                ) {
                                                    Image(
                                                        painter = painterResource(id = R.drawable.ic_unlock),
                                                        contentDescription = "Lock controls",
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = { showVolumeSlider = !showVolumeSlider },
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                    .testTag("player_volume_button")
                                            ) {
                                                Image(
                                                    painter = painterResource(
                                                        id = if (state.isMuted) R.drawable.ic_vol_mute else R.drawable.ic_volume_up
                                                    ),
                                                    contentDescription = "Volume",
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.align(Alignment.Center),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(if (state.isFullscreen) 10.dp else 14.dp)
                                        ) {
                                            if (state.isFullscreen) {
                                                IconButton(
                                                    onClick = { viewModel.seekBy(-10) },
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                        .testTag("player_rewind_button")
                                                ) {
                                                    Image(
                                                        painter = painterResource(id = R.drawable.exo_ic_rewind),
                                                        contentDescription = "Rewind 10 seconds",
                                                        modifier = Modifier.size(24.dp)
                                                    )
                                                }
                                            }

                                            val prevEp = stream.prevEpisodeNumber
                                            IconButton(
                                                onClick = {
                                                    if (prevEp != null) viewModel.loadEpisode(prevEp)
                                                },
                                                enabled = prevEp != null,
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                    .testTag("player_prev_ep_button")
                                            ) {
                                                Image(
                                                    painter = painterResource(id = R.drawable.exo_ic_skip_previous),
                                                    contentDescription = "Previous episode",
                                                    modifier = Modifier.size(22.dp),
                                                    colorFilter = ColorFilter.tint(
                                                        if (prevEp != null) Color.White else Color.White.copy(alpha = 0.35f)
                                                    )
                                                )
                                            }

                                            IconButton(
                                                onClick = viewModel::togglePlayPause,
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .focusRequester(playPauseFocusRequester)
                                                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.16f)
                                                    .testTag("player_play_pause_button")
                                            ) {
                                                Image(
                                                    painter = painterResource(
                                                        id = if (state.isPlaying) {
                                                            R.drawable.exo_ic_pause_circle_filled
                                                        } else {
                                                            R.drawable.exo_ic_play_circle_filled
                                                        }
                                                    ),
                                                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                                                    modifier = Modifier.size(34.dp)
                                                )
                                            }

                                            val nextEp = stream.nextEpisodeNumber
                                            IconButton(
                                                onClick = { if (nextEp != null) viewModel.loadEpisode(nextEp) },
                                                enabled = nextEp != null,
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                    .testTag("player_next_ep_button")
                                            ) {
                                                Image(
                                                    painter = painterResource(id = R.drawable.exo_ic_skip_next),
                                                    contentDescription = "Next episode",
                                                    modifier = Modifier.size(22.dp),
                                                    colorFilter = ColorFilter.tint(
                                                        if (nextEp != null) Color.White else Color.White.copy(alpha = 0.35f)
                                                    )
                                                )
                                            }

                                            if (state.isFullscreen) {
                                                IconButton(
                                                    onClick = { viewModel.seekBy(10) },
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                        .testTag("player_forward_button")
                                                ) {
                                                    Image(
                                                        painter = painterResource(id = R.drawable.exo_ic_forward),
                                                        contentDescription = "Forward 10 seconds",
                                                        modifier = Modifier.size(24.dp)
                                                    )
                                                }
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.align(Alignment.CenterEnd),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    val all = VideoAspectMode.entries
                                                    val next = all[(all.indexOf(state.aspectMode) + 1) % all.size]
                                                    viewModel.cycleAspectMode()
                                                    aspectFeedbackLabel = next.label
                                                    aspectFeedbackNonce++
                                                },
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                    .testTag("player_aspect_ratio_button")
                                            ) {
                                                Icon(
                                                    imageVector = AniLabIcons.AspectRatio,
                                                    contentDescription = "Cycle video aspect ratio",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(21.dp)
                                                )
                                            }

                                            if (!isTv) {
                                                IconButton(
                                                    onClick = viewModel::toggleFullscreen,
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .tvFocusGlow(shape = CircleShape, focusedScale = 1.15f)
                                                        .testTag("player_fullscreen_button")
                                                ) {
                                                    Image(
                                                        painter = painterResource(
                                                            id = if (state.isFullscreen) {
                                                                R.drawable.exo_ic_fullscreen_exit
                                                            } else {
                                                                R.drawable.exo_ic_fullscreen_enter
                                                            }
                                                        ),
                                                        contentDescription = "Toggle fullscreen",
                                                        modifier = Modifier.size(24.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val reduceAnimations = LocalReduceAnimations.current
                        // Smooth GPU-animated right-side drawers inside player stage
                        AnimatedContent(
                            targetState = activePanel,
                            transitionSpec = {
                                if (reduceAnimations) {
                                    androidx.compose.animation.EnterTransition.None togetherWith
                                        androidx.compose.animation.ExitTransition.None
                                } else if (targetState == PlayerOverlayPanel.NONE) {
                                    fadeIn(tween(80)) togetherWith
                                        (slideOutHorizontally(tween(150)) { it / 5 } + fadeOut(tween(130)))
                                } else {
                                    (slideInHorizontally(tween(200, easing = PlayerOvershootEasing)) { it / 5 } +
                                        fadeIn(tween(160))) togetherWith
                                        fadeOut(tween(110))
                                }
                            },
                            label = "player_side_panel"
                        ) { panel ->
                            when (panel) {
                                PlayerOverlayPanel.QUALITY_SETTINGS -> PlayerQualityDrawer(
                                    qualityOptions = state.availableQualityOptions,
                                    selectedQualityId = state.selectedQualityId,
                                    audioOptions = state.availableAudioOptions,
                                    servers = filterDisplayedServers(stream.servers, onlyReadyOrEmbed),
                                    selectedServer = state.selectedServer,
                                    onSelectQuality = viewModel::selectQualityOption,
                                    onSelectAudio = { audioOpt ->
                                        if (audioOpt.isServerTrack && audioOpt.serverAudioType != null) {
                                            viewModel.selectAudio(audioOpt.serverAudioType)
                                        } else {
                                            viewModel.selectEmbeddedAudioTrack(audioOpt.id)
                                        }
                                    },
                                    onSelectServer = viewModel::selectServer,
                                    onDismiss = { activePanel = PlayerOverlayPanel.NONE }
                                )
                                PlayerOverlayPanel.SUBTITLES -> PlayerSubtitleDrawer(
                                    subtitleOptions = state.availableSubtitleOptions,
                                    selectedSubtitleCode = state.selectedSubtitle?.code,
                                    selectedEmbeddedSubId = state.selectedEmbeddedSubId,
                                    audioOptions = state.availableAudioOptions,
                                    subtitleDelaySeconds = state.subtitleDelaySeconds,
                                    onSelectSubtitle = viewModel::selectSubtitleOption,
                                    onSelectAudio = { audioOpt ->
                                        if (audioOpt.isServerTrack && audioOpt.serverAudioType != null) {
                                            viewModel.selectAudio(audioOpt.serverAudioType)
                                        } else {
                                            viewModel.selectEmbeddedAudioTrack(audioOpt.id)
                                        }
                                    },
                                    onOpenSubtitleDelay = {
                                        viewModel.openSubtitleDelay()
                                        activePanel = PlayerOverlayPanel.SUB_SYNC
                                    },
                                    onDismiss = { activePanel = PlayerOverlayPanel.NONE },
                                    selectedSubtitleId = state.selectedSubtitleId
                                )
                                PlayerOverlayPanel.SPEED -> PlayerSpeedDrawer(
                                    currentSpeed = state.playbackSpeed,
                                    onSelectSpeed = viewModel::setPlaybackSpeed,
                                    onDismiss = { activePanel = PlayerOverlayPanel.NONE }
                                )
                                PlayerOverlayPanel.EPISODES -> PlayerEpisodesDrawer(
                                    stream = stream,
                                    currentEpisodeNumber = stream.episodeNumber,
                                    onSelectEpisode = viewModel::loadEpisode,
                                    onDismiss = { activePanel = PlayerOverlayPanel.NONE }
                                )
                                PlayerOverlayPanel.SUB_SYNC -> PlayerSubtitleDelayOverlay(
                                    pendingDelaySeconds = state.pendingSubtitleDelaySeconds,
                                    onAdjustDelay = viewModel::adjustPendingSubtitleDelay,
                                    onApply = {
                                        viewModel.applySubtitleDelay()
                                        activePanel = PlayerOverlayPanel.NONE
                                    },
                                    onDismiss = { activePanel = PlayerOverlayPanel.NONE }
                                )
                                PlayerOverlayPanel.NONE -> Unit
                            }
                        }
                    }

                    // Portrait Body Below Video (isolated from playback progress / buffering / controls recompositions)
                    if (!state.isFullscreen) {
                        if (showCommentsPanel) {
                            val currentAnimeCard = remember(
                                stream.animeId,
                                stream.animeTitle,
                                stream.posterKey,
                                stream.episodeNumber
                            ) {
                                SharedAnimeCard(
                                    id = stream.animeId,
                                    title = stream.animeTitle,
                                    posterUrl = PosterResolver.peekHomeCardPoster(stream.animeId) ?: stream.posterKey,
                                    type = "Anime",
                                    episodeTag = "Ep ${stream.episodeNumber}"
                                )
                            }
                            PlayerCommentsOverlay(
                                comments = state.comments,
                                likedCommentIds = state.likedCommentIds,
                                likedReplyIds = state.likedReplyIds,
                                ownCommentIds = state.ownCommentIds,
                                ownReplyIds = state.ownReplyIds,
                                commentsExtras = state.commentsExtras,
                                currentAnimeCard = currentAnimeCard,
                                onClose = { showCommentsPanel = false },
                                onSelectMode = viewModel::switchCommentMode,
                                onSendComment = viewModel::addComment,
                                onSendLiveMessage = viewModel::sendLiveMessage,
                                onLikeComment = viewModel::toggleCommentLike,
                                onLikeReply = viewModel::toggleReplyLike,
                                onDeleteComment = viewModel::deleteComment,
                                onDeleteReply = viewModel::deleteReply,
                                onReportComment = viewModel::reportComment,
                                onToggleLiveLike = viewModel::toggleLiveLike,
                                onDeleteLiveMessage = viewModel::deleteLiveMessage,
                                onLoadGifs = viewModel::loadGifs,
                                onClearError = viewModel::clearCommentError,
                                onAnimeCardClick = onAnimeCardClick,
                                onSaveDisplayName = { name, onSaved -> viewModel.saveCommentDisplayName(name, onSaved) },
                                onInputFocusChanged = { isCommentInputFocused = it },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            val onOpenComments = remember(viewModel) {
                                {
                                    viewModel.onCommentsPanelOpened()
                                    showCommentsPanel = true
                                }
                            }
                            PlayerPortraitBody(
                                stream = stream,
                                selectedAudio = state.selectedAudio,
                                hasDub = hasDub,
                                slot1Servers = slot1Servers,
                                slot2Servers = slot2Servers,
                                slot1Server = slot1Server,
                                slot2Server = slot2Server,
                                selectedServerId = state.selectedServer?.id,
                                activeServerSlotIndex = state.activeServerSlotIndex,
                                commentsCount = state.comments.size,
                                firstComment = firstComment,
                                onSelectAudio = viewModel::selectAudio,
                                onSelectServerSlot1 = viewModel::selectServerSlot1,
                                onSelectServerSlot2 = viewModel::selectServerSlot2,
                                onAssignServerToSlot1 = viewModel::assignServerToSlot1,
                                onAssignServerToSlot2 = viewModel::assignServerToSlot2,
                                onSelectEpisode = viewModel::loadEpisode,
                                onOpenComments = onOpenComments,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerSubtitleOverlay(
    selectedSub: SubtitleTrack?,
    activeSubUrl: String,
    externalSubLoadFailed: Boolean,
    vttCueFlow: StateFlow<String>,
    embeddedCueFlow: StateFlow<String>,
    playerErrorMessage: String?,
    subPrefs: UserPreferences,
    subtitleDelaySeconds: Float,
    stageHeightDp: Float,
    controlsVisible: Boolean,
    controlsLocked: Boolean,
    modifier: Modifier = Modifier
) {
    val vttCueText by vttCueFlow.collectAsStateWithLifecycle()
    val embeddedCueText by embeddedCueFlow.collectAsStateWithLifecycle()

    val activeCue = when {
        selectedSub == null || selectedSub.code == "OFF" -> null
        vttCueText.isNotBlank() -> vttCueText
        embeddedCueText.isNotBlank() -> embeddedCueText
        playerErrorMessage != null -> selectedSub.sampleCue
        else -> null
    }
    if (!activeCue.isNullOrBlank()) {
        val subColor = subtitleColorForIndex(subPrefs.subtitleColorIndex)
        val (subFamily, subWeight) = subtitleFontForIndex(subPrefs.subtitleStyleIndex)
        val scaledSp = (subPrefs.subtitleSizeSp * 0.65f).coerceIn(10f, 30f)
        val computedLineHeightSp = (scaledSp * 1.42f).sp
        val posFraction = (subPrefs.subtitleBottomDp / 428f).coerceIn(0f, 1f)
        val configuredBottom = 6f + (stageHeightDp - 44f).coerceAtLeast(40f) * posFraction
        val effectiveBottom = if (controlsVisible && !controlsLocked) {
            maxOf(configuredBottom, 74f)
        } else {
            configuredBottom
        }
        val delayLabel = if (subtitleDelaySeconds != 0f && vttCueText.isBlank()) {
            " [${if (subtitleDelaySeconds > 0f) "+" else ""}${"%.1f".format(subtitleDelaySeconds)}s]"
        } else {
            ""
        }
        Box(
            modifier = modifier
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = effectiveBottom.dp
                )
                .clip(PlayerSubtitleBoxShape)
                .background(
                    Color.Black.copy(
                        alpha = (subPrefs.subtitleBgOpacity / 255f).coerceIn(0f, 1f)
                    )
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "$activeCue$delayLabel",
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = scaledSp.sp,
                    lineHeight = computedLineHeightSp,
                    fontFamily = subFamily,
                    fontWeight = subWeight,
                    shadow = if (subPrefs.subtitleShadowRadius > 0f) {
                        Shadow(
                            color = Color.Black,
                            blurRadius = subPrefs.subtitleShadowRadius
                        )
                    } else {
                        null
                    }
                ),
                color = subColor,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@kotlin.OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerPortraitBody(
    stream: EpisodeStreamResponse,
    selectedAudio: AudioType,
    hasDub: Boolean,
    slot1Servers: List<StreamServer>,
    slot2Servers: List<StreamServer>,
    slot1Server: StreamServer?,
    slot2Server: StreamServer?,
    selectedServerId: String?,
    activeServerSlotIndex: Int,
    commentsCount: Int,
    firstComment: AnimeComment?,
    onSelectAudio: (AudioType) -> Unit,
    onSelectServerSlot1: () -> Unit,
    onSelectServerSlot2: () -> Unit,
    onAssignServerToSlot1: (StreamServer) -> Unit,
    onAssignServerToSlot2: (StreamServer) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onOpenComments: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val portraitListState = rememberLazyListState()
    var episodeFilter by remember { mutableStateOf("") }
    var selectedChunkIndex by remember { mutableIntStateOf(0) }
    var chunkMenuExpanded by remember { mutableStateOf(false) }
    var slot1MenuExpanded by remember { mutableStateOf(false) }
    var slot2MenuExpanded by remember { mutableStateOf(false) }

    val isOfflineDownloadedView = remember(stream.episodeNumber, stream.downloadedEpisodeNumbers) {
        stream.downloadedEpisodeNumbers.isNotEmpty() && !NetworkUtils.isOnline(context)
    }
    val chunkSize = 100
    val chunkRanges = remember(stream.totalAvailableEpisodes, isOfflineDownloadedView) {
        if (isOfflineDownloadedView) {
            emptyList()
        } else {
            val total = stream.totalAvailableEpisodes.coerceAtLeast(1)
            val count = (total + chunkSize - 1) / chunkSize
            List(count) { idx ->
                val start = idx * chunkSize + 1
                val end = ((idx + 1) * chunkSize).coerceAtMost(total)
                start to end
            }
        }
    }

    LaunchedEffect(stream.episodeNumber, chunkRanges.size) {
        if (chunkRanges.isNotEmpty()) {
            selectedChunkIndex = ((stream.episodeNumber - 1) / chunkSize)
                .coerceIn(0, chunkRanges.lastIndex)
        }
    }

    val safeChunkIdx = selectedChunkIndex.coerceIn(0, (chunkRanges.size - 1).coerceAtLeast(0))
    val activeRange = chunkRanges.getOrNull(safeChunkIdx) ?: (1 to stream.totalAvailableEpisodes)

    val filteredEpRows = remember(
        stream.totalAvailableEpisodes,
        stream.downloadedEpisodeNumbers,
        isOfflineDownloadedView,
        episodeFilter,
        activeRange
    ) {
        val clean = episodeFilter.trim()
        val numbers = if (isOfflineDownloadedView) {
            val downloaded = stream.downloadedEpisodeNumbers.sorted()
            if (clean.isEmpty()) downloaded
            else downloaded.filter { it.toString().contains(clean) }
        } else if (clean.isEmpty()) {
            (activeRange.first..activeRange.second).toList()
        } else {
            (1..stream.totalAvailableEpisodes)
                .asSequence()
                .filter { it.toString().contains(clean) }
                .take(150)
                .toList()
        }
        numbers.chunked(5)
    }

    val downloadedSet = remember(stream.downloadedEpisodeNumbers) { stream.downloadedEpisodeNumbers }
    val fillerSet = remember(stream.fillerEpisodes) { stream.fillerEpisodes }

    TrackLazyListScrollPerformance(
        state = portraitListState,
        screenTag = DiagnosticScreen.WATCHING_EPISODE.tag,
        screenFile = DiagnosticScreen.WATCHING_EPISODE.fileName
    )

    Column(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            state = portraitListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(AniLabSurface),
            contentPadding = PaddingValues(bottom = 18.dp)
        ) {
            // #1F222A 46dp centered bar: "You are watching Episode X"
            item(key = "anime_watching_bar", contentType = "watching_bar") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .background(AniLabCard)
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                                append("You are watching ")
                            }
                            withStyle(SpanStyle(color = AniLabRed, fontWeight = FontWeight.Bold)) {
                                append("Episode ${stream.episodeNumber}")
                            }
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // #tabLayoutDub (38dp height, bg_tab_indicator bottom line + 3dp #D9232E indicator)
            // Only show Sub/Dub section when Dub is available for this episode or server.
            if (hasDub) {
                item(key = "sub_dub_tabs", contentType = "sub_dub_tabs") {
                    Spacer(modifier = Modifier.height(14.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                        ) {
                            AudioType.entries.forEach { audio ->
                                val selected = selectedAudio == audio
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clickable {
                                            onSelectAudio(audio)
                                        }
                                        .testTag("player_audio_${audio.label.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = audio.label,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) AniLabRed else AniLabTextMuted
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .height(if (selected) 3.dp else 2.dp)
                                            .background(if (selected) AniLabRed else AniLabBorder)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Generic Server S1 / Server S2 chips split 50/50 across all active servers for current audio.
            item(key = "server_chips", contentType = "server_chips") {
                val hasMoreS1 = slot1Servers.size > 1
                val hasMoreS2 = slot2Servers.size > 1
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                        .testTag("player_server_chips"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val s1Available = slot1Server != null || slot1Servers.isNotEmpty()
                    val s1Selected = s1Available && activeServerSlotIndex == 1
                    Box {
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .height(38.dp)
                                .clip(PlayerChipPillShape)
                                .background(if (s1Selected) AniLabRed else AniLabChipInactive)
                                .then(
                                    if (s1Selected) Modifier
                                    else Modifier.border(1.dp, AniLabBorder, PlayerChipPillShape)
                                )
                                .clickable(enabled = s1Available) {
                                    if (!s1Selected && slot1Server != null) {
                                        onSelectServerSlot1()
                                    } else if (hasMoreS1 || (slot1Server == null && slot1Servers.isNotEmpty())) {
                                        slot1MenuExpanded = true
                                    }
                                }
                                .padding(
                                    start = 20.dp,
                                    end = if (hasMoreS1) 12.dp else 20.dp
                                )
                                .testTag("player_server_chip_s1"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Server S1",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    s1Selected -> Color.White
                                    s1Available -> Color(0xFF9E9E9E)
                                    else -> Color(0xFF6B7280)
                                }
                            )
                            if (hasMoreS1) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = AniLabIcons.KeyboardArrowDown,
                                    contentDescription = "Choose Server S1 source",
                                    tint = if (s1Selected) Color.White else Color(0xFF9E9E9E),
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { slot1MenuExpanded = true }
                                        .testTag("player_server_s1_dropdown_arrow")
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = slot1MenuExpanded && slot1Servers.isNotEmpty(),
                            onDismissRequest = { slot1MenuExpanded = false },
                            containerColor = AniLabDialog,
                            modifier = Modifier.heightIn(max = 360.dp)
                        ) {
                            slot1Servers.forEach { srv ->
                                val isCurrentSlot1 = activeServerSlotIndex == 1 && srv.id == selectedServerId
                                val kindTag = when {
                                    srv.kind.equals("embed", true) || srv.kind.equals("iframe", true) -> "Embed"
                                    !srv.kind.equals("ondemand", true) && srv.url.isNotBlank() -> "Ready"
                                    else -> ""
                                }
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = srv.name,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isCurrentSlot1) AniLabRed else Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (kindTag.isNotEmpty()) {
                                                Text(
                                                    text = kindTag,
                                                    fontSize = 10.sp,
                                                    color = AniLabTextMuted
                                                )
                                            }
                                            if (isCurrentSlot1) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = AniLabRed,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        onAssignServerToSlot1(srv)
                                        slot1MenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    val s2Available = slot2Server != null || slot2Servers.isNotEmpty()
                    val s2Selected = s2Available && activeServerSlotIndex == 2
                    Box {
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .height(38.dp)
                                .clip(PlayerChipPillShape)
                                .background(if (s2Selected) AniLabRed else AniLabChipInactive)
                                .then(
                                    if (s2Selected) Modifier
                                    else Modifier.border(1.dp, AniLabBorder, PlayerChipPillShape)
                                )
                                .clickable(enabled = s2Available) {
                                    if (!s2Selected && slot2Server != null) {
                                        onSelectServerSlot2()
                                    } else if (hasMoreS2 || (slot2Server == null && slot2Servers.isNotEmpty())) {
                                        slot2MenuExpanded = true
                                    }
                                }
                                .padding(
                                    start = 20.dp,
                                    end = if (hasMoreS2) 12.dp else 20.dp
                                )
                                .testTag("player_server_chip_s2"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Server S2",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    s2Selected -> Color.White
                                    s2Available -> Color(0xFF9E9E9E)
                                    else -> Color(0xFF6B7280)
                                }
                            )
                            if (hasMoreS2) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = AniLabIcons.KeyboardArrowDown,
                                    contentDescription = "Choose Server S2 source",
                                    tint = if (s2Selected) Color.White else Color(0xFF9E9E9E),
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { slot2MenuExpanded = true }
                                        .testTag("player_server_s2_dropdown_arrow")
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = slot2MenuExpanded && slot2Servers.isNotEmpty(),
                            onDismissRequest = { slot2MenuExpanded = false },
                            containerColor = AniLabDialog,
                            modifier = Modifier.heightIn(max = 360.dp)
                        ) {
                            slot2Servers.forEach { srv ->
                                val isCurrentSlot2 = activeServerSlotIndex == 2 && srv.id == selectedServerId
                                val kindTag = when {
                                    srv.kind.equals("embed", true) || srv.kind.equals("iframe", true) -> "Embed"
                                    !srv.kind.equals("ondemand", true) && srv.url.isNotBlank() -> "Ready"
                                    else -> ""
                                }
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = srv.name,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isCurrentSlot2) AniLabRed else Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (kindTag.isNotEmpty()) {
                                                Text(
                                                    text = kindTag,
                                                    fontSize = 10.sp,
                                                    color = AniLabTextMuted
                                                )
                                            }
                                            if (isCurrentSlot2) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = AniLabRed,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        onAssignServerToSlot2(srv)
                                        slot2MenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                }
            }

            // List of episodes + FreakSpinner red dropdown (EPS: 1-100) + "Number of Ep" bg_search
            item(key = "episode_header_search", contentType = "episode_header") {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "List of episodes",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(PlayerEpisodeCellShape)
                                    .clickable {
                                        if (chunkRanges.isNotEmpty()) chunkMenuExpanded = true
                                    }
                                    .padding(vertical = 4.dp)
                                    .testTag("player_episode_range_spinner"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_list_episode),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    colorFilter = ColorFilter.tint(Color.White)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "EPS: ${activeRange.first}-${activeRange.second}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AniLabRed
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Image(
                                    painter = painterResource(id = R.drawable.ic_arrow_down),
                                    contentDescription = "Select episode range",
                                    modifier = Modifier.size(12.dp),
                                    colorFilter = ColorFilter.tint(AniLabRed)
                                )
                            }
                            DropdownMenu(
                                expanded = chunkMenuExpanded,
                                onDismissRequest = { chunkMenuExpanded = false },
                                containerColor = AniLabDialog,
                                modifier = Modifier.heightIn(max = 320.dp)
                            ) {
                                chunkRanges.forEachIndexed { idx, pair ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "${pair.first} - ${pair.second}",
                                                fontSize = 15.sp,
                                                color = if (idx == safeChunkIdx) AniLabRed else Color.White,
                                                fontWeight = FontWeight.Bold
                                            )
                                        },
                                        onClick = {
                                            selectedChunkIndex = idx
                                            chunkMenuExpanded = false
                                            coroutineScope.launch {
                                                portraitListState.animateScrollToItem(3)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Exact bg_search (#181A20 + 1dp #616161 border, 12dp radius, ic_search on left)
                    Row(
                        modifier = Modifier
                            .width(164.dp)
                            .height(44.dp)
                            .clip(PlayerSearchBoxShape)
                            .background(AniLabSurface)
                            .border(1.dp, AniLabBorder, PlayerSearchBoxShape)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_search),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            colorFilter = ColorFilter.tint(AniLabTextMuted)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (episodeFilter.isEmpty()) {
                                Text(
                                    text = "Number of Ep",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = AniLabTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = episodeFilter,
                                onValueChange = { episodeFilter = it },
                                singleLine = true,
                                cursorBrush = SolidColor(AniLabRed),
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    color = Color.White,
                                    fontSize = 14.sp
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("player_episode_search")
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // 5-column compact numbered episode grid (height 38dp, bold 17sp text, virtualized)
            itemsIndexed(
                items = filteredEpRows,
                key = { index, row -> "ep_row_${row.first()}_$index" },
                contentType = { _, _ -> "ep_row" }
            ) { _, rowNums ->
                val selectedEpInRow = if (stream.episodeNumber in rowNums.first()..rowNums.last()) {
                    stream.episodeNumber
                } else {
                    -1
                }
                PlayerEpisodeRow(
                    rowNums = rowNums,
                    selectedEpInRow = selectedEpInRow,
                    fillerEpisodes = fillerSet,
                    downloadedEpisodes = downloadedSet,
                    onSelectEpisode = onSelectEpisode
                )
            }
        }

        // Exact pinned bottom Comment preview bar (activity_player.xml #layoutComment)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(AniLabCard)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Surface(
                color = AniLabDialog,
                shape = PlayerSearchBoxShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenComments)
                    .testTag("player_comment_preview")
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Live Chat & Comments ($commentsCount)",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CommentAvatarBadge(
                            avatarUrl = firstComment?.avatarUrl,
                            initials = firstComment?.avatarInitials ?: "AL",
                            size = 24.dp,
                            fontSizeSp = 9,
                            contentDescription = firstComment?.author ?: "Live chat"
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = firstComment?.content ?: "Tap to join global live chat or post comments.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlayerEpisodeRow(
    rowNums: List<Int>,
    selectedEpInRow: Int,
    fillerEpisodes: Set<Int>,
    downloadedEpisodes: Set<Int>,
    onSelectEpisode: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rowNums.forEach { epNum ->
            PlayerEpisodeCell(
                epNum = epNum,
                isCurrent = epNum == selectedEpInRow,
                isFiller = epNum in fillerEpisodes,
                isSavedOffline = epNum in downloadedEpisodes,
                onSelectEpisode = onSelectEpisode,
                modifier = Modifier.weight(1f)
            )
        }
        repeat(5 - rowNums.size) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun PlayerEpisodeCell(
    epNum: Int,
    isCurrent: Boolean,
    isFiller: Boolean,
    isSavedOffline: Boolean,
    onSelectEpisode: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val epColor = when {
        isCurrent -> AniLabRed
        isFiller -> AniLabFiller
        else -> AniLabChipInactive
    }
    Box(
        modifier = modifier
            .height(38.dp)
            .background(epColor, PlayerEpisodeCellShape)
            .then(
                if (isSavedOffline && !isCurrent) {
                    Modifier.border(1.dp, PlayerSavedGreen, PlayerEpisodeCellShape)
                } else {
                    Modifier
                }
            )
            .clickable { onSelectEpisode(epNum) }
            .testTag("player_ep_$epNum"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "$epNum",
            style = PlayerEpisodeCellTextStyle
        )
        if (isSavedOffline) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .size(5.dp)
                    .background(PlayerSavedGreen, CircleShape)
            )
        }
    }
}

@Composable
private fun PlayerSkipButton(
    positionFlow: StateFlow<Int>,
    durationSeconds: Int,
    introStartSeconds: Int?,
    introEndSeconds: Int?,
    outroStartSeconds: Int?,
    outroEndSeconds: Int?,
    onSkipIntro: () -> Unit,
    onSkipOutro: () -> Unit,
    allowAutoFocus: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isTv = LocalIsTv.current
    val positionSeconds by positionFlow.collectAsStateWithLifecycle()
    val safeDuration = durationSeconds.coerceAtLeast(1)

    val safeIntroRange = if (introStartSeconds != null && introEndSeconds != null && introEndSeconds > introStartSeconds) {
        val s = introStartSeconds.coerceIn(0, safeDuration)
        val e = introEndSeconds.coerceIn(s, safeDuration)
        if (e > s) s..e else null
    } else {
        null
    }

    val isIntro = safeIntroRange != null && positionSeconds in safeIntroRange

    val safeOutroRange = if (outroStartSeconds != null && outroEndSeconds != null && outroEndSeconds > outroStartSeconds) {
        val s = outroStartSeconds.coerceIn(0, safeDuration)
        val e = outroEndSeconds.coerceIn(s, safeDuration)
        val isBeforeIntro = safeIntroRange != null && (s < safeIntroRange.last || e <= safeIntroRange.first)
        if (e > s && !isBeforeIntro) s..e else null
    } else {
        null
    }

    val isOutro = !isIntro && safeOutroRange != null && positionSeconds in safeOutroRange
    val skipFocusRequester = remember { FocusRequester() }
    val showSkip = isIntro || isOutro
    LaunchedEffect(showSkip, isIntro, allowAutoFocus) {
        if (showSkip && allowAutoFocus && isTv) {
            delay(80L)
            runCatching { skipFocusRequester.requestFocus() }
        }
    }

    if (showSkip) {
        Button(
            onClick = { if (isIntro) onSkipIntro() else onSkipOutro() },
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = Color.Black
            ),
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
            modifier = modifier
                .height(if (isTv) 38.dp else 34.dp)
                .then(if (isTv) Modifier.focusRequester(skipFocusRequester) else Modifier)
                .tvFocusGlow(shape = RoundedCornerShape(6.dp), glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.5.dp)
                .testTag(if (isIntro) "player_skip_intro_button" else "player_skip_outro_button")
        ) {
            Text(
                text = if (isIntro) "Skip intro" else "Skip outro",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color.Black
            )
        }
    }
}

@Composable
private fun PlayerSeekBarSection(
    positionFlow: StateFlow<Int>,
    durationSeconds: Int,
    introStartSeconds: Int?,
    introEndSeconds: Int?,
    outroStartSeconds: Int?,
    outroEndSeconds: Int?,
    onSeekTo: (Int) -> Unit
) {
    val isTv = LocalIsTv.current
    val positionSeconds by positionFlow.collectAsStateWithLifecycle()
    val safeDuration = durationSeconds.coerceAtLeast(1)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var isSeekFocused by remember { mutableStateOf(false) }

    val displayFraction = if (isDragging) {
        dragFraction
    } else {
        (positionSeconds.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }
    val displayPosSeconds = if (isDragging) {
        (dragFraction * safeDuration).toInt()
    } else {
        positionSeconds
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = PosterResolver.formatTimeSeconds(displayPosSeconds),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Text(
                text = PosterResolver.formatTimeSeconds(safeDuration),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isTv) 36.dp else 26.dp)
                .tvFocusGlow(shape = RoundedCornerShape(10.dp), glowColor = AniLabRed, focusedScale = 1.015f, borderWidth = 2.5.dp)
                .onFocusChanged { isSeekFocused = it.isFocused || it.hasFocus }
                .then(
                    if (isTv) {
                        Modifier
                            .focusable()
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.DirectionLeft, Key.MediaRewind -> {
                                        onSeekTo((positionSeconds - 10).coerceIn(0, safeDuration))
                                        true
                                    }
                                    Key.DirectionRight, Key.MediaFastForward -> {
                                        onSeekTo((positionSeconds + 10).coerceIn(0, safeDuration))
                                        true
                                    }
                                    else -> false
                                }
                            }
                    } else {
                        Modifier
                    }
                )
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        val fraction = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        onSeekTo((fraction * safeDuration).toInt())
                    }
                }
                .pointerInput(safeDuration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dragFraction = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            onSeekTo((dragFraction * safeDuration).toInt())
                            isDragging = false
                        },
                        onDragCancel = {
                            isDragging = false
                        }
                    )
                }
                .padding(horizontal = if (isTv) 6.dp else 0.dp)
                .testTag("player_seek_bar"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackHeight = (if (isSeekFocused || isDragging) 5.dp else 3.5.dp).toPx()
                val markerHeight = 6.5.dp.toPx()
                val centerY = size.height / 2f
                val w = size.width

                // 1. Background unplayed track
                drawRoundRect(
                    color = Color(0x55FFFFFF),
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(w, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )

                // 2. Played red progress fill UNDERNEATH the white intro/outro markers
                val thumbX = (w * displayFraction).coerceIn(0f, w)
                if (thumbX > 0f) {
                    drawRoundRect(
                        color = AniLabRed,
                        topLeft = Offset(0f, centerY - trackHeight / 2f),
                        size = Size(thumbX, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                    )
                }

                // 3. Skip Intro white bar marker ABOVE the red progress bar (when present)
                if (introStartSeconds != null && introEndSeconds != null && introEndSeconds > introStartSeconds) {
                    val introStartFrac = (introStartSeconds.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    val introEndFrac = (introEndSeconds.toFloat() / safeDuration.toFloat()).coerceIn(introStartFrac, 1f)
                    val introStartX = w * introStartFrac
                    val introEndX = w * introEndFrac
                    if (introEndX > introStartX) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(introStartX, centerY - markerHeight / 2f),
                            size = Size((introEndX - introStartX).coerceAtLeast(10f), markerHeight),
                            cornerRadius = CornerRadius(markerHeight / 2f, markerHeight / 2f)
                        )
                    }
                }

                // 4. Skip Outro white bar marker ABOVE the red progress bar (when present)
                if (outroStartSeconds != null && outroEndSeconds != null && outroEndSeconds > outroStartSeconds) {
                    val outroStartFrac = (outroStartSeconds.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    val outroEndFrac = (outroEndSeconds.toFloat() / safeDuration.toFloat()).coerceIn(outroStartFrac, 1f)
                    val outroStartX = w * outroStartFrac
                    val outroEndX = w * outroEndFrac
                    if (outroEndX > outroStartX) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(outroStartX, centerY - markerHeight / 2f),
                            size = Size((outroEndX - outroStartX).coerceAtLeast(10f), markerHeight),
                            cornerRadius = CornerRadius(markerHeight / 2f, markerHeight / 2f)
                        )
                    }
                }

                // 5. White circular scrubber thumb on very top (+ glowing halo when focused/dragging)
                if (isSeekFocused || isDragging) {
                    drawCircle(
                        color = AniLabRed.copy(alpha = 0.45f),
                        radius = 12.dp.toPx(),
                        center = Offset(thumbX, centerY)
                    )
                }
                drawCircle(
                    color = Color.White,
                    radius = (if (isSeekFocused || isDragging) 8.dp else 6.dp).toPx(),
                    center = Offset(thumbX, centerY)
                )
            }
        }
    }
}

internal fun subtitleColorForIndex(index: Int): Color = when (index) {
    1 -> Color(0xFFFFFF00) // Yellow
    2 -> Color(0xFF00FF00) // Green
    3 -> Color(0xFF00FFFF) // Cyan
    4 -> Color(0xFF0000FF) // Blue
    5 -> Color(0xFFFF00FF) // Magenta
    6 -> Color(0xFFFF0000) // Red
    7 -> Color(0xFF000000) // Black
    else -> Color.White
}

internal fun subtitleFontForIndex(index: Int): Pair<FontFamily, FontWeight> = when (index) {
    1 -> FontFamily.Default to FontWeight.Bold
    2 -> FontFamily.SansSerif to FontWeight.Normal
    3 -> FontFamily.Serif to FontWeight.Normal
    4 -> FontFamily.Monospace to FontWeight.Normal
    else -> FontFamily.Default to FontWeight.Normal
}

private fun hasActiveInternet(context: Context): Boolean {
    return runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PlayerEmbedWebView(
    embedUrl: String,
    headers: Map<String, String>,
    isFullscreen: Boolean,
    onRequestFullscreen: (Boolean) -> Unit,
    onUserInteraction: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val latestOnRequestFullscreen by rememberUpdatedState(onRequestFullscreen)
    val latestOnUserInteraction by rememberUpdatedState(onUserInteraction)
    val cleanUrl = remember(embedUrl) { embedUrl.trim() }
    val allowedHost = remember(cleanUrl) { runCatching { Uri.parse(cleanUrl).host.orEmpty() }.getOrDefault("") }
    val refererHeader = remember(cleanUrl, headers) {
        headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value ?: cleanUrl
    }
    val embedHeaders = remember(cleanUrl, headers, refererHeader) {
        com.example.data.player.mediaRequestHeaders(
            referer = refererHeader,
            userAgent = PlayerMediaCache.STREAM_USER_AGENT,
            extraHeaders = headers
        )
    }
    val needsIframeWrapper = remember(cleanUrl, refererHeader) {
        val lower = cleanUrl.lowercase(Locale.ENGLISH)
        val refLower = refererHeader.lowercase(Locale.ENGLISH)
        lower.contains("abyssplayer") || (lower.contains("ok.ru") && refLower.contains("allanime"))
    }
    val iframeHtml = remember(cleanUrl) {
        val escaped = cleanUrl.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
        """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no"><style>html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}iframe{border:0;width:100%;height:100%;display:block;}</style></head><body><iframe src="$escaped" allowfullscreen allow="autoplay; fullscreen; encrypted-media; picture-in-picture" referrerpolicy="no-referrer-when-downgrade"></iframe></body></html>"""
    }
    val loadKey = remember(cleanUrl, needsIframeWrapper) { "${if (needsIframeWrapper) "iframe:" else "url:"}$cleanUrl" }

    var errorLabel by remember(cleanUrl) {
        mutableStateOf(if (!hasActiveInternet(context)) "No Internet Connection" else null)
    }

    val webViewHolder = remember { arrayOfNulls<WebView>(1) }
    val customViewHolder = remember { arrayOfNulls<View>(1) }
    val customCallbackHolder = remember { arrayOfNulls<WebChromeClient.CustomViewCallback>(1) }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val root = object : FrameLayout(ctx) {
                    override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean {
                        if (ev?.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                            latestOnUserInteraction()
                        }
                        return super.dispatchTouchEvent(ev)
                    }
                }.apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
                val fullscreenContainer = FrameLayout(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    visibility = View.GONE
                }
                val webView = runCatching {
                    WebView(ctx).apply {
                        tag = ""
                        setBackgroundColor(android.graphics.Color.BLACK)
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        setInitialScale(0)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            allowFileAccess = false
                            allowContentAccess = false
                            textZoom = 100
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            userAgentString = PlayerMediaCache.STREAM_USER_AGENT
                        }
                        runCatching {
                            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                if (view == null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                if (customViewHolder[0] != null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                customViewHolder[0] = view
                                customCallbackHolder[0] = callback
                                fullscreenContainer.removeAllViews()
                                fullscreenContainer.addView(
                                    view,
                                    FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                )
                                fullscreenContainer.visibility = View.VISIBLE
                                visibility = View.GONE
                                latestOnRequestFullscreen(true)
                            }

                            override fun onHideCustomView() {
                                val existing = customViewHolder[0]
                                if (existing != null) {
                                    fullscreenContainer.removeView(existing)
                                    fullscreenContainer.visibility = View.GONE
                                    customViewHolder[0] = null
                                }
                                visibility = View.VISIBLE
                                val cb = customCallbackHolder[0]
                                customCallbackHolder[0] = null
                                runCatching { cb?.onCustomViewHidden() }
                                latestOnRequestFullscreen(false)
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (url.isNullOrBlank() || url == "about:blank") return
                                val cssJs = """
                                    (function(){
                                      try {
                                        var s = document.getElementById('__anilab_embed_fix') || document.createElement('style');
                                        s.id = '__anilab_embed_fix';
                                        s.textContent = 'html,body{margin:0!important;padding:0!important;background:#000!important;overflow:hidden!important;width:100%!important;height:100%!important;}video,iframe{width:100%!important;height:100%!important;max-width:100%!important;max-height:100%!important;object-fit:contain!important;transform:none!important;}';
                                        (document.head || document.documentElement).appendChild(s);
                                        document.querySelectorAll('video').forEach(function(v){
                                          v.setAttribute('playsinline','');
                                          v.setAttribute('webkit-playsinline','');
                                        });
                                      } catch(e){}
                                    })();
                                """.trimIndent()
                                view?.evaluateJavascript(cssJs, null)
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true) {
                                    errorLabel = if (!hasActiveInternet(ctx)) {
                                        "No Internet Connection"
                                    } else {
                                        "Embed Stream Unavailable"
                                    }
                                    view?.loadUrl("about:blank")
                                }
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                super.onReceivedHttpError(view, request, errorResponse)
                                val code = errorResponse?.statusCode ?: 0
                                if (request?.isForMainFrame == true && code >= 400) {
                                    errorLabel = "Embed Stream Unavailable"
                                    view?.loadUrl("about:blank")
                                }
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val reqUrl = request?.url ?: return true
                                val scheme = reqUrl.scheme?.lowercase(Locale.ENGLISH)
                                if (scheme != "http" && scheme != "https") {
                                    return true
                                }
                                val host = reqUrl.host.orEmpty()
                                val isSameOrSub = allowedHost.isNotBlank() &&
                                    (host.equals(allowedHost, ignoreCase = true) ||
                                        host.endsWith(".$allowedHost", ignoreCase = true))
                                val looksLikeVideoEmbed = host.contains("vid", true) ||
                                    host.contains("mega", true) ||
                                    host.contains("miruro", true) ||
                                    host.contains("settlar", true) ||
                                    host.contains("stream", true) ||
                                    host.contains("kwik", true) ||
                                    host.contains("flixcloud", true) ||
                                    host.contains("hianime", true) ||
                                    host.contains("anikai", true) ||
                                    host.contains("anime", true) ||
                                    host.contains("gogo", true) ||
                                    host.contains("dood", true) ||
                                    host.contains("voe", true) ||
                                    host.contains("filemoon", true) ||
                                    host.contains("mp4upload", true) ||
                                    host.contains("ok.ru", true) ||
                                    host.contains("vibe", true) ||
                                    host.contains("krussdomi", true) ||
                                    host.contains("baba", true) ||
                                    host.contains("hadfree", true) ||
                                    host.contains("codedew", true) ||
                                    host.contains("abyss", true) ||
                                    host.contains("cloud", true) ||
                                    host.contains("embed", true) ||
                                    host.contains("play", true) ||
                                    host.contains("bunny", true) ||
                                    host.contains("kiwi", true) ||
                                    host.contains("pewe", true) ||
                                    host.contains("bonk", true) ||
                                    host.contains("telli", true) ||
                                    host.contains("rabbit", true) ||
                                    host.contains("rapid", true) ||
                                    host.contains("rpm", true) ||
                                    host.contains("luluvdo", true) ||
                                    host.contains("mixdrop", true) ||
                                    host.contains("vk", true) ||
                                    host.contains("dailymotion", true)
                                return !(isSameOrSub || looksLikeVideoEmbed || request.isForMainFrame.not())
                            }
                        }
                        if (!hasActiveInternet(ctx)) {
                            tag = "offline"
                            loadUrl("about:blank")
                        } else if (needsIframeWrapper) {
                            tag = loadKey
                            loadDataWithBaseURL(refererHeader, iframeHtml, "text/html", "UTF-8", null)
                        } else {
                            tag = loadKey
                            loadUrl(cleanUrl, embedHeaders)
                        }
                    }
                }.onFailure {
                    errorLabel = "Embed player unavailable on this device"
                }.getOrNull()

                webViewHolder[0] = webView
                if (webView != null) {
                    root.addView(
                        webView,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                }
                root.addView(
                    fullscreenContainer,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                root
            },
            update = { root ->
                if (!isFullscreen && customViewHolder[0] != null) {
                    val existing = customViewHolder[0]
                    val fsContainer = root.getChildAt(root.childCount - 1) as? FrameLayout
                    if (existing != null) {
                        fsContainer?.removeView(existing)
                    }
                    fsContainer?.visibility = View.GONE
                    customViewHolder[0] = null
                    webViewHolder[0]?.visibility = View.VISIBLE
                    val cb = customCallbackHolder[0]
                    customCallbackHolder[0] = null
                    runCatching { cb?.onCustomViewHidden() }
                }
                val webView = webViewHolder[0] ?: return@AndroidView
                if (errorLabel != null) {
                    if (webView.url != "about:blank") {
                        webView.loadUrl("about:blank")
                    }
                } else if (webView.tag != loadKey) {
                    if (!hasActiveInternet(context)) {
                        errorLabel = "No Internet Connection"
                        webView.tag = "offline"
                        webView.loadUrl("about:blank")
                    } else if (needsIframeWrapper) {
                        webView.tag = loadKey
                        webView.loadDataWithBaseURL(refererHeader, iframeHtml, "text/html", "UTF-8", null)
                    } else {
                        webView.tag = loadKey
                        webView.loadUrl(cleanUrl, embedHeaders)
                    }
                }
            }
        )

        errorLabel?.let { message ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE60B0C10))
                    .testTag("player_embed_error_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(
                        text = message,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Try switching to another server below.",
                        fontSize = 12.sp,
                        color = AniLabTextSecondary
                    )
                }
            }
        }
    }
}
