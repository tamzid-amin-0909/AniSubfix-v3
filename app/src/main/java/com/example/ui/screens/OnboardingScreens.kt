package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.AsyncDrawableImage
import com.example.ui.components.LocalReduceAnimations
import com.example.ui.theme.AniLabButtonGray
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.util.LocalIsTv
import com.example.util.NetworkUtils
import com.example.util.tvFocusGlow
import kotlinx.coroutines.delay

private val WelcomeScrimBrush = Brush.verticalGradient(
    0.0f to Color(0x18181A20),
    0.45f to Color(0x88181A20),
    0.72f to Color(0xF2181A20),
    1.0f to AniLabSurface
)

/**
 * Matches AniLab layout_loading.xml + FreakLoading.java (#b3000000 + rotating 60dp ic_loading_splash)
 */
@Composable
fun FreakLoadingOverlay(
    modifier: Modifier = Modifier,
    dimBackground: Boolean = true
) {
    val reduceAnimations = LocalReduceAnimations.current
    val rotation = if (reduceAnimations) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "freak_loading")
        val animatedRotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "freak_loading_angle"
        )
        animatedRotation
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (dimBackground) Color(0xB3000000) else Color.Transparent)
            .testTag("freak_loading_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_loading_splash),
            contentDescription = "Loading",
            modifier = Modifier
                .size(60.dp)
                .rotate(rotation)
        )
    }
}

/**
 * Matches AniLab fragment_splash.xml + SplashFragment.java
 */
@Composable
fun SplashScreen(
    isGateReady: Boolean = true,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    var minDelayDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(650L)
        minDelayDone = true
    }
    LaunchedEffect(minDelayDone, isGateReady) {
        if (minDelayDone && isGateReady) {
            onFinished()
        }
    }

    val reduceAnimations = LocalReduceAnimations.current
    val rotation = if (reduceAnimations) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "splash_loading")
        val animatedRotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "splash_loading_angle"
        )
        animatedRotation
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .testTag("splash_screen")
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_logo_with_name),
            contentDescription = "AniLab",
            modifier = Modifier
                .align(Alignment.Center)
                .width(127.dp)
                .height(197.dp)
        )

        Image(
            painter = painterResource(id = R.drawable.ic_loading_splash),
            contentDescription = "Loading",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 110.dp)
                .size(60.dp)
                .rotate(rotation)
                .testTag("splash_loading_spinner")
        )
    }
}

/**
 * Matches AniLab fragment_welcome.xml + WelcomeFragment.java
 */
@Composable
fun WelcomeScreen(
    onSignInClick: () -> Unit,
    onWatchNowClick: () -> Unit,
    onGoToDownloads: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isOnline = remember(context) { NetworkUtils.isOnline(context) }
    var isNavigating by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .testTag("welcome_screen")
    ) {
        AsyncDrawableImage(
            drawableResId = R.drawable.background_movie_welcome,
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .height(669.dp)
                .align(Alignment.TopCenter),
            targetWidthPx = 720,
            targetHeightPx = 960,
            contentScale = ContentScale.Crop
        )

        // Smooth bottom dark gradient over welcome collage
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WelcomeScrimBrush)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 40.dp)
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                        append("Welcome to ")
                    }
                    withStyle(SpanStyle(color = AniLabRed, fontWeight = FontWeight.Bold)) {
                        append("Anilab.")
                    }
                },
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = 44.sp,
                    lineHeight = 50.sp
                )
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "The best app to watch anime for free",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Normal,
                    lineHeight = 28.sp
                ),
                color = Color.White
            )

            Spacer(modifier = Modifier.height(48.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val pillShape = RoundedCornerShape(100.dp)
                Button(
                    onClick = onSignInClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabButtonGray,
                        contentColor = Color.White
                    ),
                    shape = pillShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("welcome_sign_in_button")
                ) {
                    Text(
                        text = "Sign in",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = {
                        if (!isNavigating) {
                            isNavigating = true
                            onWatchNowClick()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabRed,
                        contentColor = Color.White
                    ),
                    shape = pillShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("welcome_watch_now_button")
                ) {
                    Text(
                        text = "Watch now",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (!isOnline && onGoToDownloads != null) {
                Spacer(modifier = Modifier.height(12.dp))
                val dlBtnShape = RoundedCornerShape(100.dp)
                OutlinedButton(
                    onClick = onGoToDownloads,
                    shape = dlBtnShape,
                    border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color(0x55181A20),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .tvFocusGlow(shape = dlBtnShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("welcome_go_to_downloads_button")
                ) {
                    Text(
                        text = "Offline? Go to Downloads",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Matches AniLab fragment_login.xml ("Let you in" -> Google / Sign in with password / Sign up)
 */
@Composable
fun LoginLandingScreen(
    onBack: () -> Unit,
    onSignedIn: (displayName: String, email: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var subMode by remember { mutableStateOf<String?>(null) } // null = Let you in, "email", "register"

    BackHandler(enabled = subMode == null) { onBack() }

    if (subMode != null) {
        AuthSubScreen(
            initialRegisterMode = subMode == "register",
            onBack = { subMode = null },
            onSignedIn = onSignedIn
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .testTag("login_landing_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            val isTv = LocalIsTv.current
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(top = 8.dp)
                    .size(44.dp)
                    .focusProperties { canFocus = !isTv }
                    .testTag("login_back_button")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = "Back",
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(64.dp))

        Image(
            painter = painterResource(id = R.drawable.ic_app),
            contentDescription = "AniLab logo",
            modifier = Modifier.size(100.dp)
        )

        Spacer(modifier = Modifier.height(44.dp))

        Text(
            text = "Let you in",
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold
            ),
            color = Color.White
        )

        Spacer(modifier = Modifier.weight(1f, fill = true))
        Spacer(modifier = Modifier.height(36.dp))

        val googleShape = RoundedCornerShape(16.dp)
        OutlinedButton(
            onClick = { onSignedIn("Demo", "demo@anilab.app") },
            shape = googleShape,
            border = BorderStroke(1.dp, AniLabButtonGray),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = AniLabCard,
                contentColor = Color.White
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .tvFocusGlow(shape = googleShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                .testTag("login_google_button")
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_google),
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "Continue with Google",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(36.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = AniLabButtonGray)
            Text(
                text = "or",
                fontSize = 18.sp,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            HorizontalDivider(modifier = Modifier.weight(1f), color = AniLabButtonGray)
        }

        Spacer(modifier = Modifier.height(36.dp))

        val passBtnShape = RoundedCornerShape(100.dp)
        Button(
            onClick = { subMode = "email" },
            colors = ButtonDefaults.buttonColors(
                containerColor = AniLabRed,
                contentColor = Color.White
            ),
            shape = passBtnShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .tvFocusGlow(shape = passBtnShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                .testTag("login_password_button")
        ) {
            Text(
                text = "Sign in with password",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(40.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 32.dp)
        ) {
            Text(
                text = "Don’t have an account?",
                fontSize = 14.sp,
                color = Color.White
            )
            Spacer(modifier = Modifier.width(8.dp))
            val signUpShape = RoundedCornerShape(8.dp)
            Text(
                text = "Sign up",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AniLabRed,
                modifier = Modifier
                    .tvFocusGlow(shape = signUpShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .clip(signUpShape)
                    .clickable { subMode = "register" }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .testTag("login_sign_up_link")
            )
        }
    }
}
