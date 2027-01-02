package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.data.local.BottomChromeAnimStyle
import com.example.data.local.MorphStyle
import com.example.data.local.ScreenTransitionStyle
import com.example.data.local.UserPreferences
import com.example.data.local.WatchProgressEntity
import com.example.data.model.WatchlistStatus
import com.example.data.remote.AnnouncementPayload
import com.example.data.remote.RemoteGateResult
import com.example.data.repository.AniLabRepository
import com.example.data.repository.DownloadToastEvent
import com.example.ui.components.AnilabAnnouncementDialog
import com.example.ui.components.AnilabCouldntLoadScreen
import com.example.ui.components.AnilabUpdatePrompt
import com.example.ui.components.AnilifeResolverHosts
import com.example.ui.components.CloudflareChallengeHost
import com.example.ui.components.FloatingContinueBar
import com.example.ui.components.LiquidScreenMorphContainer
import com.example.ui.components.LocalBottomChromePadding
import com.example.ui.components.LocalHomeCardScale
import com.example.ui.components.LocalMorphDisabledPages
import com.example.ui.components.LocalMorphDurationMs
import com.example.ui.components.LocalMorphEdgeGlowEnabled
import com.example.ui.components.LocalMorphIntensity
import com.example.ui.components.LocalMorphStyle
import com.example.ui.components.LocalNavigateToDownloads
import com.example.ui.components.LocalPerfSignature
import com.example.ui.components.LocalReduceAnimations
import com.example.ui.components.LocalShowHdBadge
import com.example.ui.components.LocalShowKlipyBranding
import com.example.ui.components.LocalShowRatingBadge
import com.example.ui.components.TvCinemaNavigationRail
import com.example.ui.components.TvRailDestination
import com.example.ui.theme.AniLabTheme
import com.example.ui.navigation.AniLabRoutes
import com.example.ui.screens.CrashDetectedDialog
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.DiagnosticLogViewerDialog
import com.example.ui.screens.ExploreScreen
import com.example.ui.screens.FilterScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LoginLandingScreen
import com.example.ui.screens.MyListScreen
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ScheduleScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabBottomMenu
import com.example.ui.theme.AniLabDialog
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.theme.AniLabTextPrimary
import com.example.ui.theme.AniLabTextSecondary
import com.example.ui.viewmodel.AniLabViewModelFactory
import com.example.ui.viewmodel.DetailViewModel
import com.example.ui.viewmodel.ExploreViewModel
import com.example.ui.viewmodel.HomeViewModel
import com.example.ui.viewmodel.MyListViewModel
import com.example.ui.viewmodel.NotificationsViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.ProfileViewModel
import com.example.ui.viewmodel.ScheduleViewModel
import com.example.util.AniLabCrashReporter
import com.example.util.AniLabDiagnosticLogger
import com.example.util.AniLabPerfConfig
import com.example.util.BindFrameMetricsLogger
import com.example.util.DiagnosticScreen
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val DantotsuOvershootEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

private val TopLevelRouteSet = setOf(
    AniLabRoutes.ROUTE_HOME,
    AniLabRoutes.ROUTE_SCHEDULE,
    AniLabRoutes.ROUTE_MY_LIST,
    AniLabRoutes.ROUTE_PROFILE
)

private tailrec fun Context.findActivityForMetrics(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityForMetrics()
    else -> null
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val iconRes: Int,
    val testTag: String
)

// Exact 4 tabs from res/menu/menu_home.xml in Anilab.zip
private val TopLevelTabs = listOf(
    BottomNavTab(
        route = AniLabRoutes.ROUTE_HOME,
        label = "Home",
        iconRes = R.drawable.ic_home,
        testTag = "nav_home"
    ),
    BottomNavTab(
        route = AniLabRoutes.ROUTE_SCHEDULE,
        label = "Schedule",
        iconRes = R.drawable.ic_calendar,
        testTag = "nav_schedule"
    ),
    BottomNavTab(
        route = AniLabRoutes.ROUTE_MY_LIST,
        label = "My List",
        iconRes = R.drawable.ic_my_list,
        testTag = "nav_my_list"
    ),
    BottomNavTab(
        route = AniLabRoutes.ROUTE_PROFILE,
        label = "Profile",
        iconRes = R.drawable.ic_profile,
        testTag = "nav_profile"
    )
)

@Composable
fun AniLabApp(
    repository: AniLabRepository,
    navController: NavHostController = rememberNavController()
) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val visibleEntries by navController.visibleEntries.collectAsStateWithLifecycle()
    val currentRoute = navBackStackEntry?.destination?.route
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val prefs by remember(repository) {
        repository.preferencesFlow
    }.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val perfSignature = remember(prefs) {
        AniLabPerfConfig.update(prefs)
        AniLabPerfConfig.summaryTag()
    }
    val reduceAnimations = prefs.reduceAnimations
    val loggingEnabled = prefs.loggingEnabled
    val screenTransitionStyle = prefs.screenTransitionStyle
    val morphStyle = prefs.morphStyle
    val morphIntensity = prefs.morphIntensity
    val morphDurationMs = prefs.morphDurationMs
    val morphEdgeGlowEnabled = prefs.morphEdgeGlowEnabled
    val morphDisabledPages = prefs.morphDisabledPages
    val bottomChromeAnimStyle = prefs.bottomChromeAnimStyle

    LaunchedEffect(loggingEnabled) {
        AniLabDiagnosticLogger.setEnabled(loggingEnabled)
    }

    LaunchedEffect(currentRoute) {
        when {
            currentRoute == AniLabRoutes.ROUTE_HOME ->
                AniLabDiagnosticLogger.setActiveScreen(DiagnosticScreen.HOME.tag, DiagnosticScreen.HOME.fileName)
            currentRoute == AniLabRoutes.ROUTE_SEARCH ->
                AniLabDiagnosticLogger.setActiveScreen(DiagnosticScreen.SEARCH_RESULTS.tag, DiagnosticScreen.SEARCH_RESULTS.fileName)
            currentRoute?.startsWith("category_detail") == true || currentRoute?.startsWith("explore") == true ->
                AniLabDiagnosticLogger.setActiveScreen(DiagnosticScreen.SEE_ALL.tag, DiagnosticScreen.SEE_ALL.fileName)
            currentRoute?.startsWith("player") == true ->
                AniLabDiagnosticLogger.setActiveScreen(DiagnosticScreen.WATCHING_EPISODE.tag, DiagnosticScreen.WATCHING_EPISODE.fileName)
            else ->
                AniLabDiagnosticLogger.setActiveScreen(currentRoute?.substringBefore("/")?.uppercase() ?: "APP", null)
        }
        AniLabDiagnosticLogger.recordUiAnimationEvent("NAV_ROUTE", "to=${currentRoute ?: "none"}")
        AniLabCrashReporter.addBreadcrumb("NAV", currentRoute ?: "none")
    }

    val hasUnreadCrash by AniLabCrashReporter.hasUnreadCrash.collectAsStateWithLifecycle()
    var showLaunchCrashViewer by remember { mutableStateOf(false) }

    val hostActivity = remember(context) { context.findActivityForMetrics() }
    BindFrameMetricsLogger(activity = hostActivity, enabled = loggingEnabled)

    val remoteGate by repository.remoteGateState.collectAsStateWithLifecycle()
    val showKlipyBranding by repository.showBranding.collectAsStateWithLifecycle()
    var pendingPostSplashHomeSkeleton by remember { mutableStateOf(false) }
    var dismissedOptionalUpdate by remember { mutableStateOf(false) }
    var viewingDownloadsDuringGate by remember { mutableStateOf(false) }
    var isProfileInSubScreen by remember { mutableStateOf(false) }
    var activeAnnouncement by remember { mutableStateOf<AnnouncementPayload?>(null) }

    LaunchedEffect(repository) {
        repository.evaluateStartupGate(forceRefresh = false)
    }

    val isGateBlocked = remoteGate is RemoteGateResult.Blocked
    val allowedGate = remoteGate as? RemoteGateResult.Allowed
    val needsUpdatePrompt = allowedGate != null &&
        allowedGate.updateAvailable &&
        (allowedGate.forceUpdate || !dismissedOptionalUpdate)
    val isOnOfflineAllowedRoute = currentRoute == AniLabRoutes.ROUTE_MY_LIST ||
        currentRoute?.startsWith("player") == true
    val bypassGateForDownloads = viewingDownloadsDuringGate && isOnOfflineAllowedRoute
    val showBlockedOverlay = currentRoute != null &&
        currentRoute != AniLabRoutes.ROUTE_SPLASH &&
        isGateBlocked &&
        !bypassGateForDownloads
    val showUpdateOverlay = currentRoute != null &&
        currentRoute != AniLabRoutes.ROUTE_SPLASH &&
        !isGateBlocked &&
        needsUpdatePrompt &&
        !bypassGateForDownloads

    LaunchedEffect(currentRoute, remoteGate, dismissedOptionalUpdate, viewingDownloadsDuringGate) {
        val allowed = remoteGate as? RemoteGateResult.Allowed
        val updateBlocking = allowed != null &&
            allowed.updateAvailable &&
            (allowed.forceUpdate || !dismissedOptionalUpdate)
        if (currentRoute == AniLabRoutes.ROUTE_HOME && allowed != null && !updateBlocking) {
            val payload = repository.checkTodayAnnouncement()
            if (payload != null) {
                repository.markAnnouncementShownToday()
                activeAnnouncement = payload
            }
        }
    }

    val isTopLevelRoute = currentRoute in TopLevelRouteSet
    val hasFullscreenVisible = visibleEntries.any { it.destination.route !in TopLevelRouteSet }
    val hideProfileSubChrome = currentRoute == AniLabRoutes.ROUTE_PROFILE && isProfileInSubScreen
    val gateOverlayActive = showBlockedOverlay || showUpdateOverlay
    val showBottomChrome = isTopLevelRoute && !hasFullscreenVisible && !hideProfileSubChrome && !gateOverlayActive

    var dismissedProgressId by remember { mutableStateOf<String?>(null) }
    val initialContinue = remember(repository) { repository.peekCachedContinueWatching().firstOrNull() }
    val latestProgress by remember(repository) {
        repository.watchProgressFlow.map { it.firstOrNull() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initialContinue)
    val activeContinueProgress = latestProgress?.takeIf { progress ->
        dismissedProgressId != "${progress.animeId}_${progress.episodeNumber}"
    }

    var activeDownloadToast by remember { mutableStateOf<DownloadToastEvent?>(null) }
    LaunchedEffect(repository) {
        repository.downloadToastEvents.collect { event ->
            activeDownloadToast = event
        }
    }
    LaunchedEffect(activeDownloadToast?.id) {
        if (activeDownloadToast != null) {
            delay(2500L)
            activeDownloadToast = null
        }
    }

    // Shared ExploreViewModel so Search -> Filter -> FilterResult keeps filter state cleanly
    val sharedExploreViewModel: ExploreViewModel = viewModel(
        factory = AniLabViewModelFactory(repository)
    )

    var requestedMyListTab by remember { mutableStateOf<Int?>(null) }

    val navigateToTopLevel: (String) -> Unit = remember(navController) {
        { targetRoute ->
            if (targetRoute != AniLabRoutes.ROUTE_MY_LIST) {
                viewingDownloadsDuringGate = false
            }
            if (navController.currentDestination?.route != targetRoute) {
                navController.navigate(targetRoute) {
                    popUpTo(AniLabRoutes.ROUTE_HOME) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }

    val navigateToDownloads: () -> Unit = remember(navController) {
        {
            requestedMyListTab = 4
            val active = navController.currentDestination?.route
            if (active in setOf(AniLabRoutes.ROUTE_SPLASH, AniLabRoutes.ROUTE_WELCOME, AniLabRoutes.ROUTE_LOGIN)) {
                navController.navigate(AniLabRoutes.ROUTE_MY_LIST) {
                    popUpTo(navController.graph.id) { inclusive = true }
                }
            } else if (active != AniLabRoutes.ROUTE_MY_LIST) {
                navController.navigate(AniLabRoutes.ROUTE_MY_LIST) {
                    popUpTo(AniLabRoutes.ROUTE_HOME) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    AniLabTheme(usePureBlack = prefs.usePureBlackBackground) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AniLabSurface)
    ) {
        val useRail = maxWidth >= 640.dp
        val compactBottomChromePadding = if (useRail || !isTopLevelRoute || hideProfileSubChrome || gateOverlayActive) {
            0.dp
        } else {
            navBarBottom + 63.dp + if (activeContinueProgress != null) 74.dp else 0.dp
        }

        CompositionLocalProvider(
            LocalNavigateToDownloads provides navigateToDownloads,
            LocalReduceAnimations provides reduceAnimations,
            LocalPerfSignature provides perfSignature,
            LocalMorphStyle provides morphStyle,
            LocalMorphIntensity provides morphIntensity,
            LocalMorphDurationMs provides morphDurationMs,
            LocalMorphEdgeGlowEnabled provides morphEdgeGlowEnabled,
            LocalMorphDisabledPages provides morphDisabledPages,
            LocalHomeCardScale provides prefs.homeCardScale,
            LocalShowRatingBadge provides prefs.showRatingBadge,
            LocalShowHdBadge provides prefs.showHdBadge,
            com.example.ui.components.LocalShowHomeCardTitle provides prefs.showHomeCardTitle,
            LocalShowKlipyBranding provides showKlipyBranding,
            LocalBottomChromePadding provides compactBottomChromePadding
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (showBottomChrome && useRail) {
                        val isTv = LocalIsTv.current
                        if (isTv) {
                            val tvDestinations = remember(currentRoute, navController) {
                                listOf(
                                    TvRailDestination(
                                        key = "home",
                                        label = "Home",
                                        iconRes = R.drawable.ic_home,
                                        testTag = "nav_home",
                                        isSelected = currentRoute == AniLabRoutes.ROUTE_HOME,
                                        onClick = { navigateToTopLevel(AniLabRoutes.ROUTE_HOME) }
                                    ),
                                    TvRailDestination(
                                        key = "search",
                                        label = "Search",
                                        iconRes = R.drawable.ic_search,
                                        testTag = "nav_search",
                                        isSelected = currentRoute == AniLabRoutes.ROUTE_SEARCH,
                                        onClick = { navController.navigate(AniLabRoutes.ROUTE_SEARCH) }
                                    ),
                                    TvRailDestination(
                                        key = "schedule",
                                        label = "Schedule",
                                        iconRes = R.drawable.ic_calendar,
                                        testTag = "nav_schedule",
                                        isSelected = currentRoute == AniLabRoutes.ROUTE_SCHEDULE,
                                        onClick = { navigateToTopLevel(AniLabRoutes.ROUTE_SCHEDULE) }
                                    ),
                                    TvRailDestination(
                                        key = "my_list",
                                        label = "My List",
                                        iconRes = R.drawable.ic_my_list,
                                        testTag = "nav_my_list",
                                        isSelected = currentRoute == AniLabRoutes.ROUTE_MY_LIST,
                                        onClick = { navigateToTopLevel(AniLabRoutes.ROUTE_MY_LIST) }
                                    ),
                                    TvRailDestination(
                                        key = "notifications",
                                        label = "Alerts",
                                        iconRes = R.drawable.ic_notification,
                                        testTag = "nav_notifications",
                                        isSelected = currentRoute == AniLabRoutes.ROUTE_NOTIFICATIONS,
                                        onClick = { navController.navigate(AniLabRoutes.ROUTE_NOTIFICATIONS) }
                                    )
                                )
                            }
                            TvCinemaNavigationRail(
                                destinations = tvDestinations,
                                displayName = prefs.commentAvatarName.ifBlank { prefs.displayName },
                                avatarUrl = prefs.commentAvatarUrl,
                                isProfileSelected = currentRoute == AniLabRoutes.ROUTE_PROFILE,
                                onLogoClick = { navigateToTopLevel(AniLabRoutes.ROUTE_HOME) },
                                onProfileClick = { navigateToTopLevel(AniLabRoutes.ROUTE_PROFILE) }
                            )
                        } else {
                            NavigationRail(
                                containerColor = AniLabSurface,
                                contentColor = AniLabTextPrimary,
                                modifier = Modifier.fillMaxHeight()
                            ) {
                                TopLevelTabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    val tint = if (selected) AniLabRed else AniLabTextMuted
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateToTopLevel(tab.route) },
                                        icon = {
                                            Image(
                                                painter = painterResource(id = tab.iconRes),
                                                contentDescription = tab.label,
                                                modifier = Modifier.size(22.dp),
                                                colorFilter = ColorFilter.tint(tint)
                                            )
                                        },
                                        label = { Text(tab.label, maxLines = 1) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = AniLabRed,
                                            selectedTextColor = AniLabRed,
                                            indicatorColor = AniLabRedOpacity,
                                            unselectedIconColor = AniLabTextMuted,
                                            unselectedTextColor = AniLabTextMuted
                                        ),
                                        modifier = Modifier
                                            .tvFocusGlow(
                                                shape = RoundedCornerShape(14.dp),
                                                glowColor = AniLabRed,
                                                focusedScale = 1.06f,
                                                borderWidth = 2.dp
                                            )
                                            .testTag(tab.testTag)
                                    )
                                }
                            }
                        }
                    }

                    val effectiveNavAnim = if (reduceAnimations) ScreenTransitionStyle.NONE else screenTransitionStyle
                    val activeMorphStyle = if (reduceAnimations) MorphStyle.OFF else morphStyle
                    val isMorphNav = activeMorphStyle != MorphStyle.OFF
                    val skipLiquidShader = currentRoute?.startsWith("player") == true ||
                        currentRoute == AniLabRoutes.ROUTE_SPLASH
                    val isMorphTargetReady = visibleEntries.size <= 1 &&
                        visibleEntries.lastOrNull()?.destination?.route == currentRoute
                    LiquidScreenMorphContainer(
                        routeKey = currentRoute,
                        morphStyle = activeMorphStyle,
                        enabled = isMorphNav,
                        isTargetReady = isMorphTargetReady,
                        skipShaderForRoute = skipLiquidShader,
                        intensity = morphIntensity,
                        durationMs = morphDurationMs,
                        showEdgeGlow = morphEdgeGlowEnabled,
                        disabledPages = morphDisabledPages,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = AniLabRoutes.ROUTE_SPLASH,
                            enterTransition = {
                                if (isMorphNav) {
                                    EnterTransition.None
                                } else {
                                    when (effectiveNavAnim) {
                                        ScreenTransitionStyle.NONE -> EnterTransition.None
                                        ScreenTransitionStyle.FADE_ONLY -> fadeIn(animationSpec = tween(120))
                                        ScreenTransitionStyle.SLIDE_AND_FADE -> {
                                            val from = initialState.destination.route
                                            val to = targetState.destination.route
                                            val isTabSwitch = from in TopLevelRouteSet && to in TopLevelRouteSet
                                            when {
                                                isTabSwitch -> fadeIn(animationSpec = tween(135))
                                                (from == AniLabRoutes.ROUTE_WELCOME || from == AniLabRoutes.ROUTE_LOGIN) &&
                                                    to == AniLabRoutes.ROUTE_HOME ->
                                                    fadeIn(animationSpec = tween(150, easing = DantotsuOvershootEasing))
                                                from == AniLabRoutes.ROUTE_SPLASH && to == AniLabRoutes.ROUTE_WELCOME ->
                                                    fadeIn(animationSpec = tween(150, easing = DantotsuOvershootEasing))
                                                else ->
                                                    fadeIn(animationSpec = tween(160, easing = DantotsuOvershootEasing)) +
                                                        slideInHorizontally(
                                                            animationSpec = tween(160, easing = DantotsuOvershootEasing),
                                                            initialOffsetX = { it / 16 }
                                                        )
                                            }
                                        }
                                    }
                                }
                            },
                            exitTransition = {
                                if (isMorphNav) {
                                    ExitTransition.None
                                } else {
                                    when (effectiveNavAnim) {
                                        ScreenTransitionStyle.NONE -> ExitTransition.None
                                        ScreenTransitionStyle.FADE_ONLY -> fadeOut(animationSpec = tween(90))
                                        ScreenTransitionStyle.SLIDE_AND_FADE -> {
                                            val from = initialState.destination.route
                                            val to = targetState.destination.route
                                            val isTabSwitch = from in TopLevelRouteSet && to in TopLevelRouteSet
                                            when {
                                                isTabSwitch -> fadeOut(animationSpec = tween(90))
                                                (from == AniLabRoutes.ROUTE_WELCOME || from == AniLabRoutes.ROUTE_LOGIN) &&
                                                    to == AniLabRoutes.ROUTE_HOME ->
                                                    fadeOut(animationSpec = tween(100))
                                                else -> ExitTransition.None
                                            }
                                        }
                                    }
                                }
                            },
                            popEnterTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                val isDetailToHome = from?.startsWith("detail") == true && to == AniLabRoutes.ROUTE_HOME
                                if (isMorphNav || isDetailToHome) {
                                    EnterTransition.None
                                } else {
                                    when (effectiveNavAnim) {
                                        ScreenTransitionStyle.NONE -> EnterTransition.None
                                        ScreenTransitionStyle.FADE_ONLY -> fadeIn(animationSpec = tween(120))
                                        ScreenTransitionStyle.SLIDE_AND_FADE -> {
                                            if (from in TopLevelRouteSet && to in TopLevelRouteSet) {
                                                fadeIn(animationSpec = tween(135))
                                            } else {
                                                EnterTransition.None
                                            }
                                        }
                                    }
                                }
                            },
                            popExitTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                val isDetailToHome = from?.startsWith("detail") == true && to == AniLabRoutes.ROUTE_HOME
                                if (isMorphNav || isDetailToHome) {
                                    ExitTransition.None
                                } else {
                                    when (effectiveNavAnim) {
                                        ScreenTransitionStyle.NONE -> ExitTransition.None
                                        ScreenTransitionStyle.FADE_ONLY -> fadeOut(animationSpec = tween(90))
                                        ScreenTransitionStyle.SLIDE_AND_FADE ->
                                            fadeOut(animationSpec = tween(120)) +
                                                slideOutHorizontally(
                                                    animationSpec = tween(120),
                                                    targetOffsetX = { it / 16 }
                                                )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                        composable(AniLabRoutes.ROUTE_SPLASH) {
                            SplashScreen(
                                isGateReady = remoteGate != null,
                                onFinished = {
                                    scope.launch {
                                        val completedOnboarding = repository.hasCompletedOnboarding()
                                        val targetRoute = if (completedOnboarding) {
                                            pendingPostSplashHomeSkeleton = true
                                            AniLabRoutes.ROUTE_HOME
                                        } else {
                                            AniLabRoutes.ROUTE_WELCOME
                                        }
                                        navController.navigate(targetRoute) {
                                            popUpTo(AniLabRoutes.ROUTE_SPLASH) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        composable(AniLabRoutes.ROUTE_WELCOME) {
                            WelcomeScreen(
                                onSignInClick = {
                                    navController.navigate(AniLabRoutes.ROUTE_LOGIN)
                                },
                                onWatchNowClick = {
                                    navController.navigate(AniLabRoutes.ROUTE_HOME) {
                                        popUpTo(AniLabRoutes.ROUTE_WELCOME) { inclusive = true }
                                    }
                                    scope.launch(Dispatchers.IO) {
                                        delay(350L)
                                        repository.setOnboardingCompleted(true)
                                        repository.setSignedIn(false)
                                    }
                                },
                                onGoToDownloads = {
                                    viewingDownloadsDuringGate = true
                                    navigateToDownloads()
                                }
                            )
                        }

                        composable(AniLabRoutes.ROUTE_LOGIN) {
                            LoginLandingScreen(
                                onBack = { navController.popBackStack() },
                                onSignedIn = { name, email ->
                                    scope.launch {
                                        repository.setOnboardingCompleted(true)
                                        repository.setSignedIn(true, name, email)
                                        navController.navigate(AniLabRoutes.ROUTE_HOME) {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        composable(AniLabRoutes.ROUTE_HOME) {
                            val vm: HomeViewModel = viewModel(
                                factory = AniLabViewModelFactory(repository)
                            )
                            val onAnimeClick = remember(navController) {
                                { animeId: String -> navController.navigate(AniLabRoutes.detail(animeId)) }
                            }
                            val onWatchClick = remember(navController) {
                                { animeId: String, ep: Int ->
                                    navController.navigate(AniLabRoutes.player(animeId, ep, fromContinue = true))
                                }
                            }
                            val onSeeAllClick = remember(navController) {
                                { title: String, sectionKey: String ->
                                    navController.navigate(AniLabRoutes.categoryDetail(title, sectionKey))
                                }
                            }
                            val onSearchClick = remember(navController) {
                                { navController.navigate(AniLabRoutes.ROUTE_SEARCH) }
                            }
                            val onNotificationsClick = remember(navController) {
                                {
                                    navController.navigate(AniLabRoutes.ROUTE_NOTIFICATIONS) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                            val onPostSplashSkeletonDone = remember {
                                { pendingPostSplashHomeSkeleton = false }
                            }
                            HomeScreen(
                                viewModel = vm,
                                onAnimeClick = onAnimeClick,
                                onWatchClick = onWatchClick,
                                onSeeAllClick = onSeeAllClick,
                                onSearchClick = onSearchClick,
                                onNotificationsClick = onNotificationsClick,
                                showPostSplashSkeleton = pendingPostSplashHomeSkeleton,
                                onPostSplashSkeletonFinished = onPostSplashSkeletonDone
                            )
                        }

                        composable(AniLabRoutes.ROUTE_SCHEDULE) {
                            val vm: ScheduleViewModel = viewModel(
                                factory = AniLabViewModelFactory(repository)
                            )
                            val watchlistEntries by repository.watchlistFlow.collectAsStateWithLifecycle(initialValue = emptyList())
                            val watchlistIds = remember(watchlistEntries) { watchlistEntries.map { it.animeId }.toSet() }
                            val onToggleWatchlist = remember(scope, repository) {
                                { anime: com.example.data.model.AnimeItem, currentlyInList: Boolean ->
                                    scope.launch {
                                        if (currentlyInList) {
                                            repository.removeFromWatchlist(anime.id)
                                        } else {
                                            repository.setWatchlistStatus(anime, WatchlistStatus.PLAN_TO_WATCH)
                                        }
                                    }
                                    Unit
                                }
                            }
                            val onAnimeClick = remember(navController) {
                                { animeId: String -> navController.navigate(AniLabRoutes.detail(animeId)) }
                            }
                            val onWatchClick = remember(navController) {
                                { animeId: String, ep: Int ->
                                    navController.navigate(AniLabRoutes.player(animeId, ep, fromContinue = true))
                                }
                            }
                            val onSearchClick = remember(navController) {
                                { navController.navigate(AniLabRoutes.ROUTE_SEARCH) }
                            }
                            ScheduleScreen(
                                viewModel = vm,
                                watchlistIds = watchlistIds,
                                onToggleWatchlist = onToggleWatchlist,
                                onAnimeClick = onAnimeClick,
                                onWatchClick = onWatchClick,
                                onSearchClick = onSearchClick
                            )
                        }

                        composable(AniLabRoutes.ROUTE_MY_LIST) {
                            val vm: MyListViewModel = viewModel(
                                factory = AniLabViewModelFactory(repository)
                            )
                            val onAnimeClick = remember(navController) {
                                { animeId: String -> navController.navigate(AniLabRoutes.detail(animeId)) }
                            }
                            val onWatchClick = remember(navController) {
                                { animeId: String, ep: Int ->
                                    navController.navigate(AniLabRoutes.player(animeId, ep, fromContinue = true))
                                }
                            }
                            val onWatchDownloadClick = remember(navController) {
                                { animeId: String, ep: Int ->
                                    navController.navigate(AniLabRoutes.player(animeId, ep, fromDownloads = true))
                                }
                            }
                            val onSearchClick = remember(navController) {
                                { navController.navigate(AniLabRoutes.ROUTE_SEARCH) }
                            }
                            MyListScreen(
                                viewModel = vm,
                                onAnimeClick = onAnimeClick,
                                onWatchClick = onWatchClick,
                                onWatchDownloadClick = onWatchDownloadClick,
                                onSearchClick = onSearchClick,
                                onExploreClick = onSearchClick,
                                requestedTab = requestedMyListTab,
                                onRequestedTabConsumed = { requestedMyListTab = null }
                            )
                        }

                        composable(AniLabRoutes.ROUTE_PROFILE) {
                            val vm: ProfileViewModel = viewModel(
                                factory = AniLabViewModelFactory(repository)
                            )
                            val onNotificationsClick = remember(navController) {
                                {
                                    navController.navigate(AniLabRoutes.ROUTE_NOTIFICATIONS) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                            ProfileScreen(
                                viewModel = vm,
                                onNotificationsClick = onNotificationsClick,
                                onGenreClick = { genre ->
                                    navController.navigate(AniLabRoutes.explore(genre))
                                },
                                onSubScreenChanged = { inSub ->
                                    isProfileInSubScreen = inSub
                                }
                            )
                        }

                        composable(AniLabRoutes.ROUTE_SEARCH) {
                            val onBack = remember(navController) { { navController.popBackStack(); Unit } }
                            val onFilterClick = remember(navController) { { navController.navigate(AniLabRoutes.ROUTE_FILTER) } }
                            val onAnimeClick = remember(navController) {
                                { animeId: String -> navController.navigate(AniLabRoutes.detail(animeId)) }
                            }
                            SearchScreen(
                                viewModel = sharedExploreViewModel,
                                onBack = onBack,
                                onFilterClick = onFilterClick,
                                onAnimeClick = onAnimeClick
                            )
                        }

                        composable(AniLabRoutes.ROUTE_FILTER) {
                            FilterScreen(
                                viewModel = sharedExploreViewModel,
                                onBack = { navController.popBackStack() },
                                onApply = {
                                    navController.navigate(AniLabRoutes.explore()) {
                                        popUpTo(AniLabRoutes.ROUTE_FILTER) { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable(
                            route = AniLabRoutes.ROUTE_EXPLORE_WITH_GENRE,
                            arguments = listOf(
                                navArgument("genre") {
                                    type = NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                }
                            )
                        ) { entry ->
                            val genre = entry.arguments?.getString("genre")?.let { raw ->
                                if (raw.contains('%')) android.net.Uri.decode(raw) else raw
                            }
                            val targetVm: ExploreViewModel = if (!genre.isNullOrBlank()) {
                                viewModel(
                                    key = "genre_$genre",
                                    factory = AniLabViewModelFactory(repository, initialGenre = genre)
                                )
                            } else {
                                sharedExploreViewModel
                            }
                            ExploreScreen(
                                viewModel = targetVm,
                                title = genre?.takeIf { it.isNotBlank() } ?: "Filter",
                                onBack = { navController.popBackStack() },
                                onFilterClick = if (genre.isNullOrBlank()) {
                                    { navController.navigate(AniLabRoutes.ROUTE_FILTER) }
                                } else {
                                    null
                                },
                                onSearchClick = {
                                    navController.navigate(AniLabRoutes.ROUTE_SEARCH) {
                                        launchSingleTop = true
                                    }
                                },
                                onAnimeClick = { animeId ->
                                    navController.navigate(AniLabRoutes.detail(animeId))
                                }
                            )
                        }

                        composable(
                            route = AniLabRoutes.ROUTE_CATEGORY_DETAIL,
                            arguments = listOf(
                                navArgument("title") { type = NavType.StringType },
                                navArgument("sectionKey") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val title = entry.arguments?.getString("title") ?: "Anime"
                            val sectionKey = entry.arguments?.getString("sectionKey") ?: "trending"
                            val catVm: ExploreViewModel = viewModel(
                                key = "cat_$sectionKey",
                                factory = AniLabViewModelFactory(
                                    repository = repository,
                                    initialSectionKey = sectionKey
                                )
                            )
                            ExploreScreen(
                                viewModel = catVm,
                                title = title,
                                onBack = { navController.popBackStack() },
                                onFilterClick = null,
                                onSearchClick = {
                                    navController.navigate(AniLabRoutes.ROUTE_SEARCH)
                                },
                                gridColumns = 2,
                                onAnimeClick = { animeId ->
                                    navController.navigate(AniLabRoutes.detail(animeId))
                                }
                            )
                        }

                        composable(AniLabRoutes.ROUTE_NOTIFICATIONS) {
                            val vm: NotificationsViewModel = viewModel(
                                factory = AniLabViewModelFactory(repository)
                            )
                            NotificationsScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                                onAnimeClick = { animeId ->
                                    navController.navigate(AniLabRoutes.detail(animeId))
                                }
                            )
                        }

                        composable(
                            route = AniLabRoutes.ROUTE_DETAIL,
                            arguments = listOf(navArgument("animeId") { type = NavType.StringType })
                        ) { entry ->
                            val animeId = entry.arguments?.getString("animeId").orEmpty()
                            val vm: DetailViewModel = viewModel(
                                factory = AniLabViewModelFactory(repository, animeId = animeId)
                            )
                            DetailScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                                onPlayEpisode = { id, ep ->
                                    navController.navigate(AniLabRoutes.player(id, ep))
                                },
                                onRelatedAnimeClick = { relatedId ->
                                    navController.navigate(AniLabRoutes.detail(relatedId))
                                },
                                onGenreClick = { genre ->
                                    navController.navigate(AniLabRoutes.explore(genre))
                                }
                            )
                        }

                        composable(
                            route = AniLabRoutes.ROUTE_PLAYER,
                            arguments = listOf(
                                navArgument("animeId") { type = NavType.StringType },
                                navArgument("episodeNumber") { type = NavType.IntType },
                                navArgument("fromDownloads") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                },
                                navArgument("fromContinue") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                }
                            )
                        ) { entry ->
                            val animeId = entry.arguments?.getString("animeId").orEmpty()
                            val episodeNumber = entry.arguments?.getInt("episodeNumber") ?: 1
                            val fromDownloads = entry.arguments?.getBoolean("fromDownloads") ?: false
                            val fromContinue = entry.arguments?.getBoolean("fromContinue") ?: false
                            val vm: PlayerViewModel = viewModel(
                                factory = AniLabViewModelFactory(
                                    repository = repository,
                                    animeId = animeId,
                                    episodeNumber = episodeNumber,
                                    fromDownloads = fromDownloads,
                                    fromContinue = fromContinue
                                )
                            )
                            PlayerScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() },
                                onAnimeCardClick = { targetId ->
                                    navController.navigate(AniLabRoutes.detail(targetId))
                                }
                            )
                        }
                    }
                    }
                }

                val effectiveBottomAnim = if (reduceAnimations) BottomChromeAnimStyle.NONE else bottomChromeAnimStyle
                var lastContinueProgress by remember { mutableStateOf<WatchProgressEntity?>(null) }
                if (activeContinueProgress != null) {
                    lastContinueProgress = activeContinueProgress
                }
                LaunchedEffect(showBottomChrome, activeContinueProgress?.animeId, activeContinueProgress?.episodeNumber) {
                    AniLabDiagnosticLogger.recordUiAnimationEvent(
                        "CONTINUE_EP_BAR",
                        "chrome=$showBottomChrome hasContinue=${activeContinueProgress != null} style=${effectiveBottomAnim.tag}"
                    )
                }

                // Overlaid bottom chrome with configurable slide+fade / fade / instant animation
                AnimatedVisibility(
                    visible = showBottomChrome && !useRail,
                    enter = when (effectiveBottomAnim) {
                        BottomChromeAnimStyle.NONE -> EnterTransition.None
                        BottomChromeAnimStyle.FADE_ONLY -> fadeIn(animationSpec = tween(160))
                        BottomChromeAnimStyle.SLIDE_AND_FADE ->
                            fadeIn(animationSpec = tween(180)) +
                                slideInVertically(
                                    animationSpec = tween(220, easing = DantotsuOvershootEasing),
                                    initialOffsetY = { it / 2 }
                                )
                    },
                    exit = when (effectiveBottomAnim) {
                        BottomChromeAnimStyle.NONE -> ExitTransition.None
                        BottomChromeAnimStyle.FADE_ONLY -> fadeOut(animationSpec = tween(120))
                        BottomChromeAnimStyle.SLIDE_AND_FADE ->
                            fadeOut(animationSpec = tween(140)) +
                                slideOutVertically(
                                    animationSpec = tween(160),
                                    targetOffsetY = { it / 2 }
                                )
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AnimatedVisibility(
                            visible = activeContinueProgress != null,
                            enter = when (effectiveBottomAnim) {
                                BottomChromeAnimStyle.NONE -> EnterTransition.None
                                BottomChromeAnimStyle.FADE_ONLY -> fadeIn(animationSpec = tween(120))
                                BottomChromeAnimStyle.SLIDE_AND_FADE ->
                                    fadeIn(animationSpec = tween(140)) +
                                        slideInVertically(
                                            animationSpec = tween(160, easing = DantotsuOvershootEasing),
                                            initialOffsetY = { it / 2 }
                                        )
                            },
                            exit = when (effectiveBottomAnim) {
                                BottomChromeAnimStyle.NONE -> ExitTransition.None
                                BottomChromeAnimStyle.FADE_ONLY -> fadeOut(animationSpec = tween(90))
                                BottomChromeAnimStyle.SLIDE_AND_FADE ->
                                    fadeOut(animationSpec = tween(110)) +
                                        slideOutVertically(
                                            animationSpec = tween(120),
                                            targetOffsetY = { it / 2 }
                                        )
                            }
                        ) {
                            lastContinueProgress?.let { progress ->
                                val progressKey = "${progress.animeId}_${progress.episodeNumber}"
                                val onContinue = remember(navController, progress.animeId, progress.episodeNumber) {
                                    {
                                        navController.navigate(
                                            AniLabRoutes.player(
                                                progress.animeId,
                                                progress.episodeNumber,
                                                fromContinue = true
                                            )
                                        )
                                    }
                                }
                                val onDismiss = remember(progressKey) {
                                    { dismissedProgressId = progressKey }
                                }
                                FloatingContinueBar(
                                    progress = progress,
                                    onContinueClick = onContinue,
                                    onDismissClick = onDismiss
                                )
                            }
                        }

                        HorizontalDivider(color = AniLabBorder, thickness = 0.6.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AniLabBottomMenu)
                                .navigationBarsPadding()
                                .height(62.dp),
                            horizontalArrangement = Arrangement.SpaceAround,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TopLevelTabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                val tint = if (selected) AniLabRed else AniLabTextMuted
                                val iconScale = if (reduceAnimations) {
                                    1f
                                } else {
                                    val anim by animateFloatAsState(
                                        targetValue = if (selected) 1.1f else 1f,
                                        animationSpec = tween(200, easing = DantotsuOvershootEasing),
                                        label = "nav_icon_scale_${tab.route}"
                                    )
                                    anim
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable { navigateToTopLevel(tab.route) }
                                        .testTag(tab.testTag),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Image(
                                        painter = painterResource(id = tab.iconRes),
                                        contentDescription = tab.label,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .graphicsLayer {
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            },
                                        colorFilter = ColorFilter.tint(tint)
                                    )
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = tint,
                                        maxLines = 1,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Remote Gate (Couldn't load / Updater) rendered above NavHost while permitting offline Downloads
                if (showBlockedOverlay) {
                    AnilabCouldntLoadScreen(
                        onRetry = {
                            scope.launch {
                                repository.evaluateStartupGate(forceRefresh = true)
                            }
                        },
                        onGoToDownloads = {
                            viewingDownloadsDuringGate = true
                            navigateToDownloads()
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (showUpdateOverlay && allowedGate != null) {
                    AnilabUpdatePrompt(
                        gate = allowedGate,
                        onGoToDownloads = {
                            viewingDownloadsDuringGate = true
                            navigateToDownloads()
                        },
                        onDismissOptional = {
                            dismissedOptionalUpdate = true
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                activeAnnouncement?.let { announcement ->
                    if (!showBlockedOverlay && !showUpdateOverlay && currentRoute == AniLabRoutes.ROUTE_HOME) {
                        AnilabAnnouncementDialog(
                            announcement = announcement,
                            onDismiss = { activeAnnouncement = null }
                        )
                    }
                }

                if (hasUnreadCrash && currentRoute != null && currentRoute != AniLabRoutes.ROUTE_SPLASH) {
                    val crashExcerpt = remember(hasUnreadCrash) { AniLabCrashReporter.getLatestCrashExcerpt() }
                    CrashDetectedDialog(
                        excerpt = crashExcerpt,
                        onViewFullLog = {
                            AniLabCrashReporter.markCrashRead()
                            showLaunchCrashViewer = true
                        },
                        onShareLog = {
                            val shareText = AniLabCrashReporter.buildShareableCrashText()
                            AniLabCrashReporter.markCrashRead()
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "AniLab Crash Report")
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(intent, "Share Crash Report"))
                            }
                        },
                        onDismiss = { AniLabCrashReporter.markCrashRead() }
                    )
                }

                if (showLaunchCrashViewer) {
                    DiagnosticLogViewerDialog(
                        initialFile = DiagnosticScreen.CRASH_REPORT.fileName,
                        onDismiss = { showLaunchCrashViewer = false }
                    )
                }

                // 2.5s AniLab-themed Downloading toast shown whenever a download starts anywhere in the app
                AnimatedVisibility(
                    visible = activeDownloadToast != null,
                    enter = if (reduceAnimations) {
                        EnterTransition.None
                    } else {
                        fadeIn(animationSpec = tween(180)) +
                            slideInVertically(
                                animationSpec = tween(220, easing = DantotsuOvershootEasing),
                                initialOffsetY = { -it / 2 }
                            )
                    },
                    exit = if (reduceAnimations) ExitTransition.None else fadeOut(animationSpec = tween(180)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 12.dp, start = 20.dp, end = 20.dp)
                ) {
                    activeDownloadToast?.let { toast ->
                        DownloadToastBanner(
                            event = toast,
                            onClick = {
                                activeDownloadToast = null
                                navigateToDownloads()
                            }
                        )
                    }
                }

                CloudflareChallengeHost()
                AnilifeResolverHosts()
            }
        }
    }
    }
}

@Composable
internal fun DownloadToastBanner(
    event: DownloadToastEvent,
    onClick: () -> Unit = {}
) {
    Surface(
        onClick = onClick,
        color = AniLabDialog,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, AniLabRed.copy(alpha = 0.85f)),
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusGlow(shape = RoundedCornerShape(14.dp), glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
            .testTag("download_started_toast")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(AniLabRedOpacity),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_download_fill),
                    contentDescription = "Downloading",
                    modifier = Modifier.size(18.dp),
                    colorFilter = ColorFilter.tint(AniLabRed)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (event.subtitle.isNotBlank()) {
                    Text(
                        text = event.subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = AniLabTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "View",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = AniLabRed
            )
            Spacer(modifier = Modifier.width(4.dp))
            Image(
                painter = painterResource(id = R.drawable.ic_arrow_right),
                contentDescription = "Open Downloads",
                modifier = Modifier.size(14.dp),
                colorFilter = ColorFilter.tint(AniLabRed)
            )
        }
    }
}
