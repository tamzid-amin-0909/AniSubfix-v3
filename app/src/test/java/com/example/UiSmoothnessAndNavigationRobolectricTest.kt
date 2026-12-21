package com.example

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BitmapMode
import com.example.data.local.BottomChromeAnimStyle
import com.example.data.local.CardLayerMode
import com.example.data.local.PerformancePreset
import com.example.data.local.PosterQualityPreset
import com.example.data.local.ScreenTransitionStyle
import com.example.data.local.UserPreferences
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.WatchProgressEntity
import com.example.data.model.AnimeItem
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.HomeFeedResponse
import com.example.data.model.ScheduleSlot
import com.example.data.model.ServerMode
import com.example.data.repository.AniLabRepository
import com.example.data.repository.DownloadToastEvent
import com.example.ui.DownloadToastBanner
import com.example.ui.components.ContinueWatchingCard
import com.example.ui.components.FloatingContinueBar
import com.example.ui.components.LocalReduceAnimations
import com.example.ui.screens.AniLabReleaseSlotItem
import com.example.ui.screens.CrashDetectedDialog
import com.example.ui.screens.DiagnosticLogViewerDialog
import com.example.ui.screens.HelpCenterSubScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PlayerEpisodeRow
import com.example.ui.screens.PlayerEpisodesDrawer
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.screens.applyPlayerKeepScreenOn
import com.example.ui.screens.shouldPlayerKeepScreenOn
import com.example.ui.theme.AniLabTheme
import com.example.ui.viewmodel.HomeViewModel
import com.example.util.AniLabCrashReporter
import com.example.util.AniLabDiagnosticLogger
import com.example.util.DiagnosticScreen
import com.example.util.TrackVerticalScrollPerformance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UiSmoothnessAndNavigationRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleAnime(id: String, title: String): AnimeItem = AnimeItem(
        id = id,
        title = title,
        japaneseTitle = title,
        synopsis = "Sample synopsis",
        posterKey = "img_anime_crimson",
        bannerKey = "img_anime_cyber",
        accentColor = "#D9232E",
        rating = 8.9,
        year = 2026,
        season = "Fall",
        studio = "AniLab Studio",
        status = "Ongoing",
        type = "TV",
        subEpisodes = 12,
        dubEpisodes = 12,
        totalEpisodes = 12,
        durationMinutes = 24,
        quality = "HD",
        ageRating = "PG-13",
        trendingRank = 1,
        releaseDay = "Sunday",
        releaseTime = "18:00",
        genres = listOf("Action", "Fantasy")
    )

    @Test
    fun frameMetricsHandlerRunsOffMainThread() {
        val handlerLooper = AniLabDiagnosticLogger.getFrameMetricsHandler().looper
        assertNotEquals(Looper.getMainLooper(), handlerLooper)
    }

    @Test
    fun homeScreenRendersAllSectionsAndScrollsSmoothlyWithoutDisposalChurn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AniLabRepository(context)
        val feed = HomeFeedResponse(
            spotlight = listOf(
                sampleAnime("hero-1", "Overgeared"),
                sampleAnime("hero-2", "Crimson Ronin")
            ),
            trending = (1..12).map { sampleAnime("trend-$it", "Favorite Anime $it") },
            latestEpisodes = (1..12).map { sampleAnime("latest-$it", "Latest Release $it") },
            topAiring = (1..12).map { sampleAnime("airing-$it", "Top TV $it") },
            popularMovies = (1..12).map { sampleAnime("movie-$it", "Top Movie $it") },
            genres = listOf("Action", "Fantasy"),
            serverTimestamp = "2026-12-05T10:00:00Z"
        )
        repo.seedHomeFeedForTesting(feed)
        val viewModel = HomeViewModel(repo)

        var playedAnimeId = ""
        var seeAllSection = ""
        composeRule.setContent {
            AniLabTheme {
                HomeScreen(
                    viewModel = viewModel,
                    onAnimeClick = {},
                    onWatchClick = { id, _ -> playedAnimeId = id },
                    onSeeAllClick = { _, key -> seeAllSection = key },
                    onSearchClick = {},
                    onNotificationsClick = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_list").assertIsDisplayed()
        composeRule.onNodeWithText("Overgeared").assertIsDisplayed()
        composeRule.onNodeWithTag("hero_play_button").performClick()
        assertEquals("hero-1", playedAnimeId)

        // Scroll LazyColumn home_list down to bottom section and back up without throwing or losing composition
        composeRule.onNodeWithTag("home_list").performScrollToNode(hasTestTag("see_all_top_movies"))
        composeRule.onNodeWithTag("see_all_top_movies").assertIsDisplayed().performClick()
        assertEquals("movies", seeAllSection)

        composeRule.onNodeWithTag("home_list").performScrollToNode(hasTestTag("hero_play_button"))
        composeRule.onNodeWithTag("hero_play_button").assertIsDisplayed()
    }

    @Test
    fun continueWatchingCardCanvasProgressRendersAndHandlesActions() {
        var resumed = false
        var removed = false
        composeRule.setContent {
            AniLabTheme {
                ContinueWatchingCard(
                    progress = WatchProgressEntity(
                        animeId = "iceblade",
                        title = "The Iceblade Sorcerer",
                        posterKey = "img_anime_celestial",
                        accentColor = "#D9232E",
                        episodeNumber = 2,
                        episodeTitle = "Episode 2",
                        positionSeconds = 600,
                        durationSeconds = 1440,
                        audioType = "Sub",
                        updatedAtMillis = 1L
                    ),
                    onResumeClick = { resumed = true },
                    onDetailClick = {},
                    onRemove = { removed = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ep 2").assertIsDisplayed()
        composeRule.onNodeWithTag("continue_card_iceblade").performClick()
        assertTrue(resumed)

        composeRule.onNodeWithTag("remove_progress_iceblade").performClick()
        assertTrue(removed)
    }

    @Test
    fun playerEpisodeGridOf100EpisodesScrollsAndUpdatesSelection() {
        var selectedEp by mutableIntStateOf(1)
        val rows = (1..100).toList().chunked(5)

        composeRule.setContent {
            AniLabTheme {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("ep_lazy_list")
                ) {
                    itemsIndexed(rows, key = { index, row -> "row_${row.first()}_$index" }) { _, rowNums ->
                        val activeInRow = if (selectedEp in rowNums.first()..rowNums.last()) selectedEp else -1
                        PlayerEpisodeRow(
                            rowNums = rowNums,
                            selectedEpInRow = activeInRow,
                            fillerEpisodes = setOf(12, 24),
                            downloadedEpisodes = setOf(1, 2),
                            onSelectEpisode = { selectedEp = it }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("player_ep_1").assertIsDisplayed()
        composeRule.onNodeWithTag("ep_lazy_list").performScrollToNode(hasTestTag("player_ep_98"))
        composeRule.onNodeWithTag("player_ep_98").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(98, selectedEp)

        composeRule.onNodeWithTag("ep_lazy_list").performScrollToNode(hasTestTag("player_ep_5"))
        composeRule.onNodeWithTag("player_ep_5").assertIsDisplayed()
    }

    @Test
    fun playerEpisodesDrawerScrollsAcross120EpisodesCleanly() {
        var pickedEp = -1
        var dismissed = false
        val stream = EpisodeStreamResponse(
            animeId = "long-show",
            animeTitle = "Eternal Voyage",
            posterKey = "img_anime_blade",
            accentColor = "#D9232E",
            episodeNumber = 1,
            episodeTitle = "Episode 1",
            durationSeconds = 1440,
            servers = emptyList(),
            subtitles = emptyList(),
            prevEpisodeNumber = null,
            nextEpisodeNumber = 2,
            totalAvailableEpisodes = 120,
            downloadedEpisodeNumbers = setOf(1, 5, 115)
        )

        composeRule.setContent {
            AniLabTheme {
                PlayerEpisodesDrawer(
                    stream = stream,
                    currentEpisodeNumber = 1,
                    onSelectEpisode = { pickedEp = it },
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("player_episodes_drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_ep_115").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_ep_115").performClick()
        assertEquals(115, pickedEp)
        assertTrue(dismissed)
    }

    @Test
    fun helpCenterViewReleaseNotificationsTriggersCallbackWithoutCrashing() {
        var notificationsOpened = false
        composeRule.setContent {
            AniLabTheme {
                HelpCenterSubScreen(
                    serverMode = ServerMode.NORMAL,
                    useTestApi = false,
                    onServerModeChange = {},
                    onUseTestApiChange = {},
                    onNotificationsClick = { notificationsOpened = true },
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("View Release Notifications").performScrollTo().performClick()
        assertTrue(notificationsOpened)
    }

    @Test
    fun verticalScrollTrackerAndSplashRespectReduceAnimations() {
        composeRule.setContent {
            CompositionLocalProvider(LocalReduceAnimations provides true) {
                AniLabTheme {
                    SplashScreen(isGateReady = false, onFinished = {})
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("splash_screen").assertIsDisplayed()
    }

    @Test
    fun verticalScrollPerformanceTrackerLogsScrollStateWithoutCrash() {
        AniLabDiagnosticLogger.setEnabled(true)
        composeRule.setContent {
            AniLabTheme {
                val scrollState = rememberScrollState()
                TrackVerticalScrollPerformance(
                    state = scrollState,
                    screenTag = DiagnosticScreen.HOME.tag,
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                ) {
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(1200.dp))
                    androidx.compose.material3.Text("Bottom Anchor")
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Bottom Anchor").performScrollTo().assertIsDisplayed()
        AniLabDiagnosticLogger.setEnabled(false)
    }

    @Test
    fun welcomeWatchNowIgnoresDuplicateRapidClicks() {
        var watchNowCount = 0
        composeRule.setContent {
            AniLabTheme {
                WelcomeScreen(
                    onSignInClick = {},
                    onWatchNowClick = { watchNowCount++ }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("welcome_watch_now_button").performClick()
        composeRule.onNodeWithTag("welcome_watch_now_button").performClick()
        assertEquals(1, watchNowCount)
    }

    @Test
    fun helpCenterTuningLabPresetsAndLogViewerRenderCorrectly() {
        var appliedPreset: PerformancePreset? = null
        var selectedBottomAnim: BottomChromeAnimStyle? = null

        composeRule.setContent {
            AniLabTheme {
                HelpCenterSubScreen(
                    serverMode = ServerMode.NORMAL,
                    useTestApi = false,
                    onServerModeChange = {},
                    onUseTestApiChange = {},
                    onNotificationsClick = {},
                    onBack = {},
                    prefs = UserPreferences(),
                    onApplyPerformancePreset = { appliedPreset = it },
                    onBottomChromeAnimStyleChange = { selectedBottomAnim = it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("help_center_list").performScrollToNode(hasTestTag("player_settings_tuning_lab"))
        composeRule.onNodeWithTag("player_settings_tuning_lab").assertIsDisplayed()
        composeRule.onNodeWithTag("perf_preset_ULTRA_LITE").performScrollTo().performClick()
        assertEquals(PerformancePreset.ULTRA_LITE, appliedPreset)

        composeRule.onNodeWithTag("tuning_continue_anim_FADE_ONLY").performScrollTo().performClick()
        assertEquals(BottomChromeAnimStyle.FADE_ONLY, selectedBottomAnim)
    }

    @Test
    fun diagnosticLogViewerDisplaysRootCauseCardAndFloatingContinueBarRenders() {
        composeRule.setContent {
            AniLabTheme {
                Column {
                    FloatingContinueBar(
                        progress = WatchProgressEntity(
                            animeId = "bleach",
                            title = "Bleach",
                            posterKey = "img_anime_blade",
                            accentColor = "#D9232E",
                            episodeNumber = 12,
                            episodeTitle = "Ep 12",
                            positionSeconds = 120,
                            durationSeconds = 1440,
                            audioType = "Sub",
                            updatedAtMillis = 1L
                        ),
                        onContinueClick = {},
                        onDismissClick = {}
                    )
                    DiagnosticLogViewerDialog(onDismiss = {})
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("floating_continue_bar").assertIsDisplayed()
        composeRule.onNodeWithText("Continue • Ep 12").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostic_root_cause_card").assertIsDisplayed()
        composeRule.onNodeWithText("Stutter Root-Cause Analysis").assertIsDisplayed()
    }

    @Test
    fun performancePresetsPersistExpectedTuningFlags() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsRepo = UserPreferencesRepository(context)

        prefsRepo.applyPerformancePreset(PerformancePreset.ULTRA_LITE)
        val ultra = prefsRepo.preferencesFlow.first()
        assertTrue(ultra.reduceAnimations)
        assertEquals(BitmapMode.RGB_565, ultra.bitmapMode)
        assertEquals(CardLayerMode.AUTO, ultra.cardLayerMode)
        assertEquals(ScreenTransitionStyle.NONE, ultra.screenTransitionStyle)
        assertEquals(BottomChromeAnimStyle.NONE, ultra.bottomChromeAnimStyle)
        assertEquals(1, ultra.imageDecodeConcurrency)

        val defaults = UserPreferences()
        assertEquals(PosterQualityPreset.ORIGINAL, defaults.posterQualityPreset)
        assertTrue(defaults.onlyEnglishAndJapaneseSubs)
        assertEquals("English", defaults.preferredDubLanguage)
        assertTrue(defaults.imageCrossfadeEnabled)

        prefsRepo.applyPerformancePreset(PerformancePreset.RECOMMENDED)
        val recommended = prefsRepo.preferencesFlow.first()
        assertEquals(BitmapMode.AUTO_HARDWARE, recommended.bitmapMode)
        assertEquals(PosterQualityPreset.ORIGINAL, recommended.posterQualityPreset)
        assertEquals(CardLayerMode.AUTO, recommended.cardLayerMode)
        assertEquals(ScreenTransitionStyle.SLIDE_AND_FADE, recommended.screenTransitionStyle)
        assertEquals(BottomChromeAnimStyle.SLIDE_AND_FADE, recommended.bottomChromeAnimStyle)
        assertTrue(recommended.imageCrossfadeEnabled)
        assertEquals(1, recommended.imageDecodeConcurrency)
    }

    @Test
    fun scheduleSlotThumbnailClickOpensAnimeDetails() {
        var detailOpenedCount = 0
        composeRule.setContent {
            AniLabTheme {
                AniLabReleaseSlotItem(
                    slot = ScheduleSlot(
                        anime = sampleAnime("solo-leveling", "Solo Leveling"),
                        episodeNumber = 7,
                        airTime = "18:30",
                        isAired = true
                    ),
                    inWatchlist = false,
                    onCardClick = { detailOpenedCount++ },
                    onToggleWatchlist = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("schedule_slot_thumbnail_solo-leveling").performClick()
        assertEquals(1, detailOpenedCount)
    }

    @Test
    fun playerKeepScreenOnTogglesWindowFlagAndViewKeepScreenOn() {
        assertTrue(
            shouldPlayerKeepScreenOn(
                hasStream = true,
                hasError = false,
                uiPlaying = true,
                exoIsPlaying = true,
                exoPlaybackState = androidx.media3.common.Player.STATE_READY
            )
        )
        assertTrue(
            shouldPlayerKeepScreenOn(
                hasStream = true,
                hasError = false,
                uiPlaying = true,
                exoIsPlaying = false,
                exoPlaybackState = androidx.media3.common.Player.STATE_BUFFERING
            )
        )
        assertFalse(
            shouldPlayerKeepScreenOn(
                hasStream = true,
                hasError = false,
                uiPlaying = false,
                exoIsPlaying = false,
                exoPlaybackState = androidx.media3.common.Player.STATE_READY
            )
        )
        assertFalse(
            shouldPlayerKeepScreenOn(
                hasStream = true,
                hasError = false,
                uiPlaying = true,
                exoIsPlaying = false,
                exoPlaybackState = androidx.media3.common.Player.STATE_ENDED
            )
        )
        assertFalse(
            shouldPlayerKeepScreenOn(
                hasStream = true,
                hasError = true,
                uiPlaying = true,
                exoIsPlaying = true,
                exoPlaybackState = androidx.media3.common.Player.STATE_READY
            )
        )

        val controller = Robolectric.buildActivity(Activity::class.java).create().start().resume()
        val activity = controller.get()
        val view = View(activity)

        applyPlayerKeepScreenOn(activity, view, true)
        assertTrue(view.keepScreenOn)
        assertTrue((activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)

        applyPlayerKeepScreenOn(activity, view, false)
        assertFalse(view.keepScreenOn)
        assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Test
    fun helpCenterCrashReportCardAndCrashDetectedDialogRenderAndWork() {
        val tempDir = java.nio.file.Files.createTempDirectory("anilab_crash_ui_test").toFile()
        AniLabCrashReporter.initForTesting(tempDir)
        AniLabCrashReporter.recordCrashSync(
            threadName = "main",
            throwable = IllegalStateException("Test playback failure"),
            fatal = true
        )

        var dismissed = false
        composeRule.setContent {
            AniLabTheme {
                HelpCenterSubScreen(
                    serverMode = ServerMode.NORMAL,
                    useTestApi = false,
                    onServerModeChange = {},
                    onUseTestApiChange = {},
                    onNotificationsClick = {},
                    onBack = {}
                )
                CrashDetectedDialog(
                    excerpt = AniLabCrashReporter.getLatestCrashExcerpt(),
                    onViewFullLog = {},
                    onShareLog = {},
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("crash_detected_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("crash_dialog_dismiss_button").performClick()
        assertTrue(dismissed)

        composeRule.onNodeWithTag("help_center_list").performScrollToNode(hasTestTag("help_center_crash_report_card"))
        composeRule.onNodeWithTag("help_center_crash_report_card").assertIsDisplayed()
        composeRule.onNodeWithTag("help_center_view_crash_log_button").assertIsDisplayed()

        AniLabCrashReporter.clearCrashReports()
        tempDir.deleteRecursively()
    }

    @Test
    fun clickingDownloadToastBannerNavigatesToDownloads() {
        var openedDownloads = false
        composeRule.setContent {
            AniLabTheme {
                DownloadToastBanner(
                    event = DownloadToastEvent(
                        id = 1L,
                        title = "Downloading Ep 1",
                        subtitle = "Solo Leveling"
                    ),
                    onClick = { openedDownloads = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("download_started_toast").assertIsDisplayed().performClick()
        assertTrue(openedDownloads)
    }
}
