package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.network.CloudflareChallengeCoordinator
import com.example.data.remote.network.CloudflareClearance
import com.example.data.remote.network.CloudflareClearanceStore
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabObsidian
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextPrimary
import com.example.util.AniLabDiagnosticLogger
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

@Composable
fun CloudflareChallengeHost() {
    val challenge by CloudflareChallengeCoordinator.challenge.collectAsStateWithLifecycle()
    challenge?.let { current ->
        androidx.compose.runtime.key(current.id) {
            CloudflareChallengeDialog(
                challenge = current,
                onSolved = { CloudflareChallengeCoordinator.submit(current.id, it) },
                onCancel = { CloudflareChallengeCoordinator.cancel(current.id) }
            )
        }
    }
}

@Composable
private fun CloudflareChallengeDialog(
    challenge: CloudflareChallengeCoordinator.Challenge,
    onSolved: (CloudflareClearance) -> Unit,
    onCancel: () -> Unit
) {
    // Keep the challenge WebView hidden and solving silently in the background first.
    // Only surface the popup if the verification is still unresolved after 10 seconds.
    var showOverlay by remember(challenge.id) { mutableStateOf(false) }
    LaunchedEffect(challenge.id) {
        delay(CHALLENGE_POPUP_DELAY_MS)
        showOverlay = true
    }

    val configuration = LocalConfiguration.current
    val hiddenWidth = configuration.screenWidthDp.coerceAtLeast(320).dp
    val hiddenHeight = configuration.screenHeightDp.coerceAtLeast(568).dp

    BackHandler(enabled = showOverlay) {
        onCancel()
    }

    Box(
        modifier = if (showOverlay) {
            Modifier
                .fillMaxSize()
                .zIndex(999f)
        } else {
            Modifier
                .size(1.dp)
                .clipToBounds()
        }
    ) {
        if (showOverlay) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = AniLabObsidian
            ) {
                Box(modifier = Modifier.fillMaxSize())
            }
        }
        Column(
            modifier = if (showOverlay) {
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(16.dp)
                    .onPreviewKeyEvent { event ->
                        val isBack = event.key == Key.Back || event.key == Key.Escape
                        if (isBack && event.type == KeyEventType.KeyUp) {
                            onCancel()
                            true
                        } else {
                            isBack
                        }
                    }
            } else {
                Modifier.requiredSize(hiddenWidth, hiddenHeight)
            },
            verticalArrangement = if (showOverlay) Arrangement.spacedBy(12.dp) else Arrangement.Top
        ) {
            if (showOverlay) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${challenge.host} security check",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = AniLabTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Surface(
                modifier = if (showOverlay) {
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 260.dp)
                } else {
                    Modifier.requiredSize(hiddenWidth, hiddenHeight)
                },
                color = AniLabSurface,
                shape = if (showOverlay) RoundedCornerShape(14.dp) else RoundedCornerShape(0.dp),
                border = if (showOverlay) BorderStroke(1.dp, AniLabBorder) else null
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (showOverlay) Modifier.clip(RoundedCornerShape(14.dp)) else Modifier),
                    contentAlignment = Alignment.Center
                ) {
                    CloudflareWebView(
                        host = challenge.host,
                        url = challenge.url,
                        visible = showOverlay,
                        onSolved = onSolved,
                        onCancel = onCancel
                    )
                }
            }

            if (showOverlay) {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .align(Alignment.End)
                        .heightIn(min = 48.dp)
                        .testTag("cloudflare_skip_button")
                ) {
                    Text(
                        text = "Skip this server",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CloudflareWebView(
    host: String,
    url: String,
    visible: Boolean,
    onSolved: (CloudflareClearance) -> Unit,
    onCancel: () -> Unit
) {
    val currentOnCancel by rememberUpdatedState(onCancel)
    val currentOnSolved by rememberUpdatedState(onSolved)
    val currentVisible by rememberUpdatedState(visible)

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                setOnKeyListener { _, keyCode, event ->
                    if (currentVisible && keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                        currentOnCancel()
                        true
                    } else {
                        false
                    }
                }
                setBackgroundColor(AndroidColor.rgb(245, 245, 245))
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                val completed = AtomicBoolean(false)
                fun harvest(from: String) {
                    if (completed.get()) return
                    val clearance = CloudflareClearanceStore.harvest(url, host) ?: return
                    if (completed.compareAndSet(false, true)) {
                        runCatching { CookieManager.getInstance().flush() }
                        AniLabDiagnosticLogger.logWatchingEpisode(
                            "CF_CHALLENGE_CLEARED",
                            "host=$host at=$from visible=$currentVisible"
                        )
                        currentOnSolved(clearance)
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        super.onProgressChanged(view, newProgress)
                        if (newProgress >= PROGRESS_HARVEST_AT) {
                            harvest("progress")
                        }
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        super.onPageFinished(view, finishedUrl)
                        if (currentVisible) {
                            view?.requestFocus()
                        }
                        harvest("pageFinished")
                        view?.postDelayed({
                            if (!completed.get()) {
                                view.giveUpUnlessChallenged(host, currentOnCancel)
                            }
                        }, CHALLENGE_SETTLE_MS)
                    }

                    @android.annotation.TargetApi(Build.VERSION_CODES.O)
                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        AniLabDiagnosticLogger.logWatchingEpisode(
                            "CF_CHALLENGE_RENDER_GONE",
                            "host=$host didCrash=${detail?.didCrash()}"
                        )
                        currentOnCancel()
                        return true
                    }
                }

                loadUrl(url)
            }
        },
        update = { view ->
            view.importantForAccessibility = if (visible) {
                View.IMPORTANT_FOR_ACCESSIBILITY_YES
            } else {
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            view.isFocusable = visible
            view.isFocusableInTouchMode = visible
            view.isClickable = visible
            if (visible) {
                view.requestFocus()
            }
        },
        onRelease = { view ->
            runCatching {
                view.stopLoading()
                view.webChromeClient = null
                view.webViewClient = WebViewClient()
                view.settings.javaScriptEnabled = false
                view.clearHistory()
                view.destroy()
            }
        }
    )
}

private fun WebView.giveUpUnlessChallenged(host: String, onCancel: () -> Unit) {
    val probe = CHALLENGE_SELECTORS.joinToString(",") { "'$it'" }
    evaluateJavascript(
        "(function(){try{var t=(document.title||'').toLowerCase();" +
            "if(t.indexOf('just a moment')>=0||t.indexOf('attention required')>=0){return true;}" +
            "return [$probe].some(function(s){return !!document.querySelector(s)})}" +
            "catch(e){return true}})()"
    ) { result ->
        if (result == "true") return@evaluateJavascript
        AniLabDiagnosticLogger.logWatchingEpisode(
            "CF_CHALLENGE_NOTHING_TO_SOLVE",
            "host=$host"
        )
        onCancel()
    }
}

private val CHALLENGE_SELECTORS = listOf(
    "#challenge-form",
    "#challenge-running",
    "#challenge-stage",
    "#cf-challenge-running",
    ".cf-browser-verification",
    ".cf-turnstile",
    "[data-cf-turnstile]",
    "iframe[src*='challenges.cloudflare.com']",
    "iframe[src*='turnstile']"
)

private const val PROGRESS_HARVEST_AT = 90
private const val CHALLENGE_SETTLE_MS = 4_500L
internal const val CHALLENGE_POPUP_DELAY_MS = 10_000L
