package com.plenara.app.agent

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.ceil
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** One slide of a video export, with its place on the timeline. */
data class VideoSlidePlan(
    /** 0 = cover, 1.. = deck slides in order. */
    val index: Int,
    val isCover: Boolean,
    val title: String,
    val paragraphs: List<DeckParagraph>,
    /** Narration text for this slide ("" on the cover / when absent). */
    val narration: String,
    val durationMs: Long,
    val startMs: Long,
)

/**
 * Pure planning logic for deck -> MP4 export: slide durations, frame
 * counts and text wrapping. No Android dependency, unit-testable.
 *
 * Duration rules per slide:
 * - narration audio present: audio length + a short tail pause;
 * - narration text only: estimated from character count
 *   (about 4.2 Chinese chars/second), clamped;
 * - neither: a fixed [FIXED_SLIDE_MS].
 */
object VideoPlan {

    const val WIDTH = 1280
    const val HEIGHT = 720

    /** Static slides need few frames; 10 fps keeps files small. */
    const val FPS = 10
    const val FIXED_SLIDE_MS = 4_000L
    const val COVER_MS = 2_500L
    const val AUDIO_TAIL_MS = 400L
    const val MIN_SLIDE_MS = 2_000L
    const val MAX_SLIDE_MS = 180_000L
    const val MAX_VIDEO_SLIDES = 120
    const val MAX_TOTAL_MS = 20 * 60 * 1_000L

    /** Narration for a slide: script lines first, then the speaker note. */
    fun narrationFor(slide: SlideData): String {
        val script = slide.script.map { it.say.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        if (script.isNotBlank()) return script
        return slide.note.trim()
    }

    /** Estimated speaking time for [text]; blank text gets the fixed slot. */
    fun estimateNarrationMs(text: String): Long {
        val chars = text.count { !it.isWhitespace() }
        if (chars == 0) return FIXED_SLIDE_MS
        // ~4.2 chars/sec for Chinese narration at normal pace.
        return (chars * 1_000L / 42 * 10)
            .coerceIn(FIXED_SLIDE_MS, 60_000L)
    }

    /**
     * Builds the timeline: cover + one entry per slide (capped at
     * [MAX_VIDEO_SLIDES]). [audioDurationsMs] aligns with deck slides
     * (cover excluded); null / missing entries fall back to estimation.
     */
    fun plan(
        deck: DeckData,
        audioDurationsMs: List<Long?> = emptyList(),
    ): List<VideoSlidePlan> {
        val slides = deck.slides.take(MAX_VIDEO_SLIDES)
        val out = ArrayList<VideoSlidePlan>(slides.size + 1)
        var startMs = 0L
        out += VideoSlidePlan(
            index = 0,
            isCover = true,
            title = deck.title.trim().ifBlank { "未命名讲义" },
            paragraphs = emptyList(),
            narration = "",
            durationMs = COVER_MS,
            startMs = 0L,
        )
        startMs += COVER_MS
        slides.forEachIndexed { i, slide ->
            val narration = narrationFor(slide)
            val audioMs = audioDurationsMs.getOrNull(i)
            val durationMs = if (audioMs != null && audioMs > 0) {
                (audioMs + AUDIO_TAIL_MS).coerceIn(MIN_SLIDE_MS, MAX_SLIDE_MS)
            } else {
                estimateNarrationMs(narration)
            }
            out += VideoSlidePlan(
                index = i + 1,
                isCover = false,
                title = slide.title.trim().ifBlank { "第 ${i + 1} 页" },
                paragraphs = DeckExport.slideParagraphs(slide.body),
                narration = narration,
                durationMs = durationMs,
                startMs = startMs,
            )
            startMs += durationMs
        }
        return out
    }

    fun totalMs(plan: List<VideoSlidePlan>): Long =
        plan.lastOrNull()?.let { it.startMs + it.durationMs } ?: 0L

    /** Frames needed to cover [totalMs] at [fps] (at least one). */
    fun frameCount(totalMs: Long, fps: Int = FPS): Long =
        maxOf(1L, ceil(totalMs * fps / 1_000.0).toLong())

    /** Frames one slide occupies; the last slide absorbs rounding. */
    fun slideFrameCount(slide: VideoSlidePlan, fps: Int = FPS): Long =
        maxOf(1L, (slide.durationMs * fps + 999) / 1_000)

    /** Index into [plan] of the slide visible at [timeMs]. */
    fun slideIndexAt(plan: List<VideoSlidePlan>, timeMs: Long): Int {
        if (plan.isEmpty()) return -1
        var result = 0
        for ((i, slide) in plan.withIndex()) {
            if (timeMs >= slide.startMs) result = i else break
        }
        return result
    }

    /**
     * Greedy character wrap (CJK-friendly: breaks anywhere, keeps Latin
     * words together when they fit on a line by themselves). Explicit
     * newlines are honored. [measure] returns rendered width.
     */
    fun wrapText(
        text: String,
        maxWidth: Float,
        measure: (String) -> Float,
    ): List<String> {
        if (maxWidth <= 0f) return listOf(text)
        val lines = mutableListOf<String>()
        for (rawLine in text.replace("\r\n", "\n").split('\n')) {
            if (rawLine.isEmpty()) {
                lines += ""
                continue
            }
            var current = StringBuilder()
            var i = 0
            while (i < rawLine.length) {
                // Take a Latin word as one unit when possible.
                var end = i + 1
                if (rawLine[i].isLetterOrDigit() && rawLine[i].code < 128) {
                    while (end < rawLine.length &&
                        rawLine[end].isLetterOrDigit() &&
                        rawLine[end].code < 128
                    ) {
                        end++
                    }
                }
                val unit = rawLine.substring(i, end)
                val candidate = current.toString() + unit
                when {
                    measure(candidate) <= maxWidth -> {
                        current.append(unit)
                        i = end
                    }
                    current.isEmpty() -> {
                        // Single unit wider than the line: hard-break it.
                        var cut = unit.length
                        while (cut > 1 &&
                            measure(unit.substring(0, cut)) > maxWidth
                        ) {
                            cut--
                        }
                        lines += unit.substring(0, cut)
                        i += cut
                    }
                    else -> {
                        lines += current.toString().trimEnd()
                        current = StringBuilder()
                        if (unit == " ") i = end
                    }
                }
            }
            if (current.isNotEmpty() || rawLine.isBlank()) {
                lines += current.toString().trimEnd()
            }
        }
        return lines
    }
}

/** Outcome of a finished export. */
data class VideoExportResult(
    val file: File,
    val slideCount: Int,
    val durationMs: Long,
    /** True when an AAC narration track was muxed in. */
    val hasAudio: Boolean,
    /**
     * Honest degradation note for the UI (silent video, partial
     * narration, truncated deck); null when nothing degraded.
     */
    val disclosure: String?,
)

class VideoExportException(message: String) : Exception(message)

/**
 * Deck -> MP4 (H.264 + optional AAC narration) via MediaCodec/MediaMuxer.
 *
 * Video frames are rendered with Canvas onto a 1280x720 bitmap per slide,
 * converted to YUV420 and fed to the encoder as byte buffers so every
 * frame carries an exact presentation timestamp (a Canvas input surface
 * would stamp frames with wall-clock time and break slide timing).
 *
 * Narration: caller supplies one mp3 per deck slide (from the model TTS
 * cache; null = no audio for that slide). Each mp3 is pre-decoded to
 * verify it and measure its length; undecodable clips degrade that slide
 * to silence. If no slide has usable audio the MP4 is silent and
 * [VideoExportResult.disclosure] says so — the UI must surface it.
 * Audio is decoded to PCM, resampled to 44.1 kHz stereo, padded with
 * silence to each slide's slot, encoded as AAC-LC and muxed interleaved
 * slide by slide so timestamps stay monotonic on both tracks.
 */
object VideoExport {

    const val MP4_MIME = "video/mp4"

    private const val VIDEO_BITRATE = 2_500_000
    private const val AUDIO_SAMPLE_RATE = 44_100
    private const val AUDIO_CHANNELS = 2
    private const val AUDIO_BITRATE = 96_000
    private const val DEQUEUE_TIMEOUT_US = 10_000L

    /** Directory (under cache) exports are written to; shareable. */
    fun exportDir(context: Context): File =
        File(context.cacheDir, "video-exports").apply { mkdirs() }

    /** Share-sheet intent for an exported file (FileProvider, read grant). */
    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            context.packageName + ".fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = MP4_MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Exports [deck] to [outputDir]. [audioFiles] aligns with deck
     * slides (cover excluded). [onProgress] receives 0f..1f plus a stage
     * label on the calling thread's dispatcher context switches — treat
     * it as a plain callback and post to UI state as needed.
     * Cancellation deletes the partial file.
     */
    suspend fun export(
        deck: DeckData,
        outputDir: File,
        audioFiles: List<File?> = emptyList(),
        silentReason: String? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): VideoExportResult {
        if (deck.slides.isEmpty()) {
            throw VideoExportException("讲义还没有页面，无法导出视频")
        }
        return withContext(Dispatchers.Default) {
            onProgress(0.02f, "准备讲稿音频")
            // Pre-decode narration: verifies decodability and measures
            // exact durations before the muxer (whose tracks are fixed
            // once started) exists. Unusable clips become silence.
            val slideCount = minOf(deck.slides.size, VideoPlan.MAX_VIDEO_SLIDES)
            val pcmBySlide = ArrayList<ShortArray?>(slideCount)
            var usableAudio = 0
            var droppedAudio = 0
            for (i in 0 until slideCount) {
                currentCoroutineContext().ensureActive()
                val file = audioFiles.getOrNull(i)
                val pcm = if (file != null && file.isFile && file.length() > 0) {
                    decodeToStereoPcm(file)
                } else {
                    null
                }
                if (file != null && pcm == null) droppedAudio++
                if (pcm != null) usableAudio++
                pcmBySlide += pcm
            }
            val durations = pcmBySlide.map { pcm ->
                pcm?.let {
                    it.size / AUDIO_CHANNELS * 1_000L / AUDIO_SAMPLE_RATE
                }
            }
            val plan = VideoPlan.plan(deck, durations)
            val totalMs = VideoPlan.totalMs(plan)
            if (totalMs > VideoPlan.MAX_TOTAL_MS) {
                throw VideoExportException(
                    "视频总时长超过 ${VideoPlan.MAX_TOTAL_MS / 60_000} 分钟上限，" +
                        "请减少页数后重试",
                )
            }
            val hasAudio = usableAudio > 0
            val disclosure = buildDisclosure(
                deckSlides = deck.slides.size,
                exportedSlides = slideCount,
                hasAudio = hasAudio,
                droppedAudio = droppedAudio,
                silentReason = silentReason,
            )

            outputDir.mkdirs()
            val outFile = File(outputDir, DeckExport.fileName(deck, "mp4"))
            val partFile = File(outputDir, outFile.name + ".part")
            partFile.delete()
            try {
                encode(
                    deck = deck,
                    plan = plan,
                    pcmBySlide = pcmBySlide,
                    hasAudio = hasAudio,
                    output = partFile,
                    onProgress = onProgress,
                )
                if (!partFile.renameTo(outFile)) {
                    partFile.copyTo(outFile, overwrite = true)
                    partFile.delete()
                }
            } catch (e: CancellationException) {
                partFile.delete()
                throw e
            } catch (e: VideoExportException) {
                partFile.delete()
                throw e
            } catch (e: Exception) {
                partFile.delete()
                throw VideoExportException(
                    "视频导出失败：${e.message ?: "编码器异常"}",
                )
            }
            onProgress(1f, "导出完成")
            VideoExportResult(
                file = outFile,
                slideCount = slideCount,
                durationMs = totalMs,
                hasAudio = hasAudio,
                disclosure = disclosure,
            )
        }
    }

    private fun buildDisclosure(
        deckSlides: Int,
        exportedSlides: Int,
        hasAudio: Boolean,
        droppedAudio: Int,
        silentReason: String?,
    ): String? {
        val notes = mutableListOf<String>()
        if (!hasAudio) {
            notes += silentReason
                ?: "未配置模型语音，本视频为无声版（仅画面）"
        } else if (droppedAudio > 0) {
            notes += "$droppedAudio 页旁白音频不可用，对应页面为静音"
        }
        if (deckSlides > exportedSlides) {
            notes += "讲义共 $deckSlides 页，视频仅包含前 $exportedSlides 页"
        }
        return notes.joinToString("；").takeIf { it.isNotEmpty() }
    }

    // ---- encoding ------------------------------------------------------

    private suspend fun encode(
        deck: DeckData,
        plan: List<VideoSlidePlan>,
        pcmBySlide: List<ShortArray?>,
        hasAudio: Boolean,
        output: File,
        onProgress: (Float, String) -> Unit,
    ) {
        val videoCodec = createVideoEncoder()
        val audioCodec = if (hasAudio) createAudioEncoder() else null
        var muxer: MediaMuxer? = null
        try {
            videoCodec.start()
            audioCodec?.start()
            // Both encoder formats must be known before tracks are added;
            // the muxer cannot accept tracks after start().
            val videoFormat = awaitOutputFormat(videoCodec)
                ?: throw VideoExportException("视频编码器未就绪")
            val audioFormat = audioCodec?.let {
                awaitOutputFormat(it)
                    ?: throw VideoExportException("音频编码器未就绪")
            }
            val activeMuxer = MediaMuxer(
                output.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
            )
            muxer = activeMuxer
            val videoTrack = activeMuxer.addTrack(videoFormat)
            val audioTrack = if (audioFormat != null) {
                activeMuxer.addTrack(audioFormat)
            } else {
                -1
            }
            activeMuxer.start()

            val totalFrames = VideoPlan.frameCount(VideoPlan.totalMs(plan))
            var framesQueued = 0L
            var audioFramesFed = 0L // per-channel samples fed to AAC
            val videoInfo = MediaCodec.BufferInfo()
            val audioInfo = MediaCodec.BufferInfo()

            fun drainVideo(endOfStream: Boolean) {
                drainEncoder(videoCodec, videoInfo, activeMuxer, videoTrack, endOfStream)
            }

            fun drainAudio(endOfStream: Boolean) {
                if (audioCodec != null && audioTrack >= 0) {
                    drainEncoder(audioCodec, audioInfo, activeMuxer, audioTrack, endOfStream)
                }
            }

            for (slide in plan) {
                currentCoroutineContext().ensureActive()
                onProgress(
                    0.05f + 0.9f * framesQueued / totalFrames.coerceAtLeast(1),
                    if (slide.isCover) {
                        "编码封面"
                    } else {
                        "编码第 ${slide.index} / ${plan.size - 1} 页"
                    },
                )
                val bitmap = renderSlide(deck, slide, plan.size - 1)
                val yuv = bitmapToYuv420(bitmap)
                bitmap.recycle()
                val slideFrames = VideoPlan.slideFrameCount(slide)
                for (frame in 0 until slideFrames) {
                    currentCoroutineContext().ensureActive()
                    val ptsUs = framesQueued * 1_000_000L / VideoPlan.FPS
                    queueVideoFrame(videoCodec, yuv, ptsUs) { drainVideo(false) }
                    framesQueued++
                    drainVideo(false)
                }
                if (audioCodec != null) {
                    // Cover has no narration: pure silence for its slot.
                    val pcm = if (slide.isCover) {
                        null
                    } else {
                        pcmBySlide.getOrNull(slide.index - 1)
                    }
                    val slotSamples =
                        slide.durationMs * AUDIO_SAMPLE_RATE / 1_000
                    audioFramesFed = feedAudioSlot(
                        codec = audioCodec,
                        pcm = pcm,
                        slotSamples = slotSamples,
                        framesFedSoFar = audioFramesFed,
                        drain = { drainAudio(false) },
                    )
                    drainAudio(false)
                }
            }

            // Flush both encoders.
            val videoEosPts = framesQueued * 1_000_000L / VideoPlan.FPS
            queueEndOfStream(videoCodec, videoEosPts) { drainVideo(false) }
            drainVideo(true)
            if (audioCodec != null) {
                queueEndOfStream(
                    audioCodec,
                    audioFramesFed * 1_000_000L / AUDIO_SAMPLE_RATE,
                ) { drainAudio(false) }
                drainAudio(true)
            }
            onProgress(0.98f, "封装 MP4")
            activeMuxer.stop()
        } finally {
            runCatching { videoCodec.stop() }
            videoCodec.release()
            if (audioCodec != null) {
                runCatching { audioCodec.stop() }
                audioCodec.release()
            }
            runCatching { muxer?.release() }
        }
    }

    private fun createVideoEncoder(): MediaCodec {
        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            VideoPlan.WIDTH,
            VideoPlan.HEIGHT,
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, VideoPlan.FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 5)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        return codec
    }

    private fun createAudioEncoder(): MediaCodec {
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            AUDIO_SAMPLE_RATE,
            AUDIO_CHANNELS,
        ).apply {
            setInteger(
                MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        return codec
    }

    /**
     * Polls for INFO_OUTPUT_FORMAT_CHANGED. Encoders report it right
     * after start; any sample arriving earlier is impossible because no
     * input has been queued yet.
     */
    private fun awaitOutputFormat(codec: MediaCodec): MediaFormat? {
        val info = MediaCodec.BufferInfo()
        repeat(200) {
            when (val index = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> return codec.outputFormat
                MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                else -> if (index >= 0) codec.releaseOutputBuffer(index, false)
            }
        }
        return null
    }

    /** Writes all currently available encoded samples to the muxer. */
    private fun drainEncoder(
        codec: MediaCodec,
        info: MediaCodec.BufferInfo,
        muxer: MediaMuxer,
        track: Int,
        endOfStream: Boolean,
    ) {
        var idleRounds = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(
                info,
                if (endOfStream) DEQUEUE_TIMEOUT_US else 0L,
            )
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return
                    // EOS flush: wait for the EOS sample, but never hang
                    // forever on a stuck encoder.
                    if (++idleRounds > 1_000) {
                        throw VideoExportException("编码器无响应，导出已中止")
                    }
                    continue
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                index >= 0 -> {
                    val buffer = codec.getOutputBuffer(index)
                    val isConfig =
                        info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (buffer != null && info.size > 0 && !isConfig) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buffer, info)
                    }
                    val eos =
                        info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(index, false)
                    if (eos) return
                    if (!endOfStream) continue
                }
                else -> return
            }
        }
    }

    private fun queueVideoFrame(
        codec: MediaCodec,
        yuv: Yuv420,
        ptsUs: Long,
        drain: () -> Unit,
    ) {
        val index = dequeueInput(codec, drain)
        val image = codec.getInputImage(index)
        if (image != null) {
            writePlane(image.planes[0], yuv.y, VideoPlan.WIDTH, VideoPlan.HEIGHT)
            writePlane(
                image.planes[1],
                yuv.u,
                VideoPlan.WIDTH / 2,
                VideoPlan.HEIGHT / 2,
            )
            writePlane(
                image.planes[2],
                yuv.v,
                VideoPlan.WIDTH / 2,
                VideoPlan.HEIGHT / 2,
            )
            codec.queueInputBuffer(index, 0, yuv.byteSize, ptsUs, 0)
        } else {
            // Fallback: packed I420 into the raw buffer (planar layout).
            val buffer = codec.getInputBuffer(index)
                ?: throw VideoExportException("视频编码器输入不可用")
            buffer.clear()
            buffer.put(yuv.y)
            buffer.put(yuv.u)
            buffer.put(yuv.v)
            codec.queueInputBuffer(index, 0, yuv.byteSize, ptsUs, 0)
        }
    }

    private fun writePlane(
        plane: android.media.Image.Plane,
        data: ByteArray,
        width: Int,
        height: Int,
    ) {
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (pixelStride == 1 && rowStride == width) {
            buffer.position(0)
            buffer.put(data, 0, width * height)
            return
        }
        for (row in 0 until height) {
            var pos = row * rowStride
            val srcBase = row * width
            if (pixelStride == 1) {
                buffer.position(pos)
                buffer.put(data, srcBase, width)
            } else {
                for (col in 0 until width) {
                    buffer.put(pos, data[srcBase + col])
                    pos += pixelStride
                }
            }
        }
    }

    private fun dequeueInput(codec: MediaCodec, drain: () -> Unit): Int {
        var idleRounds = 0
        while (true) {
            val index = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
            if (index >= 0) return index
            if (++idleRounds > 2_000) {
                throw VideoExportException("编码器无响应，导出已中止")
            }
            drain()
        }
    }

    private fun queueEndOfStream(
        codec: MediaCodec,
        ptsUs: Long,
        drain: () -> Unit,
    ) {
        val index = dequeueInput(codec, drain)
        codec.queueInputBuffer(
            index,
            0,
            0,
            ptsUs,
            MediaCodec.BUFFER_FLAG_END_OF_STREAM,
        )
    }

    /**
     * Feeds one slide's audio slot: narration PCM first, then silence up
     * to [slotSamples] per-channel samples. Returns total frames fed.
     */
    private suspend fun feedAudioSlot(
        codec: MediaCodec,
        pcm: ShortArray?,
        slotSamples: Long,
        framesFedSoFar: Long,
        drain: () -> Unit,
    ): Long {
        var fed = framesFedSoFar
        var slotFed = 0L
        val pcmSamples = (pcm?.size ?: 0) / AUDIO_CHANNELS
        while (slotFed < slotSamples) {
            currentCoroutineContext().ensureActive()
            val index = dequeueInput(codec, drain)
            val buffer = codec.getInputBuffer(index)
                ?: throw VideoExportException("音频编码器输入不可用")
            buffer.clear()
            buffer.order(java.nio.ByteOrder.nativeOrder())
            val capacitySamples = buffer.capacity() / (2 * AUDIO_CHANNELS)
            val chunkSamples = minOf(
                capacitySamples.toLong(),
                slotSamples - slotFed,
                8_192L,
            ).toInt()
            for (s in 0 until chunkSamples) {
                val src = slotFed + s
                if (pcm != null && src < pcmSamples) {
                    buffer.putShort(pcm[(src * AUDIO_CHANNELS).toInt()])
                    buffer.putShort(pcm[(src * AUDIO_CHANNELS + 1).toInt()])
                } else {
                    buffer.putShort(0)
                    buffer.putShort(0)
                }
            }
            val ptsUs = fed * 1_000_000L / AUDIO_SAMPLE_RATE
            codec.queueInputBuffer(
                index,
                0,
                chunkSamples * 2 * AUDIO_CHANNELS,
                ptsUs,
                0,
            )
            fed += chunkSamples
            slotFed += chunkSamples
            drain()
        }
        return fed
    }

    // ---- narration decode ----------------------------------------------

    /**
     * Decodes an mp3 (or other extractor-supported clip) to interleaved
     * 44.1 kHz stereo PCM16. Returns null on any failure so the caller
     * degrades that slide to silence instead of failing the export.
     */
    private fun decodeToStereoPcm(file: File): ShortArray? {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var trackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    trackFormat = format
                    break
                }
            }
            val format = trackFormat ?: return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(trackIndex)
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(format, null, null, 0)
            decoder.start()

            var inRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var inChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val pcm = ArrayList<Short>(1 shl 16)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var guard = 0
            while (!outputDone) {
                if (++guard > 200_000) return null
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)
                        val size = if (buffer != null) {
                            extractor.readSampleData(buffer, 0)
                        } else {
                            -1
                        }
                        if (size < 0) {
                            decoder.queueInputBuffer(
                                inIndex,
                                0,
                                0,
                                0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(
                                inIndex,
                                0,
                                size,
                                extractor.sampleTime.coerceAtLeast(0),
                                0,
                            )
                            extractor.advance()
                        }
                    }
                }
                when (val outIndex =
                    decoder.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = decoder.outputFormat
                        if (out.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            inRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (out.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            inChannels =
                                out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outIndex >= 0) {
                        val buffer = decoder.getOutputBuffer(outIndex)
                        if (buffer != null && info.size > 0) {
                            buffer.order(java.nio.ByteOrder.nativeOrder())
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val shorts = buffer.asShortBuffer()
                            val chunk = ShortArray(shorts.remaining())
                            shorts.get(chunk)
                            for (sample in chunk) pcm.add(sample)
                            // Cap: a pathological clip must not OOM us.
                            if (pcm.size > MAX_PCM_SHORTS) return null
                        }
                        if (info.flags and
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        ) {
                            outputDone = true
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                    }
                }
            }
            if (pcm.isEmpty() || inRate <= 0 || inChannels <= 0) return null
            val raw = ShortArray(pcm.size) { pcm[it] }
            return resampleToStereo44100(raw, inRate, inChannels)
        } catch (e: Exception) {
            return null
        } finally {
            if (decoder != null) {
                runCatching { decoder.stop() }
                decoder.release()
            }
            extractor.release()
        }
    }

    /** Linear-interpolation resample to 44.1 kHz stereo interleaved. */
    private fun resampleToStereo44100(
        input: ShortArray,
        inRate: Int,
        inChannels: Int,
    ): ShortArray {
        val inFrames = input.size / inChannels
        if (inFrames == 0) return ShortArray(0)
        if (inRate == AUDIO_SAMPLE_RATE && inChannels == AUDIO_CHANNELS) {
            return input.copyOf(inFrames * AUDIO_CHANNELS)
        }
        val outFrames =
            (inFrames.toDouble() * AUDIO_SAMPLE_RATE / inRate).roundToLong()
                .toInt()
        val out = ShortArray(outFrames * AUDIO_CHANNELS)
        val step = inRate.toDouble() / AUDIO_SAMPLE_RATE
        for (frame in 0 until outFrames) {
            val srcPos = frame * step
            val srcIndex = srcPos.toInt().coerceAtMost(inFrames - 1)
            val nextIndex = minOf(srcIndex + 1, inFrames - 1)
            val fraction = (srcPos - srcIndex).toFloat()
            for (channel in 0 until AUDIO_CHANNELS) {
                val inChannel = minOf(channel, inChannels - 1)
                val a = input[srcIndex * inChannels + inChannel].toFloat()
                val b = input[nextIndex * inChannels + inChannel].toFloat()
                out[frame * AUDIO_CHANNELS + channel] =
                    (a + (b - a) * fraction).toInt()
                        .coerceIn(-32_768, 32_767)
                        .toShort()
            }
        }
        return out
    }

    // ---- slide rendering -------------------------------------------------

    private class Yuv420(
        val y: ByteArray,
        val u: ByteArray,
        val v: ByteArray,
    ) {
        val byteSize: Int get() = y.size + u.size + v.size
    }

    /** BT.601 limited-range RGB -> YUV420 planar (2x2 chroma subsample). */
    private fun bitmapToYuv420(bitmap: Bitmap): Yuv420 {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val yPlane = ByteArray(width * height)
        val uPlane = ByteArray(width / 2 * (height / 2))
        val vPlane = ByteArray(width / 2 * (height / 2))
        for (row in 0 until height) {
            val base = row * width
            for (col in 0 until width) {
                val pixel = pixels[base + col]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yPlane[base + col] = y.coerceIn(0, 255).toByte()
                if (row % 2 == 0 && col % 2 == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    val chromaIndex = (row / 2) * (width / 2) + col / 2
                    uPlane[chromaIndex] = u.coerceIn(0, 255).toByte()
                    vPlane[chromaIndex] = v.coerceIn(0, 255).toByte()
                }
            }
        }
        return Yuv420(yPlane, uPlane, vPlane)
    }

    // Light theme only, flat colors (standing UI bars): pure light
    // background, dark ink, one teal accent, no gradients.
    private const val COLOR_BG = 0xFFF8FAFC.toInt()
    private const val COLOR_INK = 0xFF16222E.toInt()
    private const val COLOR_MUTED = 0xFF5B6B7A.toInt()
    private const val COLOR_ACCENT = 0xFF0E7C86.toInt()
    private const val COLOR_LINE = 0xFFD8E2EA.toInt()
    private const val MAX_PCM_SHORTS = 44_100 * 2 * 240

    private fun renderSlide(
        deck: DeckData,
        slide: VideoSlidePlan,
        totalSlides: Int,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(
            VideoPlan.WIDTH,
            VideoPlan.HEIGHT,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.drawColor(COLOR_BG)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val margin = 72f
        val contentWidth = VideoPlan.WIDTH - margin * 2

        // Top accent bar + wordmark.
        paint.color = COLOR_ACCENT
        canvas.drawRect(0f, 0f, VideoPlan.WIDTH.toFloat(), 10f, paint)
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 26f
        paint.color = COLOR_ACCENT
        canvas.drawText("COGNARA", margin, 64f, paint)
        paint.typeface = Typeface.DEFAULT
        paint.textSize = 24f
        paint.color = COLOR_MUTED
        val deckLabel = deck.title.trim().ifBlank { "讲义" }
        val labelWidth = paint.measureText(deckLabel)
        if (labelWidth < contentWidth - 220f) {
            canvas.drawText(
                deckLabel,
                VideoPlan.WIDTH - margin - labelWidth,
                64f,
                paint,
            )
        }

        if (slide.isCover) {
            paint.color = COLOR_ACCENT
            canvas.drawRect(margin, 238f, margin + 72f, 250f, paint)
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.color = COLOR_INK
            paint.textSize = 68f
            val titleLines = VideoPlan.wrapText(slide.title, contentWidth) {
                paint.measureText(it)
            }.take(3)
            var y = 348f
            for (line in titleLines) {
                canvas.drawText(line, margin, y, paint)
                y += 84f
            }
            paint.typeface = Typeface.DEFAULT
            paint.textSize = 30f
            paint.color = COLOR_MUTED
            canvas.drawText(
                "共 $totalSlides 页 · COGNARA 讲义视频",
                margin,
                y + 24f,
                paint,
            )
        } else {
            // Title (up to 2 lines), divider, then body paragraphs with
            // shrink-to-fit: pick the largest body size that fits.
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.color = COLOR_INK
            paint.textSize = 50f
            val titleLines = VideoPlan.wrapText(slide.title, contentWidth) {
                paint.measureText(it)
            }.take(2)
            var y = 150f
            for (line in titleLines) {
                canvas.drawText(line, margin, y, paint)
                y += 62f
            }
            paint.color = COLOR_LINE
            canvas.drawRect(margin, y - 34f, margin + contentWidth, y - 31f, paint)
            val bodyTop = y + 6f
            val bodyBottom = VideoPlan.HEIGHT - 84f
            drawBody(canvas, slide.paragraphs, margin, bodyTop, bodyBottom)
        }

        // Footer: brand + page number.
        paint.typeface = Typeface.DEFAULT
        paint.textSize = 22f
        paint.color = COLOR_MUTED
        canvas.drawText("COGNARA", margin, VideoPlan.HEIGHT - 36f, paint)
        val pageText = if (slide.isCover) {
            "封面"
        } else {
            "${slide.index} / $totalSlides"
        }
        canvas.drawText(
            pageText,
            VideoPlan.WIDTH - margin - paint.measureText(pageText),
            VideoPlan.HEIGHT - 36f,
            paint,
        )
        return bitmap
    }

    private data class BodyLine(
        val text: String,
        val indent: Float,
        val bullet: Boolean,
        val bold: Boolean,
        val firstOfParagraph: Boolean,
    )

    private fun drawBody(
        canvas: Canvas,
        paragraphs: List<DeckParagraph>,
        margin: Float,
        top: Float,
        bottom: Float,
    ) {
        if (paragraphs.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val contentWidth = VideoPlan.WIDTH - margin * 2
        for (bodySize in listOf(34f, 30f, 26f, 22f)) {
            val lines = layoutBody(paragraphs, contentWidth, bodySize, paint)
            val lineHeight = bodySize * 1.5f
            val needed = lines.size * lineHeight +
                paragraphs.size * bodySize * 0.35f
            val isLastSize = bodySize == 22f
            if (top + needed > bottom && !isLastSize) continue
            var y = top + bodySize
            for ((index, line) in lines.withIndex()) {
                if (y > bottom) break
                val isTruncatedTail = isLastSize &&
                    y + lineHeight > bottom &&
                    index < lines.lastIndex
                paint.typeface = if (line.bold) {
                    Typeface.DEFAULT_BOLD
                } else {
                    Typeface.DEFAULT
                }
                paint.textSize = if (line.bold) bodySize * 1.12f else bodySize
                paint.color = COLOR_INK
                val x = margin + line.indent
                if (line.bullet && line.firstOfParagraph) {
                    paint.color = COLOR_ACCENT
                    canvas.drawCircle(
                        x - 18f,
                        y - bodySize * 0.32f,
                        5f,
                        paint,
                    )
                    paint.color = COLOR_INK
                }
                canvas.drawText(
                    if (isTruncatedTail) "……" else line.text,
                    x,
                    y,
                    paint,
                )
                if (isTruncatedTail) break
                y += lineHeight
                if (index + 1 < lines.size &&
                    lines[index + 1].firstOfParagraph
                ) {
                    y += bodySize * 0.35f
                }
            }
            return
        }
    }

    private fun layoutBody(
        paragraphs: List<DeckParagraph>,
        contentWidth: Float,
        bodySize: Float,
        paint: Paint,
    ): List<BodyLine> {
        val lines = mutableListOf<BodyLine>()
        for (paragraph in paragraphs) {
            val indent = 28f + paragraph.level * 36f
            paint.typeface = if (paragraph.bold) {
                Typeface.DEFAULT_BOLD
            } else {
                Typeface.DEFAULT
            }
            paint.textSize = if (paragraph.bold) bodySize * 1.12f else bodySize
            val wrapped = VideoPlan.wrapText(
                paragraph.text,
                contentWidth - indent,
            ) { paint.measureText(it) }
            wrapped.forEachIndexed { i, text ->
                lines += BodyLine(
                    text = text,
                    indent = indent,
                    bullet = paragraph.bullet,
                    bold = paragraph.bold,
                    firstOfParagraph = i == 0,
                )
            }
        }
        return lines
    }
}
