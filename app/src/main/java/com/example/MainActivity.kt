package com.example

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.example.data.repository.AniLabRepository
import com.example.ui.AniLabApp
import com.example.ui.theme.AniLabTheme
import com.example.util.LocalIsTv
import com.example.util.TvUtils
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = TvUtils.isAndroidTv(this)
        if (isTv) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val repository = (application as AniLabApplication).repository
        handleAuthIntent(intent, repository)
        setContent {
            val baseDensity = LocalDensity.current
            if (isTv) {
                CompositionLocalProvider(
                    LocalIsTv provides true,
                    LocalDensity provides TvUtils.tvScaleDensity(baseDensity)
                ) {
                    AniLabTheme {
                        AniLabApp(repository = repository)
                    }
                }
            } else {
                AniLabTheme {
                    AniLabApp(repository = repository)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val repository = (application as AniLabApplication).repository
        handleAuthIntent(intent, repository)
    }

    private fun handleAuthIntent(intent: Intent?, repository: AniLabRepository) {
        val data = intent?.data ?: return
        if (!data.scheme.equals("anilab", ignoreCase = true) ||
            !data.host.equals("auth", ignoreCase = true)
        ) return
        val fragmentParams = data.fragment.orEmpty().split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) pair.substring(0, idx) to pair.substring(idx + 1) else null
        }.toMap()
        val accessToken = fragmentParams["access_token"]
            ?: data.getQueryParameter("access_token")
            ?: return
        lifecycleScope.launch {
            repository.connectAniListToken(accessToken)
        }
    }
}
