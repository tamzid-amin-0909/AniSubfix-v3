package com.example.util

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

enum class DiagnosticScreen(val fileName: String, val tag: String) {
    HOME("home.txt", "HOME"),
    SEARCH_RESULTS("search_results.txt", "SEARCH_RESULTS"),
    SEE_ALL("see_all.txt", "SEE_ALL"),
    WATCHING_EPISODE("watching_episode.txt", "WATCHING_EPISODE"),
    STUTTER_LAG("stutter_lag.txt", "STUTTER_LAG"),
    SUBTITLES("subtitles.txt", "SUBTITLES"),
    CRASH_REPORT("crash_report.txt", "CRASH_REPORT");

    companion object {
        val ALL_USER_FILES: List<String> = entries.map { it.fileName }
    }
}

data class DiagnosticLogSummary(
    val fileName: String,
    val sizeBytes: Long,
    val lineCount: Int
)

data class DiagnosticRootCauseReport(
    val totalStutterEvents: Int,
    val severeLagCount: Int,
    val slowImageCount: Int,
    val gcStallCount: Int,
    val topCause: String,
    val hottestRowOrScreen: String,
    val peakFrameMs: Double,
    val recommendation: String
)

/**
 * Zero-UI-thread-blocking file logger + off-main-thread FrameMetrics fast-scroll stutter detector.
 * Writes timestamped entries asynchronously to app-specific external/internal `log/` folder:
 * - log/home.txt
 * - log/search_results.txt
 * - log/see_all.txt
 * - log/watching_episode.txt
 * - log/stutter_lag.txt
 */
object AniLabDiagnosticLogger {

    private const val MAX_FILE_BYTES = 512L * 1024L
    private const val TRIM_KEEP_BYTES = 256L * 1024L

    private data class PendingWrite(
        val fileName: String,
        val line: String
    )

    private data class ActiveScrollSource(
        val screenFile: String?,
        val fastScrolling: Boolean,
        val velocityDesc: String
    )

    private val enabledAtomic = AtomicBoolean(false)
    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    @Volatile
    private var logDir: File? = null

    @Volatile
    var activeScreenTag: String = "APP"
        private set

    @Volatile
    private var activeScreenFile: String? = null

    @Volatile
    var activeScrollSource: String = "APP"
        private set

    @Volatile
    var isScrolling: Boolean = false
        private set

    @Volatile
    var isFastScrolling: Boolean = false
        private set

    @Volatile
    var lastScrollVelocityDesc: String = "idle"
        private set

    private val activeScrollSources = ConcurrentHashMap<String, ActiveScrollSource>()

    @Volatile
    private var lastAnimTag: String = "none"

    @Volatile
    private var lastAnimDetails: String = ""

    private val lastAnimAtMs = AtomicLong(0L)

    @Volatile
    private var lastImageDesc: String = "none"

    @Volatile
    private var lastImageMs: Double = 0.0

    @Volatile
    private var lastImageSource: String = "none"

    private val lastImageAtMs = AtomicLong(0L)

    private val frameRecompositionCount = AtomicInteger(0)
    private val scrollRecompositionCount = AtomicInteger(0)
    private val scrollSlowImageCount = AtomicInteger(0)

    private val totalFramesInSession = AtomicInteger(0)
    private val jankFramesInSession = AtomicInteger(0)
    private val stutterFramesInSession = AtomicInteger(0)
    private val severeFramesInSession = AtomicInteger(0)
    private val maxFrameTenthsMsInSession = AtomicLong(0L)
    private val lastJankLogAtMs = AtomicLong(0L)

    private val lastBlockingGcCount = AtomicLong(-1L)
    private val lastBlockingGcTimeMs = AtomicLong(-1L)

    private val ioExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        AniLabCrashReporter.recordHandledException("DIAG_IO_COROUTINE", throwable)
    }

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + ioExceptionHandler)
    private val writeChannel = Channel<PendingWrite>(capacity = 2048)

    private val frameMetricsHandler: Handler by lazy {
        val thread = HandlerThread("AniLabFrameMetrics").apply { start() }
        Handler(thread.looper)
    }

    internal fun getFrameMetricsHandler(): Handler = frameMetricsHandler

    private val dateFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    init {
        ioScope.launch {
            val buffer = ArrayList<PendingWrite>(32)
            for (first in writeChannel) {
                buffer.clear()
                buffer.add(first)
                while (buffer.size < 64) {
                    val next = writeChannel.tryReceive().getOrNull() ?: break
                    buffer.add(next)
                }
                flushBatchToDisk(buffer)
            }
        }
    }

    fun init(context: Context) {
        if (logDir != null) return
        val baseDir = runCatching { context.getExternalFilesDir(null) }.getOrNull() ?: context.filesDir
        val dir = File(baseDir, "log")
        runCatching { dir.mkdirs() }
        logDir = dir
    }

    /**
     * Used primarily for unit testing with an isolated temporary folder.
     */
    internal fun initForTesting(customLogDir: File) {
        customLogDir.mkdirs()
        logDir = customLogDir
    }

    fun setEnabled(enabled: Boolean) {
        val prev = enabledAtomic.getAndSet(enabled)
        _isEnabled.value = enabled
        if (enabled && !prev) {
            sampleBlockingGcDelta()
            val memInfo = currentHeapSummary()
            val cfg = AniLabPerfConfig.summaryTag()
            enqueue(
                DiagnosticScreen.STUTTER_LAG.fileName,
                "LOGGING_ENABLED device=${Build.MANUFACTURER} ${Build.MODEL} sdk=${Build.VERSION.SDK_INT} $memInfo cfg=$cfg dir=${getLogDirectoryPath()}"
            )
            DiagnosticScreen.entries
                .filter { it != DiagnosticScreen.STUTTER_LAG && it != DiagnosticScreen.CRASH_REPORT }
                .forEach { screen ->
                    enqueue(screen.fileName, "LOGGING_ENABLED screen=${screen.tag} cfg=$cfg")
                }
        } else if (!enabled && prev) {
            enqueue(DiagnosticScreen.STUTTER_LAG.fileName, "LOGGING_DISABLED")
        }
    }

    fun isLoggingEnabled(): Boolean = enabledAtomic.get()

    fun getLogDirectoryPath(): String = logDir?.absolutePath ?: "(not initialized)"

    fun setActiveScreen(screenTag: String, screenFile: String? = null) {
        activeScreenTag = screenTag
        activeScreenFile = screenFile
        activeScrollSources.clear()
        activeScrollSource = screenTag
        isScrolling = false
        isFastScrolling = false
        lastScrollVelocityDesc = "idle"
    }

    fun incrementRecomposition() {
        if (!enabledAtomic.get()) return
        frameRecompositionCount.incrementAndGet()
        if (isScrolling) {
            scrollRecompositionCount.incrementAndGet()
        }
    }

    fun recordUiAnimationEvent(tag: String, details: String = "") {
        if (!enabledAtomic.get()) return
        val nowMs = System.nanoTime() / 1_000_000L
        lastAnimTag = tag
        lastAnimDetails = details
        lastAnimAtMs.set(nowMs)

        val msg = "ANIM_EVENT tag=$tag${if (details.isNotBlank()) " details=\"$details\"" else ""} cfg=${AniLabPerfConfig.summaryTag()}"
        val targetFile = activeScreenFile ?: DiagnosticScreen.STUTTER_LAG.fileName
        enqueue(targetFile, msg)
        if (isScrolling || tag.contains("CONTINUE_EP") || tag.contains("NAV_")) {
            if (targetFile != DiagnosticScreen.STUTTER_LAG.fileName) {
                enqueue(DiagnosticScreen.STUTTER_LAG.fileName, msg)
            }
        }
    }

    fun recordImageLoad(
        posterKey: String,
        elapsedMs: Double,
        source: String,
        bitmapConfig: String,
        sizeDesc: String,
        duringScroll: Boolean
    ) {
        if (!enabledAtomic.get()) return
        val nowMs = System.nanoTime() / 1_000_000L
        val shortKey = posterKey.substringAfterLast('/').takeLast(28).ifBlank { posterKey.takeLast(28) }
        val desc = "$shortKey[$source/$bitmapConfig/$sizeDesc]"
        lastImageDesc = desc
        lastImageMs = elapsedMs
        lastImageSource = source
        lastImageAtMs.set(nowMs)

        val isSlow = elapsedMs >= 14.0 || (duringScroll && source != "MEMORY_CACHE" && elapsedMs >= 6.0)
        if (isSlow) {
            if (duringScroll) {
                scrollSlowImageCount.incrementAndGet()
            }
            val line = String.format(
                Locale.US,
                "SLOW_IMAGE_DECODE key=%s time=%.1fms src=%s cfg=%s size=%s scrolling=%s row=%s appCfg=%s",
                shortKey,
                elapsedMs,
                source,
                bitmapConfig,
                sizeDesc,
                duringScroll,
                activeScrollSource,
                AniLabPerfConfig.summaryTag()
            )
            enqueue(DiagnosticScreen.STUTTER_LAG.fileName, line)
            val screenFile = activeScreenFile
            if (screenFile != null && screenFile != DiagnosticScreen.STUTTER_LAG.fileName) {
                enqueue(screenFile, line)
            }
        } else if (source != "MEMORY_CACHE") {
            val line = String.format(
                Locale.US,
                "IMAGE_DECODE key=%s time=%.1fms src=%s cfg=%s size=%s scrolling=%s row=%s",
                shortKey,
                elapsedMs,
                source,
                bitmapConfig,
                sizeDesc,
                duringScroll,
                activeScrollSource
            )
            val screenFile = activeScreenFile
            if (screenFile != null && screenFile != DiagnosticScreen.STUTTER_LAG.fileName) {
                enqueue(screenFile, line)
            }
        }
    }

    fun logHome(event: String, details: String = "") {
        if (!enabledAtomic.get()) return
        enqueue(DiagnosticScreen.HOME.fileName, formatEvent(event, details))
    }

    fun logSearchResults(event: String, details: String = "") {
        if (!enabledAtomic.get()) return
        enqueue(DiagnosticScreen.SEARCH_RESULTS.fileName, formatEvent(event, details))
    }

    fun logSeeAll(event: String, details: String = "") {
        if (!enabledAtomic.get()) return
        enqueue(DiagnosticScreen.SEE_ALL.fileName, formatEvent(event, details))
    }

    fun logWatchingEpisode(event: String, details: String = "") {
        if (!enabledAtomic.get()) return
        enqueue(DiagnosticScreen.WATCHING_EPISODE.fileName, formatEvent(event, details))
    }

    fun logSubtitle(event: String, details: String = "") {
        enqueue(DiagnosticScreen.SUBTITLES.fileName, formatEvent(event, details))
    }

    fun logStutter(event: String, details: String = "") {
        if (!enabledAtomic.get()) return
        val formatted = formatEvent(event, details)
        enqueue(DiagnosticScreen.STUTTER_LAG.fileName, formatted)
        val screenFile = activeScreenFile
        if (screenFile != null && screenFile != DiagnosticScreen.STUTTER_LAG.fileName) {
            enqueue(screenFile, formatted)
        }
    }

    fun updateScrollState(
        screenTag: String,
        screenFile: String?,
        scrolling: Boolean,
        fastScrolling: Boolean,
        velocityDesc: String
    ) {
        val wasScrollingAny = isScrolling
        val prevEntry = activeScrollSources[screenTag]
        val wasSourceFast = prevEntry?.fastScrolling == true

        if (scrolling) {
            activeScrollSources[screenTag] = ActiveScrollSource(screenFile, fastScrolling, velocityDesc)
            if (screenFile != null) {
                activeScreenFile = screenFile
                if (activeScreenTag == "APP") {
                    activeScreenTag = DiagnosticScreen.entries.firstOrNull { it.fileName == screenFile }?.tag ?: screenTag
                }
            }
        } else {
            activeScrollSources.remove(screenTag)
        }

        val nowScrollingAny = activeScrollSources.isNotEmpty()
        val nowFastAny = activeScrollSources.values.any { it.fastScrolling }
        val primaryEntry = activeScrollSources.entries.firstOrNull { it.value.fastScrolling }
            ?: activeScrollSources.entries.firstOrNull()

        isScrolling = nowScrollingAny
        isFastScrolling = nowFastAny
        activeScrollSource = primaryEntry?.key ?: activeScreenTag
        lastScrollVelocityDesc = primaryEntry?.value?.velocityDesc ?: if (nowScrollingAny) velocityDesc else "idle"

        if (!enabledAtomic.get()) return

        if (scrolling && !wasScrollingAny) {
            totalFramesInSession.set(0)
            jankFramesInSession.set(0)
            stutterFramesInSession.set(0)
            severeFramesInSession.set(0)
            maxFrameTenthsMsInSession.set(0L)
            scrollRecompositionCount.set(0)
            scrollSlowImageCount.set(0)
            sampleBlockingGcDelta()
        }
        if (fastScrolling && !wasSourceFast) {
            val msg = "FAST_SCROLL_START screen=$activeScreenTag row=$screenTag speed=$velocityDesc ${currentHeapSummary()} cfg=${AniLabPerfConfig.summaryTag()}"
            screenFile?.let { enqueue(it, msg) }
            enqueue(DiagnosticScreen.STUTTER_LAG.fileName, msg)
        }
        if (!scrolling && prevEntry != null && !nowScrollingAny) {
            val total = totalFramesInSession.get()
            val jank = jankFramesInSession.get()
            val stutter = stutterFramesInSession.get()
            val severe = severeFramesInSession.get()
            val maxMs = maxFrameTenthsMsInSession.get() / 10.0
            val recomps = scrollRecompositionCount.getAndSet(0)
            val slowImgs = scrollSlowImageCount.getAndSet(0)
            val summary = "SCROLL_END screen=$activeScreenTag row=$screenTag frames=$total jank24ms=$jank stutter40ms=$stutter severe100ms=$severe maxFrame=${"%.1f".format(Locale.US, maxMs)}ms recomps=$recomps slowImgs=$slowImgs lastSpeed=$velocityDesc"
            screenFile?.let { enqueue(it, summary) }
            if (jank > 0 || stutter > 0 || severe > 0 || slowImgs > 0) {
                enqueue(DiagnosticScreen.STUTTER_LAG.fileName, summary)
            }
        }
    }

    /**
     * Evaluates one rendered frame from Android's FrameMetrics API (API 24+) on a background thread
     * and logs jank/stutter/freeze frames with pipeline breakdown, image/anim correlation, GC delta,
     * and actionable root-cause explanation.
     */
    fun recordFrameTimingNs(
        totalNs: Long,
        inputNs: Long,
        animationNs: Long,
        layoutMeasureNs: Long,
        drawNs: Long,
        syncNs: Long,
        commandIssueNs: Long,
        swapBuffersNs: Long,
        firstDrawFrame: Boolean = false
    ) {
        if (!enabledAtomic.get()) return
        if (totalNs <= 0L) return

        val totalMs = totalNs / 1_000_000.0
        if (isScrolling) {
            totalFramesInSession.incrementAndGet()
            val tenths = (totalMs * 10.0).toLong()
            while (true) {
                val cur = maxFrameTenthsMsInSession.get()
                if (tenths <= cur || maxFrameTenthsMsInSession.compareAndSet(cur, tenths)) break
            }
        }

        val severity = when {
            totalMs >= 100.0 -> {
                if (isScrolling) severeFramesInSession.incrementAndGet()
                "SEVERE_LAG"
            }
            totalMs >= 40.0 -> {
                if (isScrolling) stutterFramesInSession.incrementAndGet()
                "STUTTER"
            }
            totalMs >= 24.0 -> {
                if (isScrolling) jankFramesInSession.incrementAndGet()
                "JANK"
            }
            else -> {
                frameRecompositionCount.set(0)
                return
            }
        }

        val nowMs = System.nanoTime() / 1_000_000L
        if (severity == "JANK") {
            val prev = lastJankLogAtMs.get()
            if (nowMs - prev < 120L || !lastJankLogAtMs.compareAndSet(prev, nowMs)) {
                return
            }
        } else {
            lastJankLogAtMs.set(nowMs)
        }

        val recomps = frameRecompositionCount.getAndSet(0)
        val (gcCountDelta, gcTimeDeltaMs) = sampleBlockingGcDelta()

        val imgAgeMs = nowMs - lastImageAtMs.get()
        val hasRecentImg = lastImageAtMs.get() > 0L && imgAgeMs in 0L..700L
        val recentImgText = if (hasRecentImg) {
            String.format(Locale.US, "%s@%.1fms(%dmsAgo)", lastImageDesc, lastImageMs, imgAgeMs)
        } else {
            "none"
        }

        val animAgeMs = nowMs - lastAnimAtMs.get()
        val hasRecentAnim = lastAnimAtMs.get() > 0L && animAgeMs in 0L..600L
        val recentAnimText = if (hasRecentAnim) {
            "$lastAnimTag(${animAgeMs}msAgo)"
        } else {
            "none"
        }

        val layoutMs = layoutMeasureNs.coerceAtLeast(0L) / 1_000_000.0
        val drawMs = drawNs.coerceAtLeast(0L) / 1_000_000.0
        val syncMs = syncNs.coerceAtLeast(0L) / 1_000_000.0
        val cmdMs = commandIssueNs.coerceAtLeast(0L) / 1_000_000.0
        val animMs = animationNs.coerceAtLeast(0L) / 1_000_000.0
        val inputMs = inputNs.coerceAtLeast(0L) / 1_000_000.0
        val swapMs = swapBuffersNs.coerceAtLeast(0L) / 1_000_000.0

        var dominantPhase = "MAIN_THREAD_OR_GC"
        var maxPhaseMs = 2.0
        if (layoutMs > maxPhaseMs) { maxPhaseMs = layoutMs; dominantPhase = "LAYOUT_MEASURE" }
        if (drawMs > maxPhaseMs) { maxPhaseMs = drawMs; dominantPhase = "DRAW" }
        if (cmdMs > maxPhaseMs) { maxPhaseMs = cmdMs; dominantPhase = "GPU_CMD" }
        if (syncMs > maxPhaseMs) { maxPhaseMs = syncMs; dominantPhase = "SYNC_UPLOAD" }
        if (animMs > maxPhaseMs) { maxPhaseMs = animMs; dominantPhase = "ANIMATION" }
        if (inputMs > maxPhaseMs) { maxPhaseMs = inputMs; dominantPhase = "INPUT" }
        if (swapMs > maxPhaseMs) { dominantPhase = "SWAP" }

        if ((gcCountDelta > 0L || gcTimeDeltaMs >= 8L) && dominantPhase == "MAIN_THREAD_OR_GC") {
            dominantPhase = "BLOCKING_GC"
        }

        val reason = buildRootCauseReason(
            dominantPhase = dominantPhase,
            rowTag = activeScrollSource,
            totalMs = totalMs,
            layoutMs = layoutMs,
            drawMs = drawMs,
            syncMs = syncMs,
            cmdMs = cmdMs,
            animMs = animMs,
            recomps = recomps,
            gcCountDelta = gcCountDelta,
            gcTimeDeltaMs = gcTimeDeltaMs,
            hasRecentImg = hasRecentImg,
            recentImgText = recentImgText,
            hasRecentAnim = hasRecentAnim,
            recentAnimText = recentAnimText
        )

        val line = String.format(
            Locale.US,
            "%s screen=%s row=%s fastScroll=%s scroll=%s total=%.1fms cause=%s [layout=%.1f draw=%.1f sync=%.1f gpu=%.1f anim=%.1f input=%.1f swap=%.1f] recomps=%d gc=%d/%dms recentImg=%s recentAnim=%s firstDraw=%s %s cfg=%s reason=\"%s\"",
            severity,
            activeScreenTag,
            activeScrollSource,
            isFastScrolling,
            lastScrollVelocityDesc,
            totalMs,
            dominantPhase,
            layoutMs,
            drawMs,
            syncMs,
            cmdMs,
            animMs,
            inputMs,
            swapMs,
            recomps,
            gcCountDelta,
            gcTimeDeltaMs,
            recentImgText,
            recentAnimText,
            firstDrawFrame,
            currentHeapSummary(),
            AniLabPerfConfig.summaryTag(),
            reason
        )
        enqueue(DiagnosticScreen.STUTTER_LAG.fileName, line)
        val screenFile = activeScreenFile
        if (screenFile != null && (severity != "JANK" || isFastScrolling)) {
            enqueue(screenFile, line)
        }
    }

    private fun buildRootCauseReason(
        dominantPhase: String,
        rowTag: String,
        totalMs: Double,
        layoutMs: Double,
        drawMs: Double,
        syncMs: Double,
        cmdMs: Double,
        animMs: Double,
        recomps: Int,
        gcCountDelta: Long,
        gcTimeDeltaMs: Long,
        hasRecentImg: Boolean,
        recentImgText: String,
        hasRecentAnim: Boolean,
        recentAnimText: String
    ): String = when {
        gcCountDelta > 0L || gcTimeDeltaMs >= 8L ->
            "ART Blocking GC pause (${gcCountDelta}x, ${gcTimeDeltaMs}ms) during $rowTag. Switch Decode Format to RGB_565 or Poster Res to Fast."
        dominantPhase == "SYNC_UPLOAD" || dominantPhase == "GPU_CMD" ->
            "GPU texture upload/clipping stall on $rowTag (sync=${"%.1f".format(Locale.US, syncMs)}ms, gpu=${"%.1f".format(Locale.US, cmdMs)}ms, img=$recentImgText). Enable GPU Layer Cache & disable Crossfade."
        dominantPhase == "LAYOUT_MEASURE" && recomps >= 4 ->
            "Card recomposition churn ($recomps cards measured on $rowTag, layout=${"%.1f".format(Locale.US, layoutMs)}ms). Enable Pace Images During Scroll."
        dominantPhase == "LAYOUT_MEASURE" ->
            "Layout/measure spike (${"%.1f".format(Locale.US, layoutMs)}ms) on $rowTag. Reduce overlapping animations or switch to Fade Only."
        dominantPhase == "DRAW" ->
            "Canvas/shape draw stall (${"%.1f".format(Locale.US, drawMs)}ms) on $rowTag. Enable GPU Layer Cache (Hardware Layer)."
        dominantPhase == "ANIMATION" || (hasRecentAnim && animMs >= 2.0) ->
            "Animation/transition overlap ($recentAnimText, anim=${"%.1f".format(Locale.US, animMs)}ms). Try Fade Only or Instant transitions."
        hasRecentImg && lastImageMs >= 14.0 ->
            "Poster decode contention ($recentImgText) on $rowTag. Lower Decode Concurrency to 1 and keep Pace Images On."
        else ->
            "Main/RenderThread contention (${"%.1f".format(Locale.US, totalMs)}ms) on $rowTag (img=$recentImgText, anim=$recentAnimText)."
    }

    fun analyzeRootCauses(): DiagnosticRootCauseReport {
        val stutterText = readLogFile(DiagnosticScreen.STUTTER_LAG.fileName)
        if (stutterText.isBlank()) {
            return DiagnosticRootCauseReport(
                totalStutterEvents = 0,
                severeLagCount = 0,
                slowImageCount = 0,
                gcStallCount = 0,
                topCause = "None recorded",
                hottestRowOrScreen = "None",
                peakFrameMs = 0.0,
                recommendation = "Turn on Performance & Screen Logging, scroll Home sideways or open screens, then tap Refresh."
            )
        }

        val lines = stutterText.trimEnd().lines().takeLast(350)
        var stutterEvents = 0
        var severeCount = 0
        var slowImgCount = 0
        var gcCount = 0
        var peakMs = 0.0
        val causeCounts = HashMap<String, Int>()
        val rowCounts = HashMap<String, Int>()

        for (line in lines) {
            if (line.contains("SLOW_IMAGE_DECODE")) {
                slowImgCount++
                extractTokenValue(line, "row=")?.let { row ->
                    rowCounts[row] = (rowCounts[row] ?: 0) + 1
                }
            }
            val isFrameEvent = line.contains(" STUTTER ") || line.contains(" SEVERE_LAG ") || line.contains(" JANK ")
            if (isFrameEvent) {
                if (line.contains(" STUTTER ") || line.contains(" SEVERE_LAG ")) {
                    stutterEvents++
                }
                if (line.contains(" SEVERE_LAG ")) {
                    severeCount++
                }
                extractTokenValue(line, "total=")?.removeSuffix("ms")?.toDoubleOrNull()?.let { ms ->
                    if (ms > peakMs) peakMs = ms
                }
                extractTokenValue(line, "cause=")?.let { cause ->
                    causeCounts[cause] = (causeCounts[cause] ?: 0) + 1
                }
                val hotKey = extractTokenValue(line, "row=") ?: extractTokenValue(line, "screen=")
                if (hotKey != null) {
                    rowCounts[hotKey] = (rowCounts[hotKey] ?: 0) + 1
                }
                val gcVal = extractTokenValue(line, "gc=")
                if (gcVal != null && !gcVal.startsWith("0/0")) {
                    gcCount++
                }
            }
        }

        val topCause = causeCounts.maxByOrNull { it.value }?.let { "${it.key} (${it.value}x)" }
            ?: if (slowImgCount > 0) "SLOW_IMAGE_DECODE (${slowImgCount}x)" else "None"
        val topCauseRaw = causeCounts.maxByOrNull { it.value }?.key ?: ""
        val hottestRow = rowCounts.maxByOrNull { it.value }?.let { "${it.key} (${it.value}x)" } ?: "None"

        val advice = when {
            gcCount >= 2 ->
                "Frequent ART GC pauses detected. Switch Decode Format to RGB_565 and Poster Res to Fast (165x220)."
            slowImgCount >= 4 || topCauseRaw == "SYNC_UPLOAD" || topCauseRaw == "GPU_CMD" ->
                "Image upload/decode contention detected. Set Decode Concurrency=1, keep GPU Layer Cache & Pace Images On, and Crossfade Off."
            topCauseRaw == "LAYOUT_MEASURE" || topCauseRaw == "DRAW" ->
                "Heavy layout/draw frames on $hottestRow. Try Ultra-Lite preset or enable GPU Layer Cache + Pace Images On."
            topCauseRaw == "ANIMATION" ->
                "Transition animation frames spiked. Set Screen & Continue Bar animations to Fade Only or Instant."
            stutterEvents == 0 ->
                "No 40ms+ stutters logged yet in current sample (${lines.size} lines)."
            else ->
                "Moderate main/GPU contention on $hottestRow. Compare Recommended Smooth vs Ultra-Lite Zero Lag in Player Settings."
        }

        return DiagnosticRootCauseReport(
            totalStutterEvents = stutterEvents,
            severeLagCount = severeCount,
            slowImageCount = slowImgCount,
            gcStallCount = gcCount,
            topCause = topCause,
            hottestRowOrScreen = hottestRow,
            peakFrameMs = peakMs,
            recommendation = advice
        )
    }

    private fun extractTokenValue(line: String, prefix: String): String? {
        val idx = line.indexOf(prefix)
        if (idx < 0) return null
        val start = idx + prefix.length
        var end = line.indexOf(' ', start)
        if (end < 0) end = line.length
        return if (end > start) line.substring(start, end) else null
    }

    private fun sampleBlockingGcDelta(): Pair<Long, Long> {
        val curCount = runCatching { Debug.getRuntimeStat("art.gc.blocking-gc-count")?.toLongOrNull() }.getOrNull() ?: -1L
        val curTime = runCatching { Debug.getRuntimeStat("art.gc.blocking-gc-time")?.toLongOrNull() }.getOrNull() ?: -1L
        if (curCount < 0L || curTime < 0L) return 0L to 0L
        val prevCount = lastBlockingGcCount.getAndSet(curCount)
        val prevTime = lastBlockingGcTimeMs.getAndSet(curTime)
        if (prevCount < 0L || prevTime < 0L) return 0L to 0L
        return (curCount - prevCount).coerceAtLeast(0L) to (curTime - prevTime).coerceAtLeast(0L)
    }

    fun readLogFile(fileName: String): String {
        val dir = logDir ?: return ""
        val file = File(dir, fileName)
        if (!file.exists()) return ""
        return runCatching { file.readText() }.getOrDefault("")
    }

    fun getLogSummaries(): List<DiagnosticLogSummary> {
        val dir = logDir ?: return emptyList()
        return DiagnosticScreen.ALL_USER_FILES.map { name ->
            val file = File(dir, name)
            if (file.exists()) {
                val text = runCatching { file.readText() }.getOrDefault("")
                DiagnosticLogSummary(
                    fileName = name,
                    sizeBytes = file.length(),
                    lineCount = if (text.isBlank()) 0 else text.count { it == '\n' } + if (text.endsWith('\n')) 0 else 1
                )
            } else {
                DiagnosticLogSummary(fileName = name, sizeBytes = 0L, lineCount = 0)
            }
        }
    }

    fun buildCombinedShareText(): String {
        val report = analyzeRootCauses()
        val sb = StringBuilder()
        sb.appendLine("AniLab Diagnostic Logs (${dateFormatter.get()?.format(Date()).orEmpty()})")
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
        sb.appendLine("Active Tuning: ${AniLabPerfConfig.summaryTag()}")
        sb.appendLine("Root Cause Summary: stutters=${report.totalStutterEvents}, severe=${report.severeLagCount}, slowImgs=${report.slowImageCount}, gcStalls=${report.gcStallCount}, peak=${"%.1f".format(Locale.US, report.peakFrameMs)}ms")
        sb.appendLine("Top Cause: ${report.topCause} | Hotspot: ${report.hottestRowOrScreen}")
        sb.appendLine("Advice: ${report.recommendation}")
        sb.appendLine("Folder: ${getLogDirectoryPath()}")
        sb.appendLine()
        DiagnosticScreen.ALL_USER_FILES.forEach { fileName ->
            val content = readLogFile(fileName)
            sb.appendLine("===== $fileName =====")
            if (content.isBlank()) {
                sb.appendLine("(empty)")
            } else {
                val lines = content.trimEnd().lines()
                if (lines.size > 60) {
                    sb.appendLine("... (${lines.size - 60} earlier lines omitted)")
                }
                lines.takeLast(60).forEach { sb.appendLine(it) }
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    fun clearAllLogs() {
        val dir = logDir ?: return
        DiagnosticScreen.ALL_USER_FILES.forEach { name ->
            runCatching { File(dir, name).delete() }
        }
    }

    private fun formatEvent(event: String, details: String): String =
        if (details.isBlank()) event else "$event | $details"

    private fun enqueue(fileName: String, message: String) {
        val stamp = dateFormatter.get()?.format(Date()).orEmpty()
        writeChannel.trySend(PendingWrite(fileName, "[$stamp] $message\n"))
    }

    private fun currentHeapSummary(): String {
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val maxMb = rt.maxMemory() / (1024L * 1024L)
        return "heap=${usedMb}/${maxMb}MB"
    }

    private fun flushBatchToDisk(batch: List<PendingWrite>) {
        val dir = logDir ?: return
        if (!dir.exists()) {
            runCatching { dir.mkdirs() }
        }
        val grouped = batch.groupBy({ it.fileName }, { it.line })
        grouped.forEach { (fileName, lines) ->
            runCatching {
                val target = File(dir, fileName)
                if (target.exists() && target.length() > MAX_FILE_BYTES) {
                    val bytes = target.readBytes()
                    val start = (bytes.size - TRIM_KEEP_BYTES.toInt()).coerceAtLeast(0)
                    val firstNewline = (start until bytes.size).firstOrNull { bytes[it] == '\n'.code.toByte() }
                        ?.plus(1) ?: start
                    target.writeBytes(bytes.copyOfRange(firstNewline, bytes.size))
                }
                FileOutputStream(target, true).bufferedWriter().use { writer ->
                    lines.forEach { writer.write(it) }
                }
            }
        }
    }
}

/**
 * Attaches Android's Window.OnFrameMetricsAvailableListener (API 24+) on a dedicated background
 * HandlerThread so frame metric collection never contends with the main UI thread.
 */
@Composable
fun BindFrameMetricsLogger(
    activity: Activity?,
    enabled: Boolean
) {
    DisposableEffect(activity, enabled) {
        if (activity == null || !enabled) {
            onDispose { }
        } else {
            val window = activity.window
            val handler = AniLabDiagnosticLogger.getFrameMetricsHandler()
            val listener = Window.OnFrameMetricsAvailableListener { _, frameMetrics, _ ->
                if (frameMetrics == null) return@OnFrameMetricsAvailableListener
                val totalNs = frameMetrics.getMetric(FrameMetrics.TOTAL_DURATION)
                val inputNs = frameMetrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION)
                val animNs = frameMetrics.getMetric(FrameMetrics.ANIMATION_DURATION)
                val layoutNs = frameMetrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION)
                val drawNs = frameMetrics.getMetric(FrameMetrics.DRAW_DURATION)
                val syncNs = frameMetrics.getMetric(FrameMetrics.SYNC_DURATION)
                val cmdNs = frameMetrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION)
                val swapNs = frameMetrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION)
                val firstDraw = frameMetrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L
                AniLabDiagnosticLogger.recordFrameTimingNs(
                    totalNs = totalNs,
                    inputNs = inputNs,
                    animationNs = animNs,
                    layoutMeasureNs = layoutNs,
                    drawNs = drawNs,
                    syncNs = syncNs,
                    commandIssueNs = cmdNs,
                    swapBuffersNs = swapNs,
                    firstDrawFrame = firstDraw
                )
            }
            runCatching { window.addOnFrameMetricsAvailableListener(listener, handler) }
            onDispose {
                runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
            }
        }
    }
}

/**
 * Observes a [LazyListState] using primitive packed state inside [snapshotFlow] only when diagnostic
 * logging is enabled, eliminating per-frame object allocations.
 */
@Composable
fun TrackLazyListScrollPerformance(
    state: LazyListState,
    screenTag: String,
    screenFile: String?
) {
    val loggingEnabled by AniLabDiagnosticLogger.isEnabled.collectAsStateWithLifecycle()
    if (!loggingEnabled && !AniLabPerfConfig.paceImagesDuringScroll) return
    DisposableEffect(state, screenTag, screenFile) {
        onDispose {
            AniLabDiagnosticLogger.updateScrollState(
                screenTag = screenTag,
                screenFile = screenFile,
                scrolling = false,
                fastScrolling = false,
                velocityDesc = "idle"
            )
        }
    }
    LaunchedEffect(state, screenTag, screenFile) {
        var lastIndex = state.firstVisibleItemIndex
        var lastOffset = state.firstVisibleItemScrollOffset
        var lastTimeMs = System.nanoTime() / 1_000_000L

        snapshotFlow {
            val scrollingFlag = if (state.isScrollInProgress) 1L else 0L
            (scrollingFlag shl 60) or
                ((state.firstVisibleItemIndex.toLong() and 0xFFFFFFL) shl 32) or
                (state.firstVisibleItemScrollOffset.toLong() and 0xFFFFFFFFL)
        }.collect { packed ->
            val scrolling = (packed ushr 60) != 0L
            val index = ((packed ushr 32) and 0xFFFFFFL).toInt()
            val offset = (packed and 0xFFFFFFFFL).toInt()
            val nowMs = System.nanoTime() / 1_000_000L
            val dtMs = (nowMs - lastTimeMs).coerceAtLeast(1L)
            val idxDelta = abs(index - lastIndex)
            val offsetDelta = abs(offset - lastOffset)
            val approxPxDelta = idxDelta * 360 + offsetDelta
            val pxPerSec = (approxPxDelta * 1000L) / dtMs
            val isFast = scrolling && (idxDelta >= 2 || pxPerSec >= 2400L)

            AniLabDiagnosticLogger.updateScrollState(
                screenTag = screenTag,
                screenFile = screenFile,
                scrolling = scrolling,
                fastScrolling = isFast,
                velocityDesc = if (!scrolling) "idle" else "${pxPerSec}px/s(idx=$index)"
            )
            lastIndex = index
            lastOffset = offset
            lastTimeMs = nowMs
        }
    }
}

/**
 * Observes a [PagerState] using primitive packed state only when diagnostic logging is enabled.
 */
@Composable
fun TrackPagerScrollPerformance(
    state: PagerState,
    screenTag: String,
    screenFile: String?
) {
    val loggingEnabled by AniLabDiagnosticLogger.isEnabled.collectAsStateWithLifecycle()
    if (!loggingEnabled && !AniLabPerfConfig.paceImagesDuringScroll) return
    DisposableEffect(state, screenTag, screenFile) {
        onDispose {
            AniLabDiagnosticLogger.updateScrollState(
                screenTag = screenTag,
                screenFile = screenFile,
                scrolling = false,
                fastScrolling = false,
                velocityDesc = "idle"
            )
        }
    }
    LaunchedEffect(state, screenTag, screenFile) {
        snapshotFlow {
            val scrollingFlag = if (state.isScrollInProgress) 1L else 0L
            (scrollingFlag shl 60) or (state.currentPage.toLong() and 0xFFFFFFFFL)
        }.collect { packed ->
            val scrolling = (packed ushr 60) != 0L
            val page = (packed and 0xFFFFFFFFL).toInt()
            AniLabDiagnosticLogger.updateScrollState(
                screenTag = screenTag,
                screenFile = screenFile,
                scrolling = scrolling,
                fastScrolling = false,
                velocityDesc = if (!scrolling) "idle" else "pager(page=$page)"
            )
        }
    }
}

/**
 * Observes a vertical [ScrollState] using primitive packed state only when diagnostic logging is enabled.
 */
@Composable
fun TrackVerticalScrollPerformance(
    state: ScrollState,
    screenTag: String,
    screenFile: String?
) {
    val loggingEnabled by AniLabDiagnosticLogger.isEnabled.collectAsStateWithLifecycle()
    if (!loggingEnabled && !AniLabPerfConfig.paceImagesDuringScroll) return
    DisposableEffect(state, screenTag, screenFile) {
        onDispose {
            AniLabDiagnosticLogger.updateScrollState(
                screenTag = screenTag,
                screenFile = screenFile,
                scrolling = false,
                fastScrolling = false,
                velocityDesc = "idle"
            )
        }
    }
    LaunchedEffect(state, screenTag, screenFile) {
        var lastOffset = state.value
        var lastTimeMs = System.nanoTime() / 1_000_000L

        snapshotFlow {
            val scrollingFlag = if (state.isScrollInProgress) 1L else 0L
            (scrollingFlag shl 60) or (state.value.toLong() and 0xFFFFFFFFL)
        }.collect { packed ->
            val scrolling = (packed ushr 60) != 0L
            val offset = (packed and 0xFFFFFFFFL).toInt()
            val nowMs = System.nanoTime() / 1_000_000L
            val dtMs = (nowMs - lastTimeMs).coerceAtLeast(1L)
            val deltaPx = abs(offset - lastOffset)
            val pxPerSec = (deltaPx * 1000L) / dtMs
            val isFast = scrolling && pxPerSec >= 2400L

            AniLabDiagnosticLogger.updateScrollState(
                screenTag = screenTag,
                screenFile = screenFile,
                scrolling = scrolling,
                fastScrolling = isFast,
                velocityDesc = if (!scrolling) "idle" else "${pxPerSec}px/s(y=$offset)"
            )
            lastOffset = offset
            lastTimeMs = nowMs
        }
    }
}

/**
 * Observes a [LazyGridState] using primitive packed state only when diagnostic logging is enabled.
 */
@Composable
fun TrackLazyGridScrollPerformance(
    state: LazyGridState,
    screenTag: String,
    screenFile: String?
) {
    val loggingEnabled by AniLabDiagnosticLogger.isEnabled.collectAsStateWithLifecycle()
    if (!loggingEnabled && !AniLabPerfConfig.paceImagesDuringScroll) return
    DisposableEffect(state, screenTag, screenFile) {
        onDispose {
            AniLabDiagnosticLogger.updateScrollState(
                screenTag = screenTag,
                screenFile = screenFile,
                scrolling = false,
                fastScrolling = false,
                velocityDesc = "idle"
            )
        }
    }
    LaunchedEffect(state, screenTag, screenFile) {
        var lastIndex = state.firstVisibleItemIndex
        var lastOffset = state.firstVisibleItemScrollOffset
        var lastTimeMs = System.nanoTime() / 1_000_000L

        snapshotFlow {
            val scrollingFlag = if (state.isScrollInProgress) 1L else 0L
            (scrollingFlag shl 60) or
                ((state.firstVisibleItemIndex.toLong() and 0xFFFFFFL) shl 32) or
                (state.firstVisibleItemScrollOffset.toLong() and 0xFFFFFFFFL)
        }.collect { packed ->
            val scrolling = (packed ushr 60) != 0L
            val index = ((packed ushr 32) and 0xFFFFFFL).toInt()
            val offset = (packed and 0xFFFFFFFFL).toInt()
            val nowMs = System.nanoTime() / 1_000_000L
            val dtMs = (nowMs - lastTimeMs).coerceAtLeast(1L)
            val idxDelta = abs(index - lastIndex)
            val offsetDelta = abs(offset - lastOffset)
            val approxPxDelta = idxDelta * 260 + offsetDelta
            val pxPerSec = (approxPxDelta * 1000L) / dtMs
            val isFast = scrolling && (idxDelta >= 4 || pxPerSec >= 2400L)

            AniLabDiagnosticLogger.updateScrollState(
                screenTag = screenTag,
                screenFile = screenFile,
                scrolling = scrolling,
                fastScrolling = isFast,
                velocityDesc = if (!scrolling) "idle" else "${pxPerSec}px/s(idx=$index)"
            )
            lastIndex = index
            lastOffset = offset
            lastTimeMs = nowMs
        }
    }
}
