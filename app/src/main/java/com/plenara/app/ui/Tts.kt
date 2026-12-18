package com.plenara.app.ui

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.plenara.app.agent.MemoryParser
import java.util.Locale

/**
 * Thin wrapper around Android [TextToSpeech] for reading assistant replies
 * aloud in Chinese. Initialization is asynchronous: a [speak] call made
 * before the engine is ready is queued and spoken once it initializes.
 * Call [shutdown] when done (see [rememberTtsSpeaker]).
 */
class TtsSpeaker(context: Context) {

    @Volatile
    private var ready = false

    @Volatile
    private var pendingText: String? = null

    /**
     * Invoked when speech starts/stops (queue drained). May be called off
     * the main thread; write to snapshot state or post to main as needed.
     * Used by the voice-chat screen to know when to listen again.
     */
    @Volatile
    var onSpeakingChanged: ((Boolean) -> Unit)? = null

    @Volatile
    private var activeUtterances = 0

    @Volatile
    private var utteranceCounter = 0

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
                engine.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit

                        override fun onDone(utteranceId: String?) = utteranceFinished()

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) = utteranceFinished()
                    },
                )
                ready = true
                pendingText?.let { text ->
                    pendingText = null
                    speakNow(engine, text)
                }
            }
        }
    }

    /** Speaks [text] (Markdown is stripped first), interrupting any current speech. */
    fun speak(text: String) {
        val clean = plainTextForSpeech(text)
        if (clean.isBlank()) return
        val engine = tts ?: return
        if (ready) {
            speakNow(engine, clean)
        } else {
            pendingText = clean
        }
    }

    /**
     * Queues [text] after anything already speaking instead of flushing.
     * Voice chat feeds one finished sentence at a time while the reply is
     * still streaming. Before the engine is ready only the latest queued
     * sentence is kept (same pending slot as [speak]).
     */
    fun speakQueued(text: String) {
        val clean = plainTextForSpeech(text)
        if (clean.isBlank()) return
        val engine = tts ?: return
        if (ready) {
            synchronized(this) {
                activeUtterances++
                if (activeUtterances == 1) onSpeakingChanged?.invoke(true)
            }
            engine.speak(
                clean,
                TextToSpeech.QUEUE_ADD,
                null,
                "$UTTERANCE_ID-${++utteranceCounter}",
            )
        } else {
            pendingText = clean
        }
    }

    fun stop() {
        pendingText = null
        val wasSpeaking = synchronized(this) {
            val active = activeUtterances > 0
            activeUtterances = 0
            active
        }
        tts?.stop()
        if (wasSpeaking) onSpeakingChanged?.invoke(false)
    }

    private fun utteranceFinished() {
        val drained = synchronized(this) {
            if (activeUtterances > 0) activeUtterances--
            activeUtterances == 0
        }
        if (drained) onSpeakingChanged?.invoke(false)
    }

    fun shutdown() {
        pendingText = null
        ready = false
        synchronized(this) { activeUtterances = 0 }
        onSpeakingChanged = null
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private fun speakNow(engine: TextToSpeech, text: String) {
        synchronized(this) {
            activeUtterances = 1
        }
        onSpeakingChanged?.invoke(true)
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
    }

    private companion object {
        const val UTTERANCE_ID = "plenara-tts"
    }
}

/** Remembers a [TtsSpeaker] for the composition and shuts it down on dispose. */
@Composable
fun rememberTtsSpeaker(): TtsSpeaker {
    val context = LocalContext.current
    val speaker = remember { TtsSpeaker(context) }
    DisposableEffect(speaker) {
        onDispose { speaker.shutdown() }
    }
    return speaker
}

private val fenceBlockRegex = Regex("""```.*?```""", setOf(RegexOption.DOT_MATCHES_ALL))
private val imageRegex = Regex("""!\[([^\]]*)\]\([^)]*\)""")
private val ttsLinkRegex = Regex("""\[([^\]]+)\]\([^)]*\)""")
private val headingMarkerRegex = Regex("""(?m)^\s{0,3}#{1,6}\s+""")
private val quoteMarkerRegex = Regex("""(?m)^\s*>\s?""")
private val listMarkerRegex = Regex("""(?m)^\s*(?:[-*+•]|\d{1,3}[.)])\s+""")
private val ruleLineRegex = Regex("""(?m)^\s*(?:-{3,}|\*{3,}|_{3,})\s*$""")
private val tableSeparatorRegex = Regex("""(?m)^\s*\|?[\s:|-]+\|?\s*$""")
private val blankLinesRegex = Regex("""\n{3,}""")

/**
 * Converts an assistant Markdown reply into plain text suitable for speech:
 * memory blocks and code fences are dropped, links/images keep their label,
 * and Markdown markers (#, *, `, >, list bullets, table pipes, $) are removed.
 */
fun plainTextForSpeech(markdown: String): String {
    var text = MemoryParser.stripForDisplay(markdown)
    text = fenceBlockRegex.replace(text, " ")
    text = imageRegex.replace(text) { it.groupValues[1] }
    text = ttsLinkRegex.replace(text) { it.groupValues[1] }
    text = ruleLineRegex.replace(text, " ")
    text = tableSeparatorRegex.replace(text) { match ->
        if (match.value.contains('-')) " " else match.value
    }
    text = headingMarkerRegex.replace(text, "")
    text = quoteMarkerRegex.replace(text, "")
    text = listMarkerRegex.replace(text, "")
    text = text
        .replace("**", "")
        .replace("__", "")
        .replace("~~", "")
        .replace("`", "")
        .replace("$", "")
        .replace("|", " ")
        .replace("*", "")
        .replace("#", "")
    text = blankLinesRegex.replace(text, "\n\n")
    return text.trim()
}
