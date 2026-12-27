package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.ServerMode
import com.example.ui.components.LiquidScreenMorphContainer
import com.example.ui.components.LocalBottomChromePadding
import com.example.ui.components.LocalReduceAnimations
import com.example.ui.components.ServerModePill
import com.example.ui.theme.AniLabDialog
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.viewmodel.ProfileViewModel

private enum class ProfileDestination {
    MAIN,
    EDIT_PROFILE,
    MAL_SYNC,
    PLAYER_SETTINGS,
    GENRES,
    SECURITY,
    SUBTITLE_SETTINGS,
    MORPH_SETTINGS,
    HELP_CENTER,
    AUTH
}

@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    onNotificationsClick: () -> Unit,
    onGenreClick: (String) -> Unit = {},
    onSubScreenChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = state.preferences
    var destination by remember { mutableStateOf(ProfileDestination.MAIN) }
    var showLogoutSheet by remember { mutableStateOf(false) }
    var showCommentsBackendDialog by remember { mutableStateOf(false) }

    val isInSubScreen = destination != ProfileDestination.MAIN
    LaunchedEffect(isInSubScreen) {
        onSubScreenChanged(isInSubScreen)
    }
    DisposableEffect(Unit) {
        onDispose { onSubScreenChanged(false) }
    }

    val reduceAnimations = LocalReduceAnimations.current
    val activeMorphStyle = if (reduceAnimations) com.example.data.local.MorphStyle.OFF else prefs.morphStyle

    LiquidScreenMorphContainer(
        routeKey = destination.name,
        morphStyle = activeMorphStyle,
        enabled = activeMorphStyle != com.example.data.local.MorphStyle.OFF,
        skipShaderForRoute = com.example.data.local.MorphPage.PROFILE.tag in prefs.morphDisabledPages,
        intensity = prefs.morphIntensity,
        durationMs = prefs.morphDurationMs,
        showEdgeGlow = prefs.morphEdgeGlowEnabled,
        modifier = modifier.fillMaxSize()
    ) {
    when (destination) {
        ProfileDestination.EDIT_PROFILE -> {
            EditProfileSubScreen(
                prefs = prefs,
                onBack = { destination = ProfileDestination.MAIN },
                onSaveProfile = viewModel::updateProfile,
                onDefaultAudioChange = viewModel::setDefaultAudio,
                onDefaultQualityChange = viewModel::setDefaultQuality,
                onAutoPlayChange = viewModel::setAutoPlayNext,
                onSkipIntroChange = viewModel::setSkipIntro
            )
            return@LiquidScreenMorphContainer
        }
        ProfileDestination.MAL_SYNC -> {
            MalSyncSubScreen(
                watchlist = state.watchlist,
                onImportFromMal = viewModel::importFromMal,
                onBack = { destination = ProfileDestination.MAIN },
                prefs = prefs,
                onImportFromMalUsername = viewModel::importFromMalUsername,
                onImportFromAniList = viewModel::importFromAniListUser,
                onConnectAniListUsername = viewModel::connectAniListUsername,
                onConnectAniListToken = viewModel::connectAniListToken,
                onDisconnectAniList = viewModel::disconnectAniList,
                onBuildMalExport = { fmt, cb ->
                    viewModel.buildMalExportPayload(fmt, state.watchlist, cb)
                },
                onSaveMalToken = viewModel::setMalAccessToken
            )
            return@LiquidScreenMorphContainer
        }
        ProfileDestination.PLAYER_SETTINGS -> {
            PlayerSettingsSubScreen(
                prefs = prefs,
                onSkipIntroChange = viewModel::setSkipIntro,
                onCustomSkipIntroChange = viewModel::setCustomSkipIntro,
                onCustomSkipOutroChange = viewModel::setCustomSkipOutro,
                onOverrideServerSkipChange = viewModel::setOverrideServerSkip,
                onAutoPlayChange = viewModel::setAutoPlayNext,
                onDefaultAudioChange = viewModel::setDefaultAudio,
                onDefaultQualityChange = viewModel::setDefaultQuality,
                onSearchThreeColumnGridChange = viewModel::setSearchThreeColumnGrid,
                onBack = { destination = ProfileDestination.MAIN },
                onShowAdultServersChange = viewModel::setShowAdultServers,
                onCatalogSourceChange = viewModel::setCatalogSource,
                onPreferredDubLanguageChange = viewModel::setPreferredDubLanguage,
                onRelatedLayoutModeChange = viewModel::setRelatedLayoutMode,
                onOnlyEnglishAndJapaneseSubsChange = viewModel::setOnlyEnglishAndJapaneseSubs,
                onShowOnlyReadyOrEmbedServersChange = viewModel::setShowOnlyReadyOrEmbedServers,
                onOpenMorphSettings = { destination = ProfileDestination.MORPH_SETTINGS },
                onUsePureBlackBackgroundChange = viewModel::setUsePureBlackBackground,
                onHomeCardScaleChange = viewModel::setHomeCardScale,
                onShowRatingBadgeChange = viewModel::setShowRatingBadge,
                onShowHdBadgeChange = viewModel::setShowHdBadge
            )
            return@LiquidScreenMorphContainer
        }
        ProfileDestination.GENRES -> {
            GenresSubScreen(
                onGenreClick = { genre -> onGenreClick(genre) },
                onBack = { destination = ProfileDestination.MAIN }
            )
            return@LiquidScreenMorphContainer
        }
        ProfileDestination.SECURITY -> {
            SecuritySubScreen(
                rememberMe = prefs.rememberMe,
                onRememberMeChange = viewModel::setRememberMe,
                onClearWatchHistory = viewModel::clearWatchHistory,
                onClearSearchHistory = viewModel::clearSearchHistory,
                onBack = { destination = ProfileDestination.MAIN }
            )
            return@LiquidScreenMorphContainer
        }
        ProfileDestination.SUBTITLE_SETTINGS -> {
            SubtitleSettingsSubScreen(
                prefs = prefs,
                onBack = { destination = ProfileDestination.MAIN },
                onSaveSettings = viewModel::saveSubtitleSettings,
                onOnlyEnglishAndJapaneseSubsChange = viewModel::setOnlyEnglishAndJapaneseSubs
            )
            return@LiquidScreenMorphContainer
        }
        ProfileDestination.MORPH_SETTINGS -> {
            MorphSettingsSubScreen(
                selectedStyle = prefs.morphStyle,
                intensity = prefs.morphIntensity,
                durationMs = prefs.morphDurationMs,
                edgeGlowEnabled = prefs.morphEdgeGlowEnabled,
                disabledPages = prefs.morphDisabledPages,
                onSelectStyle = viewModel::setMorphStyle,
                onIntensityChange = viewModel::setMorphIntensity,
                onDurationMsChange = viewModel::setMorphDurationMs,
                onEdgeGlowEnabledChange = viewModel::setMorphEdgeGlowEnabled,
                onTogglePage = viewModel::setMorphPageEnabled,
                onBack = { destination = ProfileDestination.PLAYER_SETTINGS }
            )
            return@LiquidScreenMorphContainer
        }
        ProfileDestination.HELP_CENTER -> {
            HelpCenterSubScreen(
                serverMode = prefs.serverMode,
                useTestApi = prefs.useTestApi,
                onServerModeChange = viewModel::setServerMode,
                onUseTestApiChange = viewModel::setUseTestApi,
                onNotificationsClick = onNotificationsClick,
                onBack = { destination = ProfileDestination.MAIN },
                prefs = prefs,
                onReduceAnimationsChange = viewModel::setReduceAnimations,
                onLoggingEnabledChange = viewModel::setLoggingEnabled,
                onApplyPerformancePreset = viewModel::applyPerformancePreset,
                onBitmapModeChange = viewModel::setBitmapMode,
                onPosterQualityPresetChange = viewModel::setPosterQualityPreset,
                onCardLayerModeChange = viewModel::setCardLayerMode,
                onScreenTransitionStyleChange = viewModel::setScreenTransitionStyle,
                onMorphStyleChange = viewModel::setMorphStyle,
                onBottomChromeAnimStyleChange = viewModel::setBottomChromeAnimStyle,
                onHeroAutoSlideChange = viewModel::setHeroAutoSlideEnabled,
                onPaceImagesDuringScrollChange = viewModel::setPaceImagesDuringScroll,
                onImageCrossfadeChange = viewModel::setImageCrossfadeEnabled,
                onImageDecodeConcurrencyChange = viewModel::setImageDecodeConcurrency
            )
            return@LiquidScreenMorphContainer
        }
        ProfileDestination.AUTH -> {
            LoginLandingScreen(
                onBack = { destination = ProfileDestination.MAIN },
                onSignedIn = { name, email ->
                    viewModel.signIn(name, email)
                    destination = ProfileDestination.MAIN
                }
            )
            return@LiquidScreenMorphContainer
        }
        ProfileDestination.MAIN -> Unit
    }

    // Main Profile matching res/layout/fragment_profile.xml 1:1
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .verticalScroll(rememberScrollState())
            .testTag("profile_list")
    ) {
        // Top Header: ic_app (40dp) + "Profile" (24sp bold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_app),
                contentDescription = "AniLab logo",
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = "Profile",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            if (prefs.serverMode != ServerMode.NORMAL) {
                Spacer(modifier = Modifier.width(10.dp))
                ServerModePill(serverMode = prefs.serverMode)
            }
        }

        if (prefs.isSignedIn) {
            // groupProfile: 100dp Avatar + DisplayName (20sp bold) + Email (14sp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(top = 24.dp, bottom = 32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProfileAvatarCircle(
                    avatarIndex = prefs.avatarIndex,
                    sizeDp = 100
                )
                Spacer(modifier = Modifier.width(24.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = prefs.displayName,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = prefs.email,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 7 ButtonSettings rows matching fragment_profile.xml + ButtonSettings.java
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_profile,
                title = "Edit profile",
                textColor = Color.White,
                iconTint = Color.White,
                showArrow = true,
                onClick = { destination = ProfileDestination.EDIT_PROFILE },
                testTag = "profile_edit_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_mal_sync,
                title = if (prefs.anilistUsername.isNotBlank()) {
                    "MAL / AniList (${prefs.anilistUsername})"
                } else {
                    "MAL / AniList Sync"
                },
                textColor = Color.White,
                iconTint = Color.White,
                showArrow = true,
                onClick = { destination = ProfileDestination.MAL_SYNC },
                testTag = "profile_mal_sync_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_player_settings,
                title = "Player Settings",
                textColor = Color.White,
                iconTint = null,
                showArrow = true,
                onClick = { destination = ProfileDestination.PLAYER_SETTINGS },
                testTag = "profile_player_settings_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_security,
                title = "Security",
                textColor = Color.White,
                iconTint = null,
                showArrow = true,
                onClick = { destination = ProfileDestination.SECURITY },
                testTag = "profile_security_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_subtitle,
                title = "Subtitle settings",
                textColor = Color.White,
                iconTint = Color.White,
                showArrow = true,
                onClick = { destination = ProfileDestination.SUBTITLE_SETTINGS },
                testTag = "profile_subtitle_settings_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_filter,
                title = "Genres",
                textColor = Color.White,
                iconTint = Color.White,
                showArrow = true,
                onClick = { destination = ProfileDestination.GENRES },
                testTag = "profile_genres_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_send_comment,
                title = if (prefs.commentsBackendUrl.isNotBlank()) {
                    "Live Chat & Comments (Connected)"
                } else {
                    "Live Chat & Comments Setup"
                },
                textColor = Color.White,
                iconTint = if (prefs.commentsBackendUrl.isNotBlank()) Color(0xFF4ADE80) else Color.White,
                showArrow = true,
                onClick = { showCommentsBackendDialog = true },
                testTag = "profile_comments_backend_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_help_center,
                title = "Help center",
                textColor = Color.White,
                iconTint = null,
                showArrow = true,
                onClick = { destination = ProfileDestination.HELP_CENTER },
                testTag = "profile_help_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_log_out,
                title = "Log out",
                textColor = AniLabRed,
                iconTint = AniLabRed,
                showArrow = false,
                onClick = { showLogoutSheet = true },
                testTag = "profile_logout_button"
            )
        } else {
            // groupSignInRequire: #2B2F3A card + always-available settings rows below
            Surface(
                color = AniLabDialog,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = "My profile",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Sign in to synchronize your anime",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = { destination = ProfileDestination.AUTH },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AniLabRed,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(100.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .testTag("profile_continue_button")
                    ) {
                        Text(
                            text = "Continue",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_mal_sync,
                title = if (prefs.anilistUsername.isNotBlank()) {
                    "MAL / AniList (${prefs.anilistUsername})"
                } else {
                    "MAL / AniList Sync"
                },
                textColor = Color.White,
                iconTint = Color.White,
                showArrow = true,
                onClick = { destination = ProfileDestination.MAL_SYNC },
                testTag = "profile_mal_sync_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_player_settings,
                title = "Player Settings",
                textColor = Color.White,
                iconTint = null,
                showArrow = true,
                onClick = { destination = ProfileDestination.PLAYER_SETTINGS },
                testTag = "profile_player_settings_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_subtitle,
                title = "Subtitle settings",
                textColor = Color.White,
                iconTint = Color.White,
                showArrow = true,
                onClick = { destination = ProfileDestination.SUBTITLE_SETTINGS },
                testTag = "profile_subtitle_settings_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_filter,
                title = "Genres",
                textColor = Color.White,
                iconTint = Color.White,
                showArrow = true,
                onClick = { destination = ProfileDestination.GENRES },
                testTag = "profile_genres_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_send_comment,
                title = if (prefs.commentsBackendUrl.isNotBlank()) {
                    "Live Chat & Comments (Connected)"
                } else {
                    "Live Chat & Comments Setup"
                },
                textColor = Color.White,
                iconTint = if (prefs.commentsBackendUrl.isNotBlank()) Color(0xFF4ADE80) else Color.White,
                showArrow = true,
                onClick = { showCommentsBackendDialog = true },
                testTag = "profile_comments_backend_button"
            )
            AniLabButtonSettingsRow(
                iconRes = R.drawable.ic_help_center,
                title = "Help center",
                textColor = Color.White,
                iconTint = null,
                showArrow = true,
                onClick = { destination = ProfileDestination.HELP_CENTER },
                testTag = "profile_help_button"
            )
        }

        Spacer(modifier = Modifier.height(24.dp + LocalBottomChromePadding.current))
    }

    if (showLogoutSheet) {
        LogOutBottomSheet(
            onDismiss = { showLogoutSheet = false },
            onConfirmLogout = {
                showLogoutSheet = false
                viewModel.logOut()
            }
        )
    }

    if (showCommentsBackendDialog) {
        var urlDraft by remember(prefs.commentsBackendUrl) { mutableStateOf(prefs.commentsBackendUrl) }
        var urlError by remember { mutableStateOf<String?>(null) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showCommentsBackendDialog = false },
            containerColor = AniLabDialog,
            title = {
                Text(
                    text = "Live Chat & Comments Backend",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste your deployed Cloudflare Worker HTTPS URL (from cloudflare-comments/) to enable global live chat and synced anime comments.",
                        fontSize = 13.sp,
                        color = Color(0xFFD0D4DC)
                    )
                    androidx.compose.material3.OutlinedTextField(
                        value = urlDraft,
                        onValueChange = {
                            urlDraft = it
                            urlError = null
                        },
                        singleLine = true,
                        placeholder = { Text("https://anilab-comments.your-name.workers.dev", fontSize = 12.sp) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_comments_url_input")
                    )
                    if (!urlError.isNullOrBlank()) {
                        Text(urlError.orEmpty(), fontSize = 11.sp, color = AniLabRed)
                    }
                    Text(
                        text = "SFW anime GIFs work automatically with no API key.",
                        fontSize = 11.sp,
                        color = Color(0xFF9EA5B4)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = urlDraft.trim().trimEnd('/')
                        if (clean.isNotEmpty() && !clean.startsWith("https://", ignoreCase = true)) {
                            urlError = "URL must start with https://"
                        } else {
                            viewModel.setCommentsBackendUrl(clean)
                            showCommentsBackendDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                    modifier = Modifier.testTag("profile_comments_url_save")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showCommentsBackendDialog = false }
                ) {
                    Text("Cancel", color = Color.White)
                }
            }
        )
    }
    }
}

@Composable
private fun AniLabButtonSettingsRow(
    iconRes: Int,
    title: String,
    textColor: Color,
    iconTint: Color?,
    showArrow: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            colorFilter = iconTint?.let { ColorFilter.tint(it) }
        )
        Spacer(modifier = Modifier.width(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            ),
            color = textColor,
            modifier = Modifier.weight(1f)
        )
        if (showArrow) {
            Image(
                painter = painterResource(id = R.drawable.ic_arrow_setting),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                colorFilter = ColorFilter.tint(Color.White)
            )
        }
    }
}
