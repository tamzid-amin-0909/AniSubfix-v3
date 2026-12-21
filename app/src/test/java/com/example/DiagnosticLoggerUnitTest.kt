package com.example

import com.example.data.local.BitmapMode
import com.example.data.local.PosterQualityPreset
import com.example.data.local.UserPreferences
import com.example.util.AniLabCrashReporter
import com.example.util.AniLabDiagnosticLogger
import com.example.util.AniLabPerfConfig
import com.example.util.DiagnosticScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DiagnosticLoggerUnitTest {

    private lateinit var tempLogDir: File

    @Before
    fun setUp() {
        tempLogDir = Files.createTempDirectory("anilab_diag_test").toFile()
        AniLabDiagnosticLogger.initForTesting(tempLogDir)
        AniLabDiagnosticLogger.clearAllLogs()
        AniLabDiagnosticLogger.setEnabled(true)
        AniLabPerfConfig.update(UserPreferences())
    }

    @After
    fun tearDown() {
        AniLabDiagnosticLogger.setEnabled(false)
        AniLabPerfConfig.update(UserPreferences())
        tempLogDir.deleteRecursively()
    }

    @Test
    fun writesAllScreenLogsAndDetectsFastScrollStutter() {
        AniLabDiagnosticLogger.logHome("HOME_LOAD_OK", "elapsed=45ms spotlight=5")
        AniLabDiagnosticLogger.logSearchResults("SEARCH_RESULTS_UPDATED", "query='bleach' results=12 cols=2")
        AniLabDiagnosticLogger.logSeeAll("SEE_ALL_LOADED", "title=Top TV Series items=24")
        AniLabDiagnosticLogger.logWatchingEpisode("WATCHING_EPISODE_READY", "ep=358 audio=Dub")

        AniLabDiagnosticLogger.updateScrollState(
            screenTag = "HOME_LATEST_ROW",
            screenFile = DiagnosticScreen.HOME.fileName,
            scrolling = true,
            fastScrolling = true,
            velocityDesc = "4200px/s(idx=4)"
        )
        // Unrelated idle carousel should NOT wipe out active HOME_LATEST_ROW scroll state
        AniLabDiagnosticLogger.updateScrollState(
            screenTag = "HOME_TRENDING_ROW",
            screenFile = DiagnosticScreen.HOME.fileName,
            scrolling = false,
            fastScrolling = false,
            velocityDesc = "idle"
        )
        assertTrue(AniLabDiagnosticLogger.isScrolling)
        assertEquals("HOME_LATEST_ROW", AniLabDiagnosticLogger.activeScrollSource)

        AniLabDiagnosticLogger.recordImageLoad(
            posterKey = "https://cdn.example.com/posters/bleach.jpg",
            elapsedMs = 31.5,
            source = "DISK",
            bitmapConfig = "ARGB_8888",
            sizeDesc = "225x300",
            duringScroll = true
        )
        AniLabDiagnosticLogger.recordUiAnimationEvent("CONTINUE_EP_BAR", "chrome=true hasContinue=true style=slide")

        AniLabDiagnosticLogger.recordFrameTimingNs(
            totalNs = 58_000_000L, // 58ms -> STUTTER
            inputNs = 1_000_000L,
            animationNs = 2_000_000L,
            layoutMeasureNs = 34_000_000L,
            drawNs = 12_000_000L,
            syncNs = 4_000_000L,
            commandIssueNs = 3_000_000L,
            swapBuffersNs = 2_000_000L,
            firstDrawFrame = false
        )
        AniLabDiagnosticLogger.updateScrollState(
            screenTag = "HOME_LATEST_ROW",
            screenFile = DiagnosticScreen.HOME.fileName,
            scrolling = false,
            fastScrolling = false,
            velocityDesc = "idle"
        )

        // Wait briefly for buffered IO channel batch flush
        Thread.sleep(250L)

        val homeLog = AniLabDiagnosticLogger.readLogFile(DiagnosticScreen.HOME.fileName)
        val searchLog = AniLabDiagnosticLogger.readLogFile(DiagnosticScreen.SEARCH_RESULTS.fileName)
        val seeAllLog = AniLabDiagnosticLogger.readLogFile(DiagnosticScreen.SEE_ALL.fileName)
        val playerLog = AniLabDiagnosticLogger.readLogFile(DiagnosticScreen.WATCHING_EPISODE.fileName)
        val stutterLog = AniLabDiagnosticLogger.readLogFile(DiagnosticScreen.STUTTER_LAG.fileName)

        assertTrue(homeLog.contains("HOME_LOAD_OK"))
        assertTrue(homeLog.contains("FAST_SCROLL_START"))
        assertTrue(homeLog.contains("SLOW_IMAGE_DECODE"))
        assertTrue(homeLog.contains("STUTTER"))
        assertTrue(searchLog.contains("SEARCH_RESULTS_UPDATED"))
        assertTrue(seeAllLog.contains("SEE_ALL_LOADED"))
        assertTrue(playerLog.contains("WATCHING_EPISODE_READY"))
        assertTrue(stutterLog.contains("STUTTER screen=HOME row=HOME_LATEST_ROW fastScroll=true"))
        assertTrue(stutterLog.contains("cause=LAYOUT_MEASURE"))
        assertTrue(stutterLog.contains("recentImg="))
        assertTrue(stutterLog.contains("recentAnim=CONTINUE_EP_BAR"))
        assertTrue(stutterLog.contains("reason=\""))

        val report = AniLabDiagnosticLogger.analyzeRootCauses()
        assertEquals(1, report.totalStutterEvents)
        assertEquals(1, report.slowImageCount)
        assertTrue(report.topCause.contains("LAYOUT_MEASURE"))
        assertTrue(report.hottestRowOrScreen.contains("HOME_LATEST_ROW"))
        assertTrue(report.peakFrameMs >= 57.9)
        assertTrue(report.recommendation.isNotBlank())
    }

    @Test
    fun perfConfigAppliesBitmapModesAndResolutionScaling() {
        AniLabPerfConfig.update(
            UserPreferences(
                bitmapMode = BitmapMode.RGB_565,
                posterQualityPreset = PosterQualityPreset.FAST_LOW_RAM
            )
        )
        assertFalse(AniLabPerfConfig.shouldUseHardwareBitmaps())
        assertTrue(AniLabPerfConfig.shouldUseRgb565())
        assertTrue(AniLabPerfConfig.scaledPx(225) in 160..170)

        AniLabPerfConfig.update(
            UserPreferences(
                bitmapMode = BitmapMode.ARGB_8888,
                posterQualityPreset = PosterQualityPreset.SHARP
            )
        )
        assertFalse(AniLabPerfConfig.shouldUseHardwareBitmaps())
        assertFalse(AniLabPerfConfig.shouldUseRgb565())
        assertTrue(AniLabPerfConfig.scaledPx(225) >= 295)
    }

    @Test
    fun crashReporterCapturesStackTraceBreadcrumbsAndUnreadFlag() {
        val crashDir = Files.createTempDirectory("anilab_crash_unit").toFile()
        try {
            AniLabCrashReporter.initForTesting(crashDir)
            assertFalse(AniLabCrashReporter.hasCrashReports())
            assertFalse(AniLabCrashReporter.hasUnreadCrash.value)

            AniLabCrashReporter.addBreadcrumb("NAV", "player/one-piece/1")
            AniLabCrashReporter.recordCrashSync(
                threadName = "RenderThread",
                throwable = IllegalArgumentException("Simulated crash check"),
                fatal = true
            )

            assertTrue(AniLabCrashReporter.hasCrashReports())
            assertTrue(AniLabCrashReporter.hasUnreadCrash.value)

            val full = AniLabCrashReporter.readCrashReport()
            assertTrue(full.contains("FATAL CRASH"))
            assertTrue(full.contains(BuildConfig.VERSION_NAME))
            assertTrue(full.contains("RenderThread"))
            assertTrue(full.contains("player/one-piece/1"))
            assertTrue(full.contains("Simulated crash check"))

            AniLabCrashReporter.markCrashRead()
            assertFalse(AniLabCrashReporter.hasUnreadCrash.value)
            assertTrue(AniLabCrashReporter.hasCrashReports())

            AniLabCrashReporter.clearCrashReports()
            assertFalse(AniLabCrashReporter.hasCrashReports())
        } finally {
            crashDir.deleteRecursively()
        }
    }

    @Test
    fun subtitleLoggerRecordsEventsToSubtitlesTxtEvenWhenFrameLoggingDisabled() {
        AniLabDiagnosticLogger.setEnabled(false)
        AniLabDiagnosticLogger.logSubtitle("SUB_FETCH_OK", "lang=English cues=42")
        Thread.sleep(200L)

        val subLog = AniLabDiagnosticLogger.readLogFile(DiagnosticScreen.SUBTITLES.fileName)
        assertTrue(DiagnosticScreen.ALL_USER_FILES.contains("subtitles.txt"))
        assertTrue(subLog.contains("SUB_FETCH_OK"))
        assertTrue(subLog.contains("cues=42"))
    }
}
