package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

@Composable
fun CloudflareChallengeHost() {
    val challenge by CloudflareChallengeCoordinator.challenge.collectAsStateWithLifecycle()
    challenge?.let { current ->
        CloudflareChallengeDialog(
            challenge = current,
            onSolved = { CloudflareChallengeCoordinator.submit(current.id, it) },
            onCancel = { CloudflareChallengeCoordinator.cancel(current.id) }
        )
    }
}

@Composable
private fun CloudflareChallengeDialog(
    challenge: CloudflareChallengeCoordinator.Challenge,
    onSolved: (CloudflareClearance) -> Unit,
    onCancel: () -> Unit
) {
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = AniLabObsidian
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .onPreviewKeyEvent { event ->
                        val isBack = event.key == Key.Back || event.key == Key.Escape
                        if (isBack && event.type == KeyEventType.KeyUp) {
                            onCancel()
                            true
                        } else {
                            isBack
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 260.dp),
                    color = AniLabSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, AniLabBorder)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        CloudflareWebView(
                            host = challenge.host,
                            url = challenge.url,
                            onSolved = onSolved,
                            onCancel = onCancel
                        )
                    }
                }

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
    onSolved: (CloudflareClearance) -> Unit,
    onCancel: () -> Unit
) {
    val currentOnCancel by rememberUpdatedState(onCancel)
    val currentOnSolved by rememberUpdatedState(onSolved)

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                setOnKeyListener { _, keyCode, event ->
                    if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                        currentOnCancel()
                        true
                    } else {
                        false
                    }
                }
                setBackgroundColor(AndroidColor.rgb(245, 245, 245))
                isFocusable = true
                isFocusableInTouchMode = true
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
                            "host=$host at=$from"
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
                        view?.requestFocus()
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
        onRelease = { view ->
            view.stopLoading()
            view.webChromeClient = null
            view.webViewClient = WebViewClient()
            view.settings.javaScriptEnabled = false
            view.clearHistory()
            view.destroy()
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
