package com.plenara.app.ui

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.plenara.app.agent.AudioData
import com.plenara.app.agent.AudioSegment
import com.plenara.app.net.TtsModelConfig
import java.util.Locale

/**
 * Spoken-explanation card: segment list with speaker labels, played segment
 * by segment through its own [TextToSpeech] engine. With two or more
 * speakers the voice alternates pitch/rate so the dialogue stays distinct.
 * Tapping a segment plays from there.
 *
 * When [modelConfig] enables model TTS, segments are synthesized through
 * the model endpoint instead (single configured voice; pitch alternation
 * does not apply) and any failure falls back to the system engine with a
 * visible disclosure row.
 */
@Composable
fun AudioCard(
    audio: AudioData,
    modifier: Modifier = Modifier,
    modelConfig: TtsModelConfig? = null,
) {
    val context = LocalContext.current
    val speaker = remember(audio) { SegmentSpeaker(context, audio.segments) }
    SideEffect { speaker.modelConfig = modelConfig }
    DisposableEffect(speaker) {
        onDispose { speaker.shutdown() }
    }

    val total = audio.segments.size
    val currentIndex = speaker.currentIndex.coerceIn(0, (total - 1).coerceAtLeast(0))

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "音频讲解",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = when {
                        speaker.engineFailed -> "语音引擎不可用"
                        speaker.isPreparing -> "正在准备语音…"
                        speaker.isPlaying -> "正在播放"
                        speaker.isPaused -> "已暂停"
                        speaker.isFinished -> "播放完成"
                        else -> "共 $total 段"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = audio.title.takeIf { it.isNotBlank() } ?: "未命名音频",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            speaker.fallbackReason?.let { reason ->
                Text(
                    text = reason,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (total == 0) {
                Text(
                    text = "暂无音频内容",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                audio.segments.forEachIndexed { index, segment ->
                    val isCurrent = index == currentIndex &&
                        (speaker.isPlaying || speaker.isPaused)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { speaker.playFrom(index) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        border = BorderStroke(
                            0.6.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 12.dp,
                                vertical = 10.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = segment.speaker.takeIf { it.isNotBlank() }
                                    ?: "旁白",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                            MarkdownText(
                                text = segment.text,
                                baseStyle = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LinearProgressIndicator(
                        progress = {
                            if (total == 0) {
                                0f
                            } else if (speaker.isFinished) {
                                1f
                            } else {
                                currentIndex.toFloat() / total
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                    Text(
                        text = "第 ${currentIndex + 1}/$total 段",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { speaker.play() },
                    enabled = total > 0 && !speaker.isPlaying && !speaker.engineFailed,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        when {
                            speaker.isPaused -> "继续"
                            speaker.isFinished -> "重新播放"
                            else -> "播放"
                        },
                    )
                }
                OutlinedButton(
                    onClick = { speaker.pause() },
                    enabled = speaker.isPlaying,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("暂停")
                }
                OutlinedButton(
                    onClick = { speaker.stop() },
                    enabled = speaker.isPlaying || speaker.isPaused ||
                        speaker.isFinished || currentIndex > 0,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("停止")
                }
            }
        }
    }
}

/**
 * Segment-by-segment TTS player. Pause is stop-and-remember (Android TTS has
 * no real pause); resuming re-speaks the current segment from its start.
 * Every utterance carries a unique id and pause/stop invalidate it before
 * stopping the engine, so a late onDone/onError from an interrupted
 * utterance can never advance playback. Listener callbacks arrive on a
 * binder thread; they only write snapshot state and call thread-safe TTS
 * methods.
 */
private class SegmentSpeaker(
    context: Context,
    private val segments: List<AudioSegment>,
) {
    private val appContext = context.applicationContext

    /**
     * Model-TTS slot; when configured, segments play through a
     * [TtsSpeaker] (which itself falls back to the system engine with
     * disclosure) instead of this class's own engine.
     */
    var modelConfig: TtsModelConfig? = null
        set(value) {
            field = value
            modelSpeaker?.modelConfig = value
        }

    private var modelSpeaker: TtsSpeaker? = null

    private val modelActive: Boolean
        get() = modelConfig?.isModelConfigured == true

    /** Fallback disclosure from the model path, for the card UI. */
    val fallbackReason: String?
        get() = modelSpeaker?.fallbackReason

    private fun obtainModelSpeaker(): TtsSpeaker =
        modelSpeaker ?: TtsSpeaker(appContext).also { created ->
            created.modelConfig = modelConfig
            created.onModelLoadingChanged = { loading ->
                if (playing) isPreparing = loading
            }
            modelSpeaker = created
        }
    var currentIndex by mutableStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isPaused by mutableStateOf(false)
        private set
    var isFinished by mutableStateOf(false)
        private set
    var isPreparing by mutableStateOf(false)
        private set
    private var engineFailedState by mutableStateOf(false)

    /** System-engine failure only matters when model TTS is not active. */
    val engineFailed: Boolean
        get() = engineFailedState && !modelActive

    @Volatile
    private var ready = false

    @Volatile
    private var pendingPlay = false

    @Volatile
    private var playing = false

    @Volatile
    private var currentUtteranceId: String? = null

    @Volatile
    private var utteranceSeq = 0

    /** Distinct speakers in first-appearance order, for alternating voices. */
    private val speakers: List<String> = segments.map { it.speaker }.distinct()

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            if (utteranceId != null && utteranceId == currentUtteranceId) {
                isPreparing = false
            }
        }

        override fun onDone(utteranceId: String?) {
            onUtteranceEnded(utteranceId)
        }

        override fun onError(utteranceId: String?) {
            onUtteranceEnded(utteranceId)
        }
    }

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts
            if (engine != null) {
                val result = engine.setLanguage(Locale.CHINA)
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    engine.setLanguage(Locale.CHINESE)
                }
                ready = true
                if (pendingPlay) {
                    pendingPlay = false
                    isPreparing = false
                    if (playing) speakCurrent()
                }
            }
        } else {
            engineFailedState = true
            pendingPlay = false
            isPreparing = false
            updatePlayingState(false)
        }
    }

    init {
        tts?.setOnUtteranceProgressListener(listener)
    }

    fun play() {
        if (segments.isEmpty() || playing) return
        when {
            isFinished -> playFrom(0)
            else -> {
                // Fresh start or resume after pause: (re)speak current segment.
                isPaused = false
                startPlayback()
            }
        }
    }

    fun playFrom(index: Int) {
        if (segments.isEmpty()) return
        invalidateUtterance()
        tts?.stop()
        modelSpeaker?.stop()
        currentIndex = index.coerceIn(0, segments.lastIndex)
        isFinished = false
        isPaused = false
        startPlayback()
    }

    fun pause() {
        if (!playing) return
        invalidateUtterance()
        updatePlayingState(false)
        isPaused = true
        pendingPlay = false
        isPreparing = false
        tts?.stop()
        modelSpeaker?.stop()
    }

    fun stop() {
        invalidateUtterance()
        updatePlayingState(false)
        isPaused = false
        isFinished = false
        pendingPlay = false
        isPreparing = false
        currentIndex = 0
        tts?.stop()
        modelSpeaker?.stop()
    }

    fun shutdown() {
        invalidateUtterance()
        updatePlayingState(false)
        pendingPlay = false
        isPreparing = false
        tts?.stop()
        tts?.shutdown()
        tts = null
        modelSpeaker?.shutdown()
        modelSpeaker = null
    }

    private fun startPlayback() {
        updatePlayingState(true)
        if (modelActive || ready) {
            speakCurrent()
        } else {
            // Engine still initializing: queue the request.
            pendingPlay = true
            isPreparing = true
        }
    }

    private fun speakCurrent() {
        if (modelActive) {
            speakCurrentWithModel()
            return
        }
        val engine = tts ?: return
        var index = currentIndex
        var clean = ""
        while (index < segments.size) {
            clean = plainTextForSpeech(segments[index].text)
            if (clean.isNotBlank()) break
            index++
        }
        if (index >= segments.size) {
            finishPlayback()
            return
        }
        currentIndex = index

        if (speakers.size >= 2) {
            val speakerIndex = speakers.indexOf(segments[index].speaker)
                .coerceAtLeast(0)
            if (speakerIndex % 2 == 0) {
                engine.setPitch(1.0f)
                engine.setSpeechRate(1.0f)
            } else {
                engine.setPitch(0.75f)
                engine.setSpeechRate(0.92f)
            }
        } else {
            engine.setPitch(1.0f)
            engine.setSpeechRate(1.0f)
        }

        utteranceSeq++
        val utteranceId = "plenara-audio-$utteranceSeq"
        currentUtteranceId = utteranceId
        val result = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            // No listener callback will follow; advance past this segment.
            onUtteranceEnded(utteranceId)
        }
    }

    private fun speakCurrentWithModel() {
        var index = currentIndex
        var clean = ""
        while (index < segments.size) {
            clean = plainTextForSpeech(segments[index].text)
            if (clean.isNotBlank()) break
            index++
        }
        if (index >= segments.size) {
            finishPlayback()
            return
        }
        currentIndex = index
        val utteranceId = "plenara-audio-model-${++utteranceSeq}"
        currentUtteranceId = utteranceId
        isPreparing = true
        obtainModelSpeaker().speakTracked(clean) { success ->
            // TtsSpeaker only calls back for the live request; the id
            // check additionally guards pause/stop races.
            if (utteranceId != currentUtteranceId || !playing) {
                return@speakTracked
            }
            isPreparing = false
            if (!success) {
                // Model and system fallback both failed: stop here
                // rather than silently skipping the rest.
                currentUtteranceId = null
                updatePlayingState(false)
                isPaused = true
                return@speakTracked
            }
            currentUtteranceId = null
            val next = currentIndex + 1
            if (next >= segments.size) {
                finishPlayback()
            } else {
                currentIndex = next
                speakCurrent()
            }
        }
    }

    private fun onUtteranceEnded(utteranceId: String?) {
        if (utteranceId == null || utteranceId != currentUtteranceId || !playing) return
        currentUtteranceId = null
        val next = currentIndex + 1
        if (next >= segments.size) {
            finishPlayback()
        } else {
            currentIndex = next
            speakCurrent()
        }
    }

    private fun finishPlayback() {
        invalidateUtterance()
        updatePlayingState(false)
        isPaused = false
        isFinished = true
        pendingPlay = false
        isPreparing = false
    }

    private fun invalidateUtterance() {
        currentUtteranceId = null
        utteranceSeq++
    }

    private fun updatePlayingState(value: Boolean) {
        playing = value
        isPlaying = value
    }
}
