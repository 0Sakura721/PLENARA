package com.plenara.app.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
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
 *
 * [speakTracked] additionally reports completion on the main thread, which
 * the deck viewer uses to turn pages in sync with narration. Long text is
 * split into sentence-sized utterances (engines reject very long input);
 * completion fires once, after the last chunk. [stop] / [shutdown] and any
 * interrupting [speak] invalidate a pending tracked callback, so a late
 * engine callback can never advance narration after the user stopped it.
 */
class TtsSpeaker(context: Context) {

    @Volatile
    private var ready = false

    /** True once engine initialization has failed; speech will not work. */
    @Volatile
    var engineFailed = false
        private set

    private data class PendingSpeech(
        val text: String,
        val onDone: ((Boolean) -> Unit)?,
    )

    @Volatile
    private var pending: PendingSpeech? = null

    /**
     * Invoked when speech starts/stops (queue drained). May be called off
     * the main thread; write to snapshot state or post to main as needed.
     * Used by the voice-chat screen to know when to listen again.
     */
    @Volatile
    var onSpeakingChanged: ((Boolean) -> Unit)? = null

    /** Playback speed multiplier (course player); applied live. */
    @Volatile
    var speechRate: Float = 1f
        private set

    fun setSpeechRate(rate: Float) {
        speechRate = rate.coerceIn(0.5f, 2f)
        if (ready) tts?.setSpeechRate(speechRate)
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    // Guarded by synchronized(this): every live utterance id, the subset
    // belonging to the current tracked speech, and its completion state.
    // Ids are unique per utterance, so callbacks from flushed speech are
    // recognised as stale and ignored.
    private val activeIds = mutableSetOf<String>()
    private val trackedIds = mutableSetOf<String>()
    private var trackedOnDone: ((Boolean) -> Unit)? = null
    private var trackedFailed = false
    private var utteranceCounter = 0

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts
            if (engine != null) {
                engine.setSpeechRate(speechRate)
                val result = engine.setLanguage(Locale.CHINA)
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    engine.setLanguage(Locale.CHINESE)
                }
                engine.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit

                        override fun onDone(utteranceId: String?) =
                            utteranceFinished(utteranceId, success = true)

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) =
                            utteranceFinished(utteranceId, success = false)

                        override fun onError(utteranceId: String?, errorCode: Int) =
                            utteranceFinished(utteranceId, success = false)
                    },
                )
                // Flip ready and drain pending atomically with the
                // speak* entry points, so a call racing initialization
                // can neither be stranded in pending nor spoken twice.
                val queued = synchronized(this) {
                    ready = true
                    val drained = pending
                    pending = null
                    drained
                }
                if (queued != null) {
                    val onDone = queued.onDone
                    if (onDone != null) {
                        startTracked(engine, queued.text, onDone)
                    } else {
                        speakNow(engine, queued.text)
                    }
                }
            }
        } else {
            val queued = synchronized(this) {
                engineFailed = true
                val drained = pending
                pending = null
                drained
            }
            queued?.onDone?.let { onDone ->
                mainHandler.post { onDone(false) }
            }
        }
    }

    /** Speaks [text] (Markdown is stripped first), interrupting any current speech. */
    fun speak(text: String) {
        val clean = plainTextForSpeech(text)
        if (clean.isBlank()) return
        val engine = tts ?: return
        val startNow = synchronized(this) {
            when {
                engineFailed -> false
                ready -> true
                else -> {
                    pending = PendingSpeech(clean, onDone = null)
                    false
                }
            }
        }
        if (startNow) speakNow(engine, clean)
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
        val queued = synchronized(this) {
            when {
                engineFailed -> null
                ready -> {
                    val newId = nextUtteranceIdLocked()
                    val wasIdle = activeIds.isEmpty()
                    activeIds += newId
                    newId to wasIdle
                }
                else -> {
                    pending = PendingSpeech(clean, onDone = null)
                    null
                }
            }
        }
        if (queued != null) {
            val (id, wasIdle) = queued
            if (wasIdle) onSpeakingChanged?.invoke(true)
            val result = engine.speak(
                clean,
                TextToSpeech.QUEUE_ADD,
                null,
                id,
            )
            if (result == TextToSpeech.ERROR) {
                utteranceFinished(id, success = false)
            }
        }
    }

    /**
     * Speaks [text] (Markdown stripped, long text chunked), interrupting
     * current speech, and invokes [onDone] on the main thread once every
     * chunk has finished. The argument is false when the engine is
     * unavailable or any chunk errored. If [stop], [shutdown] or another
     * interrupting call cancels this speech first, [onDone] never fires.
     * There is no real pause in Android TTS: callers pause by stopping and
     * resume by speaking the same text again.
     */
    fun speakTracked(text: String, onDone: (Boolean) -> Unit) {
        val clean = plainTextForSpeech(text)
        if (clean.isBlank()) {
            mainHandler.post { onDone(true) }
            return
        }
        val engine = tts
        if (engine == null) {
            mainHandler.post { onDone(false) }
            return
        }
        val action = synchronized(this) {
            when {
                engineFailed -> "failed"
                ready -> "speak"
                else -> {
                    pending = PendingSpeech(clean, onDone)
                    "pending"
                }
            }
        }
        when (action) {
            "failed" -> mainHandler.post { onDone(false) }
            "speak" -> startTracked(engine, clean, onDone)
        }
    }

    fun stop() {
        pending = null
        val wasSpeaking = synchronized(this) {
            val active = activeIds.isNotEmpty()
            activeIds.clear()
            trackedIds.clear()
            trackedOnDone = null
            trackedFailed = false
            active
        }
        tts?.stop()
        if (wasSpeaking) onSpeakingChanged?.invoke(false)
    }

    fun shutdown() {
        pending = null
        ready = false
        synchronized(this) {
            activeIds.clear()
            trackedIds.clear()
            trackedOnDone = null
            trackedFailed = false
        }
        onSpeakingChanged = null
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private fun nextUtteranceIdLocked(): String =
        "$UTTERANCE_ID-${++utteranceCounter}"

    private fun speakNow(engine: TextToSpeech, text: String) {
        val id = synchronized(this) {
            // Flush semantics: anything previously queued is stale now,
            // including a tracked speech and its completion callback.
            activeIds.clear()
            trackedIds.clear()
            trackedOnDone = null
            trackedFailed = false
            val newId = nextUtteranceIdLocked()
            activeIds += newId
            newId
        }
        onSpeakingChanged?.invoke(true)
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result == TextToSpeech.ERROR) {
            utteranceFinished(id, success = false)
        }
    }

    private fun startTracked(
        engine: TextToSpeech,
        clean: String,
        onDone: (Boolean) -> Unit,
    ) {
        val chunks = chunkForSpeech(clean)
        val ids = synchronized(this) {
            activeIds.clear()
            trackedIds.clear()
            trackedFailed = false
            trackedOnDone = onDone
            val newIds = chunks.map { nextUtteranceIdLocked() }
            activeIds += newIds
            trackedIds += newIds
            newIds
        }
        onSpeakingChanged?.invoke(true)
        val failedIds = mutableListOf<String>()
        chunks.forEachIndexed { chunkIndex, chunk ->
            val queueMode = if (chunkIndex == 0) {
                TextToSpeech.QUEUE_FLUSH
            } else {
                TextToSpeech.QUEUE_ADD
            }
            val result = engine.speak(chunk, queueMode, null, ids[chunkIndex])
            if (result == TextToSpeech.ERROR) failedIds += ids[chunkIndex]
        }
        failedIds.forEach { utteranceFinished(it, success = false) }
    }

    private fun utteranceFinished(utteranceId: String?, success: Boolean) {
        if (utteranceId == null) return
        var drained = false
        var completion: Pair<(Boolean) -> Unit, Boolean>? = null
        synchronized(this) {
            if (!activeIds.remove(utteranceId)) return
            drained = activeIds.isEmpty()
            if (trackedIds.remove(utteranceId)) {
                if (!success) trackedFailed = true
                if (trackedIds.isEmpty()) {
                    trackedOnDone?.let { callback ->
                        completion = callback to !trackedFailed
                    }
                    trackedOnDone = null
                    trackedFailed = false
                }
            }
        }
        if (drained) onSpeakingChanged?.invoke(false)
        completion?.let { (callback, ok) ->
            mainHandler.post { callback(ok) }
        }
    }

    private companion object {
        const val UTTERANCE_ID = "plenara-tts"

        /** Well under engine input limits; sentence packing target. */
        const val MAX_CHUNK_CHARS = 800
    }

    /** Packs sentences into chunks of at most [MAX_CHUNK_CHARS] chars. */
    private fun chunkForSpeech(text: String): List<String> {
        if (text.length <= MAX_CHUNK_CHARS) return listOf(text)
        val sentences = text.split(Regex("(?<=[。！？!?；;\n])"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        fun flushCurrent() {
            if (current.isNotEmpty()) {
                chunks += current.toString()
                current.clear()
            }
        }
        for (sentence in sentences) {
            if (sentence.length > MAX_CHUNK_CHARS) {
                flushCurrent()
                var start = 0
                while (start < sentence.length) {
                    val end = minOf(start + MAX_CHUNK_CHARS, sentence.length)
                    chunks += sentence.substring(start, end)
                    start = end
                }
            } else if (current.length + sentence.length > MAX_CHUNK_CHARS) {
                flushCurrent()
                current.append(sentence)
            } else {
                current.append(sentence)
            }
        }
        flushCurrent()
        return chunks.ifEmpty { listOf(text.take(MAX_CHUNK_CHARS)) }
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
