package com.example.ui.components

import android.annotation.SuppressLint
import android.os.Build
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anilili.data.remote.FlixcloudBridge
import com.anilili.data.remote.HanimeBridge
import com.anilili.data.remote.PaheBridge
import com.anilili.data.remote.PipeBridge
import com.example.util.AniLabCrashReporter

/**
 * Lazily mounts the hidden WebViews backing the Anilife/Anilili resolver bridges only while a
 * resolver actually demands one.
 *
 * CRITICAL (matches upstream Anilife):
 * - Do NOT lay these WebViews out at 1dp or apply `alpha(0f)`. Hanime's rebuilt player only mounts
 *   its video/WASM handshake when laid out at a real viewport (`412x892 dp`, software layer), and
 *   Cloudflare Turnstile (AnimePahe & Pipe) draws nothing in a 1x1 viewport (`screenWidth x
 *   screenHeight dp`, hardware layer). Instead, clip the parent Box to 1dp with `clipToBounds()`.
 */
@Composable
fun AnilifeResolverHosts() {
    val pipeRequired by PipeBridge.resolverRequired.collectAsStateWithLifecycle()
    val paheRequired by PaheBridge.resolverRequired.collectAsStateWithLifecycle()
    val hanimeRequired by HanimeBridge.resolverRequired.collectAsStateWithLifecycle()
    val flixcloudRequired by FlixcloudBridge.resolverRequired.collectAsStateWithLifecycle()

    if (!pipeRequired && !paheRequired && !hanimeRequired && !flixcloudRequired) {
        return
    }

    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.coerceAtLeast(320).dp
    val screenHeight = configuration.screenHeightDp.coerceAtLeast(568).dp

    if (pipeRequired) {
        PipeResolverHost(
            hiddenWidth = screenWidth,
            hiddenHeight = screenHeight
        )
    }
    if (paheRequired) {
        ClippedBridgeWebView(
            name = "pahe",
            width = screenWidth,
            height = screenHeight,
            layerType = View.LAYER_TYPE_HARDWARE,
            onAttach = PaheBridge::attach,
            onDetach = PaheBridge::detach
        )
    }
    if (hanimeRequired) {
        ClippedBridgeWebView(
            name = "hanime",
            width = HANIME_VIEWPORT_WIDTH_DP.dp,
            height = HANIME_VIEWPORT_HEIGHT_DP.dp,
            layerType = View.LAYER_TYPE_SOFTWARE,
            onAttach = HanimeBridge::attach,
            onDetach = HanimeBridge::detach
        )
    }
    if (flixcloudRequired) {
        ClippedBridgeWebView(
            name = "flixcloud",
            width = 1.dp,
            height = 1.dp,
            layerType = View.LAYER_TYPE_SOFTWARE,
            onAttach = FlixcloudBridge::attach,
            onDetach = FlixcloudBridge::detach
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PipeResolverHost(
    hiddenWidth: Dp,
    hiddenHeight: Dp
) {
    val humanCheckUrl by PipeBridge.humanCheck.collectAsStateWithLifecycle()
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(humanCheckUrl) {
        if (!humanCheckUrl.isNullOrBlank()) {
            delay(CHALLENGE_POPUP_DELAY_MS)
            visible = true
        } else {
            visible = false
        }
    }

    BackHandler(enabled = visible) {
        PipeBridge.dismissHumanCheck()
    }

    Box(
        modifier = if (visible) {
            Modifier.fillMaxSize().zIndex(998f)
        } else {
            Modifier.size(1.dp).clipToBounds()
        }
    ) {
        AndroidView(
            factory = { context ->
                try {
                    WebView(context).apply {
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        webViewClient = fallbackRenderGuard("pipe", PipeBridge::detach)
                        runCatching { PipeBridge.attach(this) }
                            .onFailure { AniLabCrashReporter.recordHandledException("BRIDGE_ATTACH_pipe", it) }
                    }
                } catch (t: Throwable) {
                    AniLabCrashReporter.recordHandledException("BRIDGE_WEBVIEW_INIT_pipe", t)
                    View(context)
                }
            },
            update = { view ->
                view.importantForAccessibility = if (visible) {
                    View.IMPORTANT_FOR_ACCESSIBILITY_YES
                } else {
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
                view.isFocusable = visible
                view.isClickable = visible
                (view as? WebView)?.isFocusableInTouchMode = visible
            },
            onRelease = { view ->
                val web = view as? WebView ?: return@AndroidView
                releaseBridgeWebView(web, PipeBridge::detach)
            },
            modifier = if (visible) {
                Modifier.fillMaxSize()
            } else {
                Modifier.requiredSize(hiddenWidth, hiddenHeight)
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ClippedBridgeWebView(
    name: String,
    width: Dp,
    height: Dp,
    layerType: Int,
    onAttach: (WebView) -> Unit,
    onDetach: (WebView) -> Unit
) {
    Box(
        modifier = Modifier
            .size(1.dp)
            .clipToBounds()
    ) {
        AndroidView(
            factory = { context ->
                try {
                    WebView(context).apply {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        isFocusable = false
                        isClickable = false
                        setLayerType(layerType, null)
                        webViewClient = fallbackRenderGuard(name, onDetach)
                        runCatching { onAttach(this) }
                            .onFailure { AniLabCrashReporter.recordHandledException("BRIDGE_ATTACH_$name", it) }
                    }
                } catch (t: Throwable) {
                    AniLabCrashReporter.recordHandledException("BRIDGE_WEBVIEW_INIT_$name", t)
                    View(context)
                }
            },
            onRelease = { view ->
                val web = view as? WebView ?: return@AndroidView
                releaseBridgeWebView(web, onDetach)
            },
            modifier = Modifier.requiredSize(width, height)
        )
    }
}

private fun fallbackRenderGuard(
    name: String,
    onDetach: (WebView) -> Unit
): WebViewClient = object : WebViewClient() {
    @android.annotation.TargetApi(Build.VERSION_CODES.O)
    override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?
    ): Boolean {
        AniLabCrashReporter.recordHandledException(
            "BRIDGE_RENDER_GONE_$name",
            IllegalStateException("didCrash=${detail?.didCrash()}")
        )
        view?.let { runCatching { onDetach(it) } }
        return true
    }
}

private fun releaseBridgeWebView(
    web: WebView,
    onDetach: (WebView) -> Unit
) {
    runCatching { onDetach(web) }
    runCatching { web.stopLoading() }
    runCatching { web.webChromeClient = null }
    runCatching { web.webViewClient = WebViewClient() }
    runCatching { web.loadUrl("about:blank") }
    runCatching { web.destroy() }
}

private const val HANIME_VIEWPORT_WIDTH_DP = 412
private const val HANIME_VIEWPORT_HEIGHT_DP = 892
