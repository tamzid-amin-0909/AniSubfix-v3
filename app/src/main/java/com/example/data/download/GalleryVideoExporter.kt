package com.example.data.download

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.min

sealed interface GalleryExportResult {
    data class Success(
        val displayName: String,
        val includedIntroBumper: Boolean,
        val exportedSubtitleName: String? = null
    ) : GalleryExportResult

    data class Skipped(val reason: String) : GalleryExportResult
}

/**
 * Lightweight zero-FFmpeg gallery exporter using pure Android MediaCodec + Canvas + MediaMuxer
 * and zero-permission MediaStore publishing (Movies/AniLab).
 *
 * - Supports both progressive MP4 and HLS downloads (including split video/ + audio/ playlists).
 * - Generates a Netflix-style black-background AniLab logo fade-in/out intro bumper matching exact
 *   even video dimensions (so 854x480, 1280x720, 1920x1080, etc. all match without dropping).
 * - Synthesizes matching silent AAC audio during the intro bumper and copies main audio + video
 *   with independent per-track monotonic PTS so Gallery players always play audio smoothly.
 */
class GalleryVideoExporter(private val context: Context) {

    suspend fun exportEpisodeToGallery(
        animeTitle: String,
        episodeNumber: Int,
        localMediaPath: String,
        localSubtitlePath: String?
    ): GalleryExportResult = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = localMediaPath.removePrefix("file://").trim()
            if (cleanPath.isBlank()) {
                return@withContext GalleryExportResult.Skipped("Missing downloaded media file")
            }
            val sourceFile = File(cleanPath)
            if (!sourceFile.exists() || sourceFile.length() <= 0L) {
                return@withContext GalleryExportResult.Skipped("Downloaded file not found")
            }

            val safeName = buildSafeFileBaseName(animeTitle, episodeNumber)
            val tempDir = File(context.cacheDir, "gallery_export").apply { mkdirs() }
            val tempRawMp4 = File(tempDir, "${safeName}_raw.mp4")
            val tempFinalMp4 = File(tempDir, "${safeName}_final.mp4")

            try {
                // Step 1: Produce a clean MP4 container (video + audio) from MP4, HLS folder, or TS
                val containerMp4 = when {
                    sourceFile.extension.equals("mp4", ignoreCase = true) -> sourceFile
                    sourceFile.extension.equals("m3u8", ignoreCase = true) -> {
                        val rootFolder = sourceFile.parentFile
                            ?: return@withContext GalleryExportResult.Skipped("Invalid HLS folder")
                        remuxHlsFolderToMp4(rootFolder, tempRawMp4)
                            ?: return@withContext GalleryExportResult.Skipped("Stream format cannot be exported without FFmpeg")
                    }
                    sourceFile.extension.equals("ts", ignoreCase = true) -> {
                        remuxSingleTsToMp4(sourceFile, tempRawMp4)
                            ?: return@withContext GalleryExportResult.Skipped("MPEG-TS stream could not be remuxed")
                    }
                    else -> sourceFile
                }

                // Step 2: Generate and prepend Netflix-style AniLab logo intro bumper with synced silent AAC
                var includedIntro = false
                val outputMp4 = if (containerMp4.extension.equals("mp4", ignoreCase = true)) {
                    val dims = readVideoDimensions(containerMp4)
                    val targetW = makeEven((dims?.first ?: 1280).coerceIn(320, 1920))
                    val targetH = makeEven((dims?.second ?: 720).coerceIn(240, 1080))
                    val bumperFile = ensureIntroBumperMp4(targetW, targetH)
                    if (bumperFile != null && prependBumperWithSyncedAudio(bumperFile, containerMp4, tempFinalMp4)) {
                        includedIntro = true
                        tempFinalMp4
                    } else {
                        containerMp4
                    }
                } else {
                    containerMp4
                }

                // Step 3: Publish MP4 to Gallery (Movies/AniLab) via MediaStore
                val displayName = "$safeName.mp4"
                val mimeType = when (outputMp4.extension.lowercase()) {
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    else -> "video/mp4"
                }
                publishVideoToMediaStore(outputMp4, displayName, mimeType)

                // Step 4: Export companion .srt subtitle alongside in Movies/AniLab if present
                val exportedSubName = localSubtitlePath
                    ?.removePrefix("file://")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?.let(::File)
                    ?.takeIf { it.exists() && it.length() > 0L }
                    ?.let { subFile ->
                        val srtName = "$safeName.srt"
                        val srtText = convertSubtitleToSrt(subFile.readText(Charsets.UTF_8))
                        if (srtText.isNotBlank()) {
                            runCatching {
                                publishCompanionSrt(srtName, srtText)
                                srtName
                            }.getOrNull()
                        } else {
                            null
                        }
                    }

                GalleryExportResult.Success(
                    displayName = displayName,
                    includedIntroBumper = includedIntro,
                    exportedSubtitleName = exportedSubName
                )
            } finally {
                tempRawMp4.delete()
                tempFinalMp4.delete()
            }
        }.getOrElse { err ->
            GalleryExportResult.Skipped(err.message ?: "Gallery export failed")
        }
    }

    private fun ensureIntroBumperMp4(width: Int, height: Int): File? {
        val bumperDir = File(context.cacheDir, "intro_bumpers").apply { mkdirs() }
        val file = File(bumperDir, "anilab_intro_v2_${width}x${height}.mp4")
        if (file.exists() && file.length() > 16_000L) return file
        return runCatching {
            encodeAniLabIntroBumper(file, width, height)
            file.takeIf { it.exists() && it.length() > 10_000L }
        }.getOrElse {
            file.delete()
            null
        }
    }

    /**
     * Generates a sleek ~2.2s Netflix-style AniLab intro bumper on pure black background:
     * fade-in + subtle zoom-in with crimson glow -> hold bright & clear -> fade-out to black.
     */
    private fun encodeAniLabIntroBumper(outFile: File, width: Int, height: Int) {
        val fps = 30
        val totalFrames = 66 // 2.2 seconds
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC

        val format = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * 2).coerceIn(1_200_000, 4_500_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val logoBitmap = loadLogoBitmap(maxSidePx = (min(width, height) * 0.32f).toInt().coerceIn(120, 340))
        val codec = MediaCodec.createEncoderByType(mime)
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = codec.createInputSurface()
            codec.start()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val bufferInfo = MediaCodec.BufferInfo()
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textSize = (min(width, height) * 0.092f).coerceIn(32f, 88f)
                letterSpacing = 0.24f
            }
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val dstRect = RectF()

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) codec.signalEndOfInputStream()
                while (true) {
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(!muxerStarted) { "Format changed twice" }
                            trackIndex = muxer!!.addTrack(codec.outputFormat)
                            muxer!!.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val encodedData = codec.getOutputBuffer(outIdx)
                            if (encodedData != null && bufferInfo.size > 0 &&
                                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                muxerStarted
                            ) {
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                muxer!!.writeSampleData(trackIndex, encodedData, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            val cx = width / 2f
            val cy = height / 2f
            val glowRadius = min(width, height) * 0.46f

            for (frameIdx in 0 until totalFrames) {
                val t = frameIdx.toFloat() / (totalFrames - 1).toFloat()
                // Crisp fade-in [0..0.24], solid hold [0.24..0.72], smooth fade-out to black [0.72..1.0]
                val alpha = when {
                    t < 0.24f -> smoothStep(t / 0.24f)
                    t > 0.72f -> 1f - smoothStep((t - 0.72f) / 0.28f)
                    else -> 1f
                }.coerceIn(0f, 1f)
                val scale = 0.88f + 0.14f * smoothStep(t.coerceIn(0f, 1f))

                val canvas: Canvas = inputSurface.lockCanvas(null)
                try {
                    canvas.drawColor(Color.BLACK)
                    if (alpha > 0.01f) {
                        val glowAlpha = (alpha * 130f).toInt().coerceIn(0, 255)
                        glowPaint.shader = RadialGradient(
                            cx,
                            cy,
                            glowRadius,
                            intArrayOf(
                                Color.argb(glowAlpha, 217, 35, 46),
                                Color.argb(glowAlpha / 3, 217, 35, 46),
                                Color.TRANSPARENT
                            ),
                            floatArrayOf(0f, 0.48f, 1f),
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(cx, cy, glowRadius, glowPaint)

                        canvas.save()
                        canvas.translate(cx, cy)
                        canvas.scale(scale, scale)

                        if (logoBitmap != null) {
                            val bw = logoBitmap.width.toFloat()
                            val bh = logoBitmap.height.toFloat()
                            val gap = min(width, height) * 0.032f
                            val textOffset = textPaint.textSize * 0.72f
                            val totalH = bh + gap + textOffset
                            val topY = -totalH / 2f
                            dstRect.set(-bw / 2f, topY, bw / 2f, topY + bh)
                            bitmapPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
                            canvas.drawBitmap(logoBitmap, null, dstRect, bitmapPaint)
                            textPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
                            canvas.drawText("ANILAB", 0f, dstRect.bottom + gap + textOffset * 0.72f, textPaint)
                        } else {
                            textPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
                            canvas.drawText("ANILAB", 0f, textPaint.textSize * 0.35f, textPaint)
                        }
                        canvas.restore()
                    }
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }
                drainEncoder(endOfStream = false)
            }
            drainEncoder(endOfStream = true)
        } finally {
            logoBitmap?.recycle()
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    /**
     * Prepends the intro bumper video AND synthesizes a matching silent AAC audio lead-in
     * so every Android Gallery player maintains full audio sync and never mutes the episode.
     */
    private fun prependBumperWithSyncedAudio(
        bumperFile: File,
        mainFile: File,
        outFile: File
    ): Boolean {
        val bumperExtractor = MediaExtractor()
        val mainVideoExtractor = MediaExtractor()
        val mainAudioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        val ok = runCatching {
            bumperExtractor.setDataSource(bumperFile.absolutePath)
            mainVideoExtractor.setDataSource(mainFile.absolutePath)

            val bumperVideoIdx = findTrackIndex(bumperExtractor, "video/")
            val mainVideoIdx = findTrackIndex(mainVideoExtractor, "video/")
            if (bumperVideoIdx < 0 || mainVideoIdx < 0) return@runCatching false

            val bumperFmt = bumperExtractor.getTrackFormat(bumperVideoIdx)
            val mainVideoFmt = mainVideoExtractor.getTrackFormat(mainVideoIdx)
            val bumperMime = bumperFmt.getString(MediaFormat.KEY_MIME).orEmpty()
            val mainVideoMime = mainVideoFmt.getString(MediaFormat.KEY_MIME).orEmpty()
            val bumperW = bumperFmt.getInteger(MediaFormat.KEY_WIDTH)
            val bumperH = bumperFmt.getInteger(MediaFormat.KEY_HEIGHT)
            val mainW = mainVideoFmt.getInteger(MediaFormat.KEY_WIDTH)
            val mainH = mainVideoFmt.getInteger(MediaFormat.KEY_HEIGHT)

            if (!bumperMime.equals(mainVideoMime, ignoreCase = true) ||
                bumperW != mainW ||
                bumperH != mainH
            ) {
                return@runCatching false
            }

            mainAudioExtractor.setDataSource(mainFile.absolutePath)
            val mainAudioIdx = findTrackIndex(mainAudioExtractor, "audio/")
            val mainAudioFmt = if (mainAudioIdx >= 0) mainAudioExtractor.getTrackFormat(mainAudioIdx) else null
            val mainAudioMime = mainAudioFmt?.getString(MediaFormat.KEY_MIME).orEmpty()
            val hasMainAudio = mainAudioIdx >= 0 && mainAudioFmt != null

            // Check AAC compatibility when main video has audio
            val sampleRate = if (hasMainAudio && mainAudioFmt!!.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                mainAudioFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                48_000
            }
            val channelCount = if (hasMainAudio && mainAudioFmt!!.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                mainAudioFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            } else {
                2
            }

            // Collect bumper video frames first so we know exact duration
            val frameStepUs = 1_000_000L / 30L
            bumperExtractor.selectTrack(bumperVideoIdx)
            val bumperFrames = ArrayList<Pair<ByteArray, Int>>()
            val readBuf = ByteBuffer.allocateDirect(2 * 1024 * 1024)
            while (true) {
                readBuf.clear()
                val size = bumperExtractor.readSampleData(readBuf, 0)
                if (size < 0) break
                val bytes = ByteArray(size)
                readBuf.get(bytes)
                val flags = if ((bumperExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                bumperFrames.add(bytes to flags)
                bumperExtractor.advance()
            }
            if (bumperFrames.isEmpty()) return@runCatching false
            val bumperOffsetUs = bumperFrames.size * frameStepUs

            // If source has audio, synthesize matching silent AAC frames for the exact bumper duration.
            // If silent AAC cannot be synthesized (e.g. non-AAC source codec), skip bumper so audio is never lost.
            val silentAudioSamples: List<Pair<ByteArray, Long>> = if (hasMainAudio) {
                if (!mainAudioMime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)) {
                    return@runCatching false
                }
                val encoded = encodeSilentAac(sampleRate, channelCount, bumperOffsetUs)
                if (encoded.isEmpty()) return@runCatching false
                encoded
            } else {
                emptyList()
            }

            if (outFile.exists()) outFile.delete()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVideoTrack = muxer!!.addTrack(mainVideoFmt)
            val outAudioTrack = if (hasMainAudio) muxer!!.addTrack(mainAudioFmt!!) else -1
            muxer!!.start()
            muxerStarted = true

            val info = MediaCodec.BufferInfo()
            val wrapBuf = ByteBuffer.allocateDirect(2 * 1024 * 1024)

            // 1. Write bumper video samples (0..bumperOffsetUs)
            var lastVideoPts = -1L
            bumperFrames.forEachIndexed { idx, (bytes, flags) ->
                wrapBuf.clear()
                wrapBuf.put(bytes)
                wrapBuf.flip()
                val pts = idx * frameStepUs
                info.offset = 0
                info.size = bytes.size
                info.presentationTimeUs = pts
                info.flags = flags
                muxer!!.writeSampleData(outVideoTrack, wrapBuf, info)
                lastVideoPts = pts
            }

            // 2. Write bumper silent AAC samples (0..bumperOffsetUs)
            var lastAudioPts = -1L
            if (outAudioTrack >= 0) {
                silentAudioSamples.forEach { (bytes, pts) ->
                    if (bytes.isEmpty() || pts <= lastAudioPts) return@forEach
                    wrapBuf.clear()
                    wrapBuf.put(bytes)
                    wrapBuf.flip()
                    info.offset = 0
                    info.size = bytes.size
                    info.presentationTimeUs = pts
                    info.flags = 0
                    muxer!!.writeSampleData(outAudioTrack, wrapBuf, info)
                    lastAudioPts = pts
                }
            }

            // 3. Copy main video & main audio independently with aligned monotonic PTS
            mainVideoExtractor.selectTrack(mainVideoIdx)
            val firstMainVideoPts = mainVideoExtractor.sampleTime.coerceAtLeast(0L)
            var firstMainAudioPts = firstMainVideoPts
            var hasMoreAudio = false
            if (hasMainAudio) {
                mainAudioExtractor.selectTrack(mainAudioIdx)
                val t = mainAudioExtractor.sampleTime
                if (t >= 0L) {
                    firstMainAudioPts = t
                    hasMoreAudio = true
                }
            }
            val baseMainPts = min(firstMainVideoPts, firstMainAudioPts)
            val videoStartUs = maxOf(bumperOffsetUs, lastVideoPts + frameStepUs)
            val audioStartUs = maxOf(bumperOffsetUs, if (lastAudioPts >= 0L) lastAudioPts + 1_000L else bumperOffsetUs)
            val alignedOffsetUs = maxOf(videoStartUs, audioStartUs)

            val audioSampleBuf = ByteBuffer.allocateDirect(512 * 1024)
            var copiedAudioSamples = 0L
            var hasMoreVideo = mainVideoExtractor.sampleTime >= 0L

            while (hasMoreVideo || hasMoreAudio) {
                val nextVidPts = if (hasMoreVideo) mainVideoExtractor.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE
                val nextAudPts = if (hasMoreAudio) mainAudioExtractor.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE

                if (hasMoreVideo && nextVidPts <= nextAudPts) {
                    wrapBuf.clear()
                    val size = mainVideoExtractor.readSampleData(wrapBuf, 0)
                    if (size < 0) {
                        hasMoreVideo = false
                    } else {
                        val relPts = (mainVideoExtractor.sampleTime - baseMainPts).coerceAtLeast(0L)
                        var outPts = alignedOffsetUs + relPts
                        if (outPts <= lastVideoPts) outPts = lastVideoPts + 1L
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = outPts
                        info.flags = if ((mainVideoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer!!.writeSampleData(outVideoTrack, wrapBuf, info)
                        lastVideoPts = outPts
                        hasMoreVideo = mainVideoExtractor.advance()
                    }
                } else if (hasMoreAudio && outAudioTrack >= 0) {
                    audioSampleBuf.clear()
                    val size = mainAudioExtractor.readSampleData(audioSampleBuf, 0)
                    if (size < 0) {
                        hasMoreAudio = false
                    } else {
                        val relPts = (mainAudioExtractor.sampleTime - baseMainPts).coerceAtLeast(0L)
                        var outPts = alignedOffsetUs + relPts
                        if (outPts <= lastAudioPts) outPts = lastAudioPts + 1L
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = outPts
                        info.flags = if ((mainAudioExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer!!.writeSampleData(outAudioTrack, audioSampleBuf, info)
                        lastAudioPts = outPts
                        copiedAudioSamples++
                        hasMoreAudio = mainAudioExtractor.advance()
                    }
                } else {
                    break
                }
            }

            if (hasMainAudio && copiedAudioSamples == 0L) {
                return@runCatching false
            }
            true
        }.getOrElse {
            false
        }.also {
            runCatching { bumperExtractor.release() }
            runCatching { mainVideoExtractor.release() }
            runCatching { mainAudioExtractor.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }

        if (!ok || !outFile.exists() || outFile.length() <= 0L) {
            outFile.delete()
            return false
        }
        // Final safety guard: never publish a muted file when source contained audio
        if (hasTrack(mainFile, "audio/") && !hasTrack(outFile, "audio/")) {
            outFile.delete()
            return false
        }
        return true
    }

    private fun encodeSilentAac(
        sampleRate: Int,
        channelCount: Int,
        durationUs: Long
    ): List<Pair<ByteArray, Long>> {
        val mime = MediaFormat.MIMETYPE_AUDIO_AAC
        val codec = MediaCodec.createEncoderByType(mime)
        val out = ArrayList<Pair<ByteArray, Long>>()
        try {
            val format = MediaFormat.createAudioFormat(mime, sampleRate, channelCount).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, if (channelCount == 1) 64_000 else 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val bytesPerFrame = 2 * channelCount // 16-bit PCM
            val samplesPerChunk = 1024
            val chunkBytes = ByteArray(samplesPerChunk * bytesPerFrame) // all zeros = silence
            val totalSamplesNeeded = (durationUs * sampleRate) / 1_000_000L
            var submittedSamples = 0L
            var inputDone = false
            var outputDone = false
            var eosRetries = 0
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            if (submittedSamples >= totalSamplesNeeded) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    (submittedSamples * 1_000_000L) / sampleRate,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                inBuf.put(chunkBytes)
                                val ptsUs = (submittedSamples * 1_000_000L) / sampleRate
                                codec.queueInputBuffer(inIdx, 0, chunkBytes.size, ptsUs, 0)
                                submittedSamples += samplesPerChunk
                            }
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                when {
                    outIdx >= 0 -> {
                        eosRetries = 0
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val data = ByteArray(info.size)
                            outBuf.get(data)
                            out.add(data to info.presentationTimeUs.coerceAtLeast(0L))
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> {
                        eosRetries++
                        if (eosRetries >= 200) break
                    }
                }
            }
        } catch (_: Throwable) {
            return emptyList()
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
        return out
    }

    /**
     * Remuxes an HLS download folder to MP4, supporting BOTH:
     * 1) Split multi-audio folders written by HlsEpisodeDownloader (`video/` + `audio/`)
     * 2) Combined single-folder fMP4 (`init*.mp4` + `*.m4s`) or MPEG-TS (`*.ts`)
     */
    private fun remuxHlsFolderToMp4(folder: File, outFile: File): File? {
        val videoDir = File(folder, "video")
        val audioDir = File(folder, "audio")
        if (videoDir.isDirectory && audioDir.isDirectory) {
            val tempVideo = File(outFile.parentFile, "${outFile.nameWithoutExtension}_v.mp4")
            val tempAudio = File(outFile.parentFile, "${outFile.nameWithoutExtension}_a.mp4")
            try {
                val vidMp4 = remuxSingleMediaFolderToMp4(videoDir, tempVideo) ?: return null
                val audMp4 = remuxSingleMediaFolderToMp4(audioDir, tempAudio)
                return if (audMp4 != null) {
                    muxSeparateVideoAndAudio(vidMp4, audMp4, outFile)
                } else {
                    vidMp4.copyTo(outFile, overwrite = true)
                    outFile.takeIf { it.exists() && it.length() > 0L }
                }
            } finally {
                tempVideo.delete()
                tempAudio.delete()
            }
        }
        return remuxSingleMediaFolderToMp4(folder, outFile)
    }

    private fun remuxSingleMediaFolderToMp4(folder: File, outFile: File): File? {
        val initFile = folder.listFiles()
            ?.firstOrNull { it.name.startsWith("init", true) && it.extension.equals("mp4", true) }
        val m4sSegments = folder.listFiles()
            ?.filter {
                it.isFile && (
                    it.extension.equals("m4s", true) ||
                        (it.name.startsWith("seg_", true) && it.extension.equals("mp4", true))
                    )
            }
            ?.sortedBy { it.name }
            .orEmpty()
        if (initFile != null && m4sSegments.isNotEmpty()) {
            return runCatching {
                FileOutputStream(outFile).use { fos ->
                    FileInputStream(initFile).use { it.copyTo(fos) }
                    m4sSegments.forEach { seg -> FileInputStream(seg).use { it.copyTo(fos) } }
                }
                outFile.takeIf { it.exists() && it.length() > 0L }
            }.getOrNull()
        }

        val tsOrAacSegments = folder.listFiles()
            ?.filter {
                it.isFile && (it.extension.equals("ts", true) || it.extension.equals("aac", true))
            }
            ?.sortedBy { it.name }
            .orEmpty()
        if (tsOrAacSegments.isEmpty()) return null

        val ext = if (tsOrAacSegments.first().extension.equals("aac", true)) "aac" else "ts"
        val mergedRaw = File(outFile.parentFile, "${outFile.nameWithoutExtension}_merged.$ext")
        return try {
            FileOutputStream(mergedRaw).use { fos ->
                tsOrAacSegments.forEach { seg -> FileInputStream(seg).use { it.copyTo(fos) } }
            }
            remuxSingleTsToMp4(mergedRaw, outFile)
        } finally {
            mergedRaw.delete()
        }
    }

    private fun muxSeparateVideoAndAudio(videoFile: File, audioFile: File, outFile: File): File? {
        val vExt = MediaExtractor()
        val aExt = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        return runCatching {
            vExt.setDataSource(videoFile.absolutePath)
            aExt.setDataSource(audioFile.absolutePath)
            val vIdx = findTrackIndex(vExt, "video/")
            val aIdx = findTrackIndex(aExt, "audio/")
            if (vIdx < 0) return@runCatching null

            if (outFile.exists()) outFile.delete()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outV = muxer!!.addTrack(vExt.getTrackFormat(vIdx))
            val outA = if (aIdx >= 0) muxer!!.addTrack(aExt.getTrackFormat(aIdx)) else -1
            muxer!!.start()
            started = true

            vExt.selectTrack(vIdx)
            if (outA >= 0) aExt.selectTrack(aIdx)

            val buf = ByteBuffer.allocateDirect(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var lastVPts = -1L
            var lastAPts = -1L
            var moreV = vExt.sampleTime >= 0L
            var moreA = outA >= 0 && aExt.sampleTime >= 0L

            while (moreV || moreA) {
                val vPts = if (moreV) vExt.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE
                val aPts = if (moreA) aExt.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE
                if (moreV && vPts <= aPts) {
                    buf.clear()
                    val size = vExt.readSampleData(buf, 0)
                    if (size < 0) {
                        moreV = false
                    } else {
                        var pts = vPts
                        if (pts <= lastVPts) pts = lastVPts + 1L
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = pts
                        info.flags = if ((vExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer!!.writeSampleData(outV, buf, info)
                        lastVPts = pts
                        moreV = vExt.advance()
                    }
                } else if (moreA && outA >= 0) {
                    buf.clear()
                    val size = aExt.readSampleData(buf, 0)
                    if (size < 0) {
                        moreA = false
                    } else {
                        var pts = aPts
                        if (pts <= lastAPts) pts = lastAPts + 1L
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = pts
                        info.flags = if ((aExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer!!.writeSampleData(outA, buf, info)
                        lastAPts = pts
                        moreA = aExt.advance()
                    }
                } else {
                    break
                }
            }
            outFile.takeIf { it.exists() && it.length() > 0L }
        }.getOrElse {
            outFile.delete()
            null
        }.also {
            runCatching { vExt.release() }
            runCatching { aExt.release() }
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun remuxSingleTsToMp4(tsFile: File, outFile: File): File? {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        return runCatching {
            extractor.setDataSource(tsFile.absolutePath)
            val videoIdx = findTrackIndex(extractor, "video/")
            val audioIdx = findTrackIndex(extractor, "audio/")
            if (videoIdx < 0 && audioIdx < 0) return@runCatching null

            if (outFile.exists()) outFile.delete()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVideo = if (videoIdx >= 0) muxer!!.addTrack(extractor.getTrackFormat(videoIdx)) else -1
            val outAudio = if (audioIdx >= 0) muxer!!.addTrack(extractor.getTrackFormat(audioIdx)) else -1
            muxer!!.start()
            started = true

            if (videoIdx >= 0) extractor.selectTrack(videoIdx)
            if (audioIdx >= 0) extractor.selectTrack(audioIdx)
            val buffer = ByteBuffer.allocateDirect(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var lastVideoPts = -1L
            var lastAudioPts = -1L
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val rawPts = extractor.sampleTime.coerceAtLeast(0L)
                when (extractor.sampleTrackIndex) {
                    videoIdx -> if (outVideo >= 0) {
                        var pts = rawPts
                        if (pts <= lastVideoPts) pts = lastVideoPts + 1L
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = pts
                        info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer!!.writeSampleData(outVideo, buffer, info)
                        lastVideoPts = pts
                    }
                    audioIdx -> if (outAudio >= 0) {
                        var pts = rawPts
                        if (pts <= lastAudioPts) pts = lastAudioPts + 1L
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = pts
                        info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer!!.writeSampleData(outAudio, buffer, info)
                        lastAudioPts = pts
                    }
                }
                extractor.advance()
            }
            outFile.takeIf { it.exists() && it.length() > 0L }
        }.getOrElse {
            outFile.delete()
            null
        }.also {
            runCatching { extractor.release() }
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun readVideoDimensions(mp4File: File): Pair<Int, Int>? {
        val extractor = MediaExtractor()
        return runCatching {
            extractor.setDataSource(mp4File.absolutePath)
            val idx = findTrackIndex(extractor, "video/")
            if (idx < 0) return@runCatching null
            val fmt = extractor.getTrackFormat(idx)
            fmt.getInteger(MediaFormat.KEY_WIDTH) to fmt.getInteger(MediaFormat.KEY_HEIGHT)
        }.getOrNull().also {
            runCatching { extractor.release() }
        }
    }

    private fun hasTrack(mp4File: File, mimePrefix: String): Boolean {
        val extractor = MediaExtractor()
        return runCatching {
            extractor.setDataSource(mp4File.absolutePath)
            findTrackIndex(extractor, mimePrefix) >= 0
        }.getOrDefault(false).also {
            runCatching { extractor.release() }
        }
    }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix, ignoreCase = true)) return i
        }
        return -1
    }

    private fun publishVideoToMediaStore(sourceFile: File, displayName: String, mimeType: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AniLab")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore entry")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input -> input.copyTo(out) }
                } ?: error("Could not open MediaStore stream")
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "AniLab"
            ).apply { mkdirs() }
            val dest = File(dir, displayName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(dest).use { out -> input.copyTo(out) }
            }
        }
    }

    private fun publishCompanionSrt(fileName: String, srtText: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Files.FileColumns.DISPLAY_NAME, fileName)
                put(MediaStore.Files.FileColumns.MIME_TYPE, "application/x-subrip")
                put(MediaStore.Files.FileColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AniLab")
                put(MediaStore.Files.FileColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Files.getContentUri("external"), values) ?: return
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(srtText.toByteArray(Charsets.UTF_8))
                }
                values.clear()
                values.put(MediaStore.Files.FileColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (_: Throwable) {
                resolver.delete(uri, null, null)
            }
        }
    }

    private fun convertSubtitleToSrt(raw: String): String {
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isEmpty()) return ""
        val lines = normalized.lines()
        val out = StringBuilder()
        var idx = 1
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.equals("WEBVTT", true) || line.startsWith("NOTE", true) || line.isEmpty()) {
                i++
                continue
            }
            if (line.contains("-->")) {
                val timeLine = line
                    .substringBefore(" align:")
                    .substringBefore(" position:")
                    .substringBefore(" line:")
                    .replace('.', ',')
                val parts = timeLine.split("-->").map { normalizeSrtTimestamp(it.trim()) }
                if (parts.size == 2) {
                    val cueLines = mutableListOf<String>()
                    i++
                    while (i < lines.size && lines[i].isNotBlank()) {
                        cueLines += lines[i].trim()
                        i++
                    }
                    if (cueLines.isNotEmpty()) {
                        out.append(idx++).append('\n')
                        out.append(parts[0]).append(" --> ").append(parts[1]).append('\n')
                        cueLines.forEach { out.append(it).append('\n') }
                        out.append('\n')
                    }
                    continue
                }
            }
            i++
        }
        return out.toString().trim()
    }

    private fun normalizeSrtTimestamp(raw: String): String {
        val clean = raw.replace('.', ',')
        val colonCount = clean.count { it == ':' }
        return if (colonCount == 1) "00:$clean" else clean
    }

    private fun loadLogoBitmap(maxSidePx: Int): Bitmap? {
        return runCatching {
            val drawable = ContextCompat.getDrawable(context, R.drawable.ic_app) ?: return@runCatching null
            val bmp = Bitmap.createBitmap(maxSidePx, maxSidePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, maxSidePx, maxSidePx)
            drawable.draw(canvas)
            bmp
        }.getOrNull()
    }

    private fun buildSafeFileBaseName(title: String, episodeNumber: Int): String {
        val cleaned = title
            .replace(Regex("""[^a-zA-Z0-9 _-]"""), "")
            .trim()
            .replace(Regex("""\s+"""), "_")
            .take(48)
            .ifBlank { "AniLab" }
        return "${cleaned}_Ep_${episodeNumber.toString().padStart(2, '0')}"
    }

    private fun makeEven(value: Int): Int = if (value % 2 == 0) value else value - 1

    private fun smoothStep(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }
}
