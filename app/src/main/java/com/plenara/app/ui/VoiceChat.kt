package com.plenara.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

// ===========================================================================
// PLENARA full-screen voice conversation (v0.10.0).
//
// Loop: listen (SpeechRecognizer, zh-CN) -> onSendText -> assistant streams
// -> finished sentences are spoken via TTS queue as they arrive -> when
// speech drains, listening resumes automatically. Tapping the orb while
// the assistant is thinking/speaking interrupts (stop TTS + onStop) and
// starts listening immediately; tapping while listening stops listening.
//
// Degradation: no RECORD_AUDIO permission or no recognition service on the
// device -> explanatory hint + text input, conversation still works.
// NOTE: the app manifest must declare RECORD_AUDIO for the runtime request
// to be grantable; without it the request is auto-denied and this screen
// falls back to typing.
// ===========================================================================

private enum class VoicePhase { Idle, Listening, Thinking, Speaking, Unavailable }

/**
 * Full-screen voice chat.
 *
 * @param onClose leave the voice screen.
 * @param onSendText send one user utterance (recognized or typed).
 * @param streamingText latest assistant reply text; grows while streaming
 *   and is replaced/reset when a new reply starts. Finished sentences are
 *   spoken incrementally.
 * @param isGenerating whether the assistant is currently generating.
 * @param onStop stop generation (barge-in interrupt).
 */
@Composable
fun VoiceChatScreen(
    onClose: () -> Unit,
    onSendText: (String) -> Unit,
    streamingText: String,
    isGenerating: Boolean,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tts = rememberTtsSpeaker()
    val currentOnSend by rememberUpdatedState(onSendText)
    val currentOnStop by rememberUpdatedState(onStop)
    // The recognition listener is installed once; it must read the latest
    // streaming text through this holder, not a captured first-frame value.
    val currentStreamingText by rememberUpdatedState(streamingText)

    var listening by remember { mutableStateOf(false) }
    var ttsSpeaking by remember { mutableStateOf(false) }
    var partialText by remember { mutableStateOf("") }
    var lastUserText by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf<String?>(null) }
    var permissionDenied by remember { mutableStateOf(false) }
    var showKeyboard by remember { mutableStateOf(false) }
    var typedText by remember { mutableStateOf("") }
    var rmsLevel by remember { mutableFloatStateOf(0f) }
    // Continuous-conversation intent: resume listening after each reply.
    var wantListening by remember { mutableStateOf(true) }
    var consecutiveErrors by remember { mutableIntStateOf(0) }

    val recognizerAvailable = remember {
        runCatching { SpeechRecognizer.isRecognitionAvailable(context) }
            .getOrDefault(false)
    }
    val recognizer = remember {
        if (recognizerAvailable) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        } else {
            null
        }
    }

    fun hasMicPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    // Sentence-consumption bookkeeping for streaming TTS. Plain holder:
    // only touched from composition effects on the main thread.
    val speechTracker = remember {
        object {
            var consumed: String = ""
            var suppressed: Boolean = false
        }
    }

    fun startListening() {
        val rec = recognizer ?: return
        if (listening) return
        if (!hasMicPermission()) {
            permissionDenied = true
            return
        }
        partialText = ""
        hint = null
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching {
            rec.startListening(intent)
            listening = true
        }.onFailure {
            listening = false
            hint = "语音识别启动失败，可以打字继续。"
            showKeyboard = true
        }
    }

    fun stopListening() {
        runCatching { recognizer?.stopListening() }
        listening = false
        rmsLevel = 0f
    }

    fun sendUtterance(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        lastUserText = clean
        partialText = ""
        // Whatever the previous reply was, do not speak its remainder;
        // speech resumes when streamingText is replaced by the new reply.
        speechTracker.consumed = currentStreamingText
        speechTracker.suppressed = true
        currentOnSend(clean)
    }

    // Recognition listener, installed once; reads/writes snapshot state.
    DisposableEffect(recognizer) {
        if (recognizer != null) {
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    rmsLevel = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    rmsLevel = 0f
                }

                override fun onError(error: Int) {
                    listening = false
                    rmsLevel = 0f
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            permissionDenied = true
                            wantListening = false
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        -> {
                            // Silence: keep the loop alive a few times,
                            // then rest instead of spinning the recognizer.
                            consecutiveErrors++
                            if (consecutiveErrors >= 5) {
                                wantListening = false
                                hint = "没听清，点按圆圈再试，或打字输入。"
                            }
                        }
                        SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        -> Unit // transient; the resume effect retries
                        else -> {
                            consecutiveErrors++
                            hint = "语音识别暂时不可用（错误 $error），可以打字继续。"
                            if (consecutiveErrors >= 3) {
                                wantListening = false
                                showKeyboard = true
                            }
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    listening = false
                    rmsLevel = 0f
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!spoken.isNullOrBlank()) {
                        consecutiveErrors = 0
                        sendUtterance(spoken)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) partialText = partial
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
        onDispose {
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
        }
    }

    // TTS speaking state drives the phase + auto-resume.
    DisposableEffect(tts) {
        tts.onSpeakingChanged = { speaking -> ttsSpeaking = speaking }
        onDispose { tts.onSpeakingChanged = null }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            permissionDenied = false
            wantListening = true
            startListening()
        } else {
            permissionDenied = true
            wantListening = false
            showKeyboard = true
        }
    }

    // On entry: ask for the mic once, then start the loop.
    LaunchedEffect(Unit) {
        when {
            recognizer == null -> showKeyboard = true
            hasMicPermission() -> startListening()
            else -> permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Resume listening when the assistant is done thinking and speaking.
    LaunchedEffect(ttsSpeaking, isGenerating, wantListening, listening) {
        if (wantListening && !listening && !ttsSpeaking && !isGenerating &&
            recognizer != null && !permissionDenied
        ) {
            delay(350)
            // Re-check after the delay: state may have moved on.
            if (wantListening && !listening && !ttsSpeaking && !isGenerating) {
                startListening()
            }
        }
    }

    // Speak finished sentences as the reply streams in.
    LaunchedEffect(streamingText, isGenerating) {
        if (!streamingText.startsWith(speechTracker.consumed)) {
            // A new reply replaced the old one.
            speechTracker.consumed = ""
            speechTracker.suppressed = false
        }
        if (speechTracker.suppressed) {
            speechTracker.consumed = streamingText
            return@LaunchedEffect
        }
        val tail = streamingText.substring(speechTracker.consumed.length)
        val cut = if (isGenerating) lastSentenceEnd(tail) else tail.length
        if (cut > 0) {
            val chunk = tail.substring(0, cut)
            speechTracker.consumed += chunk
            // Speak sentence by sentence so the queue can be interrupted
            // cleanly and prosody stays natural.
            splitSentences(chunk).forEach { sentence ->
                if (sentence.isNotBlank()) tts.speakQueued(sentence)
            }
        }
    }

    val phase = when {
        recognizer == null || permissionDenied -> VoicePhase.Unavailable
        listening -> VoicePhase.Listening
        ttsSpeaking -> VoicePhase.Speaking
        isGenerating -> VoicePhase.Thinking
        else -> VoicePhase.Idle
    }

    fun onOrbTap() {
        when (phase) {
            VoicePhase.Listening -> {
                wantListening = false
                stopListening()
            }
            VoicePhase.Thinking, VoicePhase.Speaking -> {
                // Barge-in: silence TTS, stop generation, listen now.
                tts.stop()
                ttsSpeaking = false
                speechTracker.consumed = streamingText
                speechTracker.suppressed = true
                currentOnStop()
                wantListening = true
                consecutiveErrors = 0
                startListening()
            }
            VoicePhase.Idle -> {
                wantListening = true
                consecutiveErrors = 0
                if (hasMicPermission()) {
                    startListening()
                } else {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            VoicePhase.Unavailable -> {
                if (recognizer != null && !hasMicPermission()) {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    showKeyboard = true
                }
            }
        }
    }

    val scheme = MaterialTheme.colorScheme
    Surface(modifier = modifier.fillMaxSize(), color = scheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = PDim.pageH, vertical = PDim.gapM),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = {
                    tts.stop()
                    stopListening()
                    onClose()
                }) { Text("关闭") }
                Text(
                    text = "语音对话",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                TextButton(onClick = { showKeyboard = !showKeyboard }) {
                    Text(if (showKeyboard) "收起键盘" else "打字")
                }
            }

            Spacer(Modifier.height(PDim.gapL))

            // Status orb: breathing core + waveform while listening.
            VoiceOrb(
                phase = phase,
                rmsLevel = rmsLevel,
                onTap = { onOrbTap() },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )

            Spacer(Modifier.height(PDim.gapM))
            Text(
                text = when (phase) {
                    VoicePhase.Listening -> "聆听中…说完稍等即可"
                    VoicePhase.Thinking -> "思考中…点按圆圈打断"
                    VoicePhase.Speaking -> "播报中…点按圆圈打断"
                    VoicePhase.Idle -> "点按圆圈开始说话"
                    VoicePhase.Unavailable -> when {
                        recognizer == null -> "这台设备没有可用的语音识别服务"
                        else -> "需要麦克风权限才能语音对话"
                    }
                },
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            hint?.let {
                Spacer(Modifier.height(PDim.gapS))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (phase == VoicePhase.Unavailable && recognizer != null) {
                Spacer(Modifier.height(PDim.gapS))
                PGhostButton(
                    text = "授予麦克风权限",
                    onClick = {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }

            Spacer(Modifier.height(PDim.gapL))

            // Transcript: what you said / are saying, then the reply.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PDim.gapS),
            ) {
                val userLine = partialText.ifBlank { lastUserText }
                if (userLine.isNotBlank()) {
                    Text(
                        text = "你：$userLine",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (streamingText.isNotBlank()) {
                    MarkdownText(text = streamingText)
                }
            }

            if (showKeyboard || phase == VoicePhase.Unavailable) {
                Spacer(Modifier.height(PDim.gapS))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PDim.gapS),
                ) {
                    OutlinedTextField(
                        value = typedText,
                        onValueChange = { typedText = it },
                        placeholder = { Text("打字也可以聊") },
                        modifier = Modifier.weight(1f),
                        maxLines = 3,
                    )
                    PPrimaryButton(
                        text = "发送",
                        onClick = {
                            if (typedText.isNotBlank()) {
                                // Typed barge-in also silences current speech.
                                tts.stop()
                                ttsSpeaking = false
                                sendUtterance(typedText)
                                typedText = ""
                            }
                        },
                        enabled = typedText.isNotBlank(),
                    )
                }
            }
        }
    }
}

/** Index just past the last sentence terminator in [text], or 0 if none. */
private fun lastSentenceEnd(text: String): Int {
    var cut = 0
    for (i in text.indices) {
        if (text[i] in "。！？!?；;\n") cut = i + 1
    }
    // Avoid speaking a lone terminator or a 1-2 char fragment alone:
    // require some substance before the cut.
    return if (cut >= 3) cut else 0
}

private fun splitSentences(text: String): List<String> {
    val out = mutableListOf<String>()
    var start = 0
    for (i in text.indices) {
        if (text[i] in "。！？!?；;\n") {
            out += text.substring(start, i + 1)
            start = i + 1
        }
    }
    if (start < text.length) out += text.substring(start)
    return out
}

@Composable
private fun VoiceOrb(
    phase: VoicePhase,
    rmsLevel: Float,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Hoist colors before Canvas.
    val scheme = MaterialTheme.colorScheme
    val primary = scheme.primary
    val tertiary = scheme.tertiary
    val muted = scheme.onSurfaceVariant
    val motionEnabled = rememberMotionEnabled()

    val transition = rememberInfiniteTransition(label = "voice-orb")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "voice-pulse",
    )
    val phaseColor = when (phase) {
        VoicePhase.Listening -> primary
        VoicePhase.Thinking -> tertiary
        VoicePhase.Speaking -> lerpColor(primary, tertiary, 0.5f)
        VoicePhase.Idle -> lerpColor(primary, muted, 0.45f)
        VoicePhase.Unavailable -> muted
    }
    val breath = if (motionEnabled) {
        1f + 0.05f * sin(pulse).toFloat() +
            if (phase == VoicePhase.Listening) rmsLevel * 0.16f else 0f
    } else {
        1f
    }

    Box(
        modifier = modifier
            .size(220.dp)
            .clip(CircleShape)
            .clickable { onTap() },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val coreR = size.minDimension * 0.30f * breath
            // Aurora halo rings.
            for (ring in 3 downTo 1) {
                val ringR = coreR * (1f + ring * 0.34f)
                val alpha = when (phase) {
                    VoicePhase.Listening -> 0.16f - ring * 0.035f + rmsLevel * 0.10f
                    VoicePhase.Speaking -> 0.13f - ring * 0.03f
                    else -> 0.09f - ring * 0.02f
                }.coerceAtLeast(0.02f)
                drawCircle(
                    color = phaseColor.copy(alpha = alpha),
                    radius = ringR,
                    center = center,
                )
            }
            // Core with a manual two-stop aurora gradient.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        lerpColor(phaseColor, Color.White, 0.35f),
                        phaseColor,
                        lerpColor(phaseColor, Color.Black, 0.18f),
                    ),
                    center = Offset(center.x - coreR * 0.3f, center.y - coreR * 0.3f),
                    radius = coreR * 1.6f,
                ),
                radius = coreR,
                center = center,
            )
            // Waveform bars across the core while listening/speaking.
            if (phase == VoicePhase.Listening || phase == VoicePhase.Speaking) {
                val bars = 17
                val barGap = coreR * 1.35f / bars
                val baseLevel = if (phase == VoicePhase.Listening) {
                    0.18f + rmsLevel * 0.82f
                } else {
                    0.45f + 0.30f * sin(pulse * 2f).toFloat()
                }
                for (i in 0 until bars) {
                    val t = i.toFloat() / (bars - 1)
                    val envelope = sin(t * PI).toFloat().coerceAtLeast(0.15f)
                    val wobble = if (motionEnabled) {
                        0.65f + 0.35f * sin(pulse * 3f + i * 1.7f).toFloat()
                    } else {
                        0.8f
                    }
                    val halfH = coreR * 0.52f * baseLevel * envelope * wobble
                    val x = center.x + (i - (bars - 1) / 2f) * barGap
                    drawLine(
                        color = Color.White.copy(alpha = 0.92f),
                        start = Offset(x, center.y - halfH),
                        end = Offset(x, center.y + halfH),
                        strokeWidth = 4.5f,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

/** Manual color interpolation (avoids relying on lerp availability). */
private fun lerpColor(a: Color, b: Color, fraction: Float): Color {
    val f = fraction.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = a.alpha + (b.alpha - a.alpha) * f,
    )
}
