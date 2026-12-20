package com.plenara.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.Classroom
import com.plenara.app.agent.ClassroomAnswer
import com.plenara.app.agent.ClassroomPhase
import com.plenara.app.agent.ClassroomQuizOutcome
import com.plenara.app.agent.CoursePlayer
import com.plenara.app.agent.DeckData
import com.plenara.app.agent.QuizData
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Classroom mode stage (v0.13.0): one immersive lesson over a deck.
 *
 * Layout: slide stage on top (spotlight + laser, same renderer as the
 * course player), teacher subtitle stream and classmate bubbles
 * below (side by side on wide landscape), phase progress
 * 导入→讲授→互动→测验→总结， raise-hand input at the bottom.
 *
 * Orchestration lives here; pure planning/throttling/prompts live in
 * agent.Classroom and model calls in the ViewModel. Every model
 * touchpoint degrades silently (classmate silence, local interaction
 * question, local summary) so the lesson never stalls on the network.
 * Pause/skip/exit invalidate a run token so late TTS callbacks and
 * in-flight replies can never advance a lesson the learner left.
 */

private enum class CaptionKind { TEACHER, CLASSMATE, ME, SYSTEM }

private data class ClassroomCaption(
    val id: Int,
    val speaker: String,
    val text: String,
    val kind: CaptionKind,
    val colorArgb: Long = 0L,
)

@Composable
fun ClassroomDialog(
    deck: DeckData,
    viewModel: PlenaraViewModel,
    onDismiss: () -> Unit,
) {
    val prefs by viewModel.prefs.collectAsState()
    val teacher = remember(prefs.tutors) {
        prefs.tutors.firstOrNull { it.enabled }
            ?: prefs.tutors.firstOrNull()
    }
    val teacherName = teacher?.name?.takeIf { it.isNotBlank() } ?: "老师"
    val teacherColor = teacher?.colorArgb ?: 0L
    val roster = remember(prefs.classroomClassmateCount) {
        Classroom.classmates(prefs.classroomClassmateCount)
    }
    val plan = remember(deck) { Classroom.plan(deck) }
    val phases = remember(plan) { Classroom.phasesOf(plan) }
    val scope = rememberCoroutineScope()
    val speaker = rememberTtsSpeaker()
    val adaptive = LocalAdaptive.current

    var segmentIndex by remember(deck) { mutableIntStateOf(0) }
    var started by remember(deck) { mutableStateOf(false) }
    var playing by remember(deck) { mutableStateOf(false) }
    var busy by remember(deck) { mutableStateOf(false) }
    var interrupted by remember(deck) { mutableStateOf(false) }
    var showBoard by remember(deck) { mutableStateOf(false) }
    var input by remember(deck) { mutableStateOf("") }
    var runToken by remember(deck) { mutableIntStateOf(0) }

    val captions = remember(deck) {
        mutableStateListOf<ClassroomCaption>()
    }
    var captionSeq by remember(deck) { mutableIntStateOf(0) }
    val answers = remember(deck) {
        mutableStateListOf<ClassroomAnswer>()
    }
    val outcomes = remember(deck) {
        mutableStateListOf<ClassroomQuizOutcome>()
    }
    val classmateLines = remember(deck) {
        mutableStateListOf<Pair<String, String>>()
    }
    var lastClassmateSegment by remember(deck) { mutableIntStateOf(-1) }
    var speakingClassmateId by remember(deck) {
        mutableStateOf<String?>(null)
    }

    // Lecture sub-state.
    var lectureStep by remember(deck) { mutableIntStateOf(0) }
    // Interaction sub-state.
    var interactionQuestion by remember(deck) {
        mutableStateOf<String?>(null)
    }
    var awaitingAnswer by remember(deck) { mutableStateOf(false) }
    var interactionDone by remember(deck) { mutableStateOf(false) }
    // Quiz sub-state.
    var quizItems by remember(deck) {
        mutableStateOf<List<QuizData>>(emptyList())
    }
    var quizIndex by remember(deck) { mutableIntStateOf(0) }
    var quizAnswered by remember(deck) { mutableStateOf(false) }
    var quizLoaded by remember(deck) { mutableStateOf(false) }
    // Summary sub-state.
    var summaryRaw by remember(deck) { mutableStateOf<String?>(null) }
    var summaryDisplay by remember(deck) { mutableStateOf<String?>(null) }
    var recordSaved by remember(deck) { mutableStateOf(false) }

    val segment = plan.getOrNull(segmentIndex)
    val slideIndex = when {
        segment == null -> deck.slides.lastIndex
        segment.slideIndex >= 0 -> segment.slideIndex
        segment.phase == ClassroomPhase.QUIZ ||
            segment.phase == ClassroomPhase.SUMMARY ->
            deck.slides.lastIndex
        else -> 0
    }.coerceIn(0, deck.slides.lastIndex.coerceAtLeast(0))
    val slide = deck.slides.getOrNull(slideIndex)
    val lectureSteps = remember(deck, slideIndex) {
        slide?.let { CoursePlayer.stepsForSlide(slideIndex, it) }
            .orEmpty()
    }
    val focusElement = lectureSteps.getOrNull(lectureStep)?.focus ?: 0

    // Steps for the live segment, computed from state (not from a
    // composition-captured list) so advancing slide -> slide inside a
    // TTS callback never replays the previous slide.
    fun currentLectureSteps(): List<CoursePlayer.Step> {
        val seg = plan.getOrNull(segmentIndex) ?: return emptyList()
        val at = deck.slides.getOrNull(seg.slideIndex)
            ?: return emptyList()
        return CoursePlayer.stepsForSlide(seg.slideIndex, at)
    }

    fun addCaption(
        speakerName: String,
        text: String,
        kind: CaptionKind,
        colorArgb: Long = 0L,
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val last = captions.lastOrNull()
        if (last != null && last.speaker == speakerName &&
            last.text == trimmed
        ) {
            return
        }
        captionSeq += 1
        captions += ClassroomCaption(
            id = captionSeq,
            speaker = speakerName,
            text = trimmed,
            kind = kind,
            colorArgb = colorArgb,
        )
        if (captions.size > 120) {
            captions.subList(0, captions.size - 120).clear()
        }
    }

    fun teacherCaption(text: String) =
        addCaption(teacherName, text, CaptionKind.TEACHER, teacherColor)

    fun invalidate() {
        runToken += 1
        speaker.stop()
    }

    DisposableEffect(speaker) {
        onDispose { speaker.stop() }
    }

    // Speak (or pace by reading time when voice is off), then run
    // [onDone] only if this beat is still the live one.
    fun speakThen(text: String, token: Int, onDone: () -> Unit) {
        if (prefs.classroomVoiceEnabled && !speaker.engineFailed) {
            speaker.speakTracked(text) {
                if (token == runToken) onDone()
            }
        } else {
            scope.launch {
                delay((text.length * 90L).coerceIn(1_200L, 4_500L))
                if (token == runToken) onDone()
            }
        }
    }

    lateinit var enterSegment: (Int, Boolean) -> Unit
    lateinit var speakLectureStep: () -> Unit

    fun maybeClassmateThen(next: () -> Unit) {
        val token = runToken
        val maySpeak = Classroom.shouldClassmateSpeak(
            plan = plan,
            segmentIndex = segmentIndex,
            lastSpokenSegment = lastClassmateSegment,
            spokenCount = classmateLines.size,
            enabled = prefs.classroomClassmatesEnabled,
        )
        val classmate = if (maySpeak) {
            Classroom.classmateFor(roster, classmateLines.size)
        } else {
            null
        }
        if (classmate == null) {
            next()
            return
        }
        lastClassmateSegment = segmentIndex
        scope.launch {
            val line = runCatching {
                viewModel.classroomClassmateLine(classmate, deck, slide)
            }.getOrNull()
            if (token != runToken) return@launch
            if (!line.isNullOrBlank()) {
                classmateLines += classmate.name to line
                speakingClassmateId = classmate.id
                addCaption(
                    classmate.name,
                    line,
                    CaptionKind.CLASSMATE,
                    classmate.colorArgb,
                )
                delay(900L)
                if (token != runToken) return@launch
                speakingClassmateId = null
            }
            next()
        }
    }

    speakLectureStep = {
        val token = runToken
        val steps = currentLectureSteps()
        val step = steps.getOrNull(lectureStep)
        if (step == null) {
            maybeClassmateThen {
                if (token == runToken) {
                    enterSegment(segmentIndex + 1, playing)
                }
            }
        } else {
            teacherCaption(step.say)
            speakThen(step.say, token) {
                if (lectureStep >= steps.lastIndex) {
                    maybeClassmateThen {
                        if (token == runToken) {
                            enterSegment(segmentIndex + 1, playing)
                        }
                    }
                } else {
                    lectureStep += 1
                    speakLectureStep()
                }
            }
        }
    }

    enterSegment = { target, autoplay ->
        val next = plan.getOrNull(target)
        if (next == null) {
            playing = false
        } else {
            segmentIndex = target
            interrupted = false
            val token = runToken
            when (next.phase) {
                ClassroomPhase.INTRO -> {
                    val line = Classroom.introLine(deck, teacherName)
                    teacherCaption(line)
                    if (autoplay) {
                        speakThen(line, token) {
                            enterSegment(target + 1, playing)
                        }
                    }
                }
                ClassroomPhase.LECTURE -> {
                    lectureStep = 0
                    if (autoplay) speakLectureStep()
                }
                ClassroomPhase.INTERACTION -> {
                    interactionQuestion = null
                    awaitingAnswer = false
                    interactionDone = false
                    busy = true
                    val atSlide = deck.slides.getOrNull(next.slideIndex)
                    scope.launch {
                        val question = runCatching {
                            viewModel.classroomInteractionQuestion(
                                deck,
                                atSlide,
                            )
                        }.getOrNull()
                            ?: Classroom.interactionFallback(atSlide)
                        if (token != runToken) return@launch
                        busy = false
                        interactionQuestion = question
                        awaitingAnswer = true
                        teacherCaption(question)
                        if (prefs.classroomVoiceEnabled &&
                            !speaker.engineFailed
                        ) {
                            speaker.speakTracked(question) { }
                        }
                    }
                }
                ClassroomPhase.QUIZ -> {
                    if (!quizLoaded) {
                        busy = true
                        teacherCaption("讲完了，来做个小测，看看掌握得怎么样。")
                        scope.launch {
                            val items = runCatching {
                                viewModel.classroomQuiz(deck)
                            }.getOrDefault(emptyList())
                            if (token != runToken) return@launch
                            busy = false
                            quizLoaded = true
                            quizItems = items
                            quizIndex = 0
                            quizAnswered = false
                            if (items.isEmpty()) {
                                teacherCaption(
                                    "这次小测没生成出来，我们直接进入总结，" +
                                        "课后用闪卡自测。",
                                )
                            }
                        }
                    }
                }
                ClassroomPhase.SUMMARY -> {
                    if (summaryDisplay == null) {
                        busy = true
                        scope.launch {
                            val raw = runCatching {
                                viewModel.classroomSummary(
                                    deck,
                                    answers.toList(),
                                    outcomes.toList(),
                                )
                            }.getOrNull()
                            if (token != runToken) return@launch
                            busy = false
                            summaryRaw = raw
                            val display = raw
                                ?.replace(
                                    Regex(
                                        "```plenara-cards.*?```",
                                        RegexOption.DOT_MATCHES_ALL,
                                    ),
                                    "",
                                )
                                ?.trim()
                                ?.takeIf { it.isNotBlank() }
                                ?: Classroom.summaryFallback(
                                    deck,
                                    answers.toList(),
                                    outcomes.toList(),
                                )
                            summaryDisplay = display
                            teacherCaption(display)
                            playing = false
                            if (prefs.classroomVoiceEnabled &&
                                !speaker.engineFailed
                            ) {
                                speaker.speakTracked(
                                    display.take(320),
                                ) { }
                            }
                        }
                    }
                }
            }
        }
    }

    fun startLesson() {
        started = true
        playing = true
        invalidate()
        enterSegment(0, true)
    }

    fun pauseLesson() {
        playing = false
        busy = false
        invalidate()
    }

    fun resumeLesson() {
        if (!started) {
            startLesson()
            return
        }
        interrupted = false
        playing = true
        invalidate()
        when (segment?.phase) {
            ClassroomPhase.INTRO -> enterSegment(0, true)
            ClassroomPhase.LECTURE -> speakLectureStep()
            ClassroomPhase.INTERACTION -> when {
                interactionDone ->
                    enterSegment(segmentIndex + 1, true)
                awaitingAnswer -> Unit
                else -> enterSegment(segmentIndex, true)
            }
            ClassroomPhase.QUIZ ->
                if (!quizLoaded) {
                    enterSegment(segmentIndex, true)
                }
            ClassroomPhase.SUMMARY ->
                if (summaryDisplay == null) {
                    enterSegment(segmentIndex, true)
                }
            null -> Unit
        }
    }

    fun skipSegment() {
        invalidate()
        busy = false
        awaitingAnswer = false
        enterSegment(segmentIndex + 1, playing)
    }

    fun saveRecordAndExit() {
        invalidate()
        if (!recordSaved &&
            (summaryDisplay != null || answers.isNotEmpty() ||
                outcomes.isNotEmpty())
        ) {
            val record = Classroom.recordMarkdown(
                deck = deck,
                teacherName = teacherName,
                answers = answers.toList(),
                outcomes = outcomes.toList(),
                classmateLines = classmateLines.toList(),
                summaryText = summaryRaw ?: summaryDisplay,
            )
            viewModel.saveClassroomRecord(
                deck.title.ifBlank { "本节课" },
                record,
            )
            recordSaved = true
        }
        onDismiss()
    }

    fun submitInteraction(answer: String) {
        val question = interactionQuestion ?: return
        awaitingAnswer = false
        busy = true
        addCaption("我", answer, CaptionKind.ME)
        val token = runToken
        val atSlide = slide
        scope.launch {
            val feedback = runCatching {
                viewModel.classroomFeedback(question, answer, atSlide)
            }.getOrNull()
                ?: "记下了。能用自己的话说出来，就是真懂了一大半。"
            if (token != runToken) return@launch
            busy = false
            interactionDone = true
            answers += ClassroomAnswer(question, answer, feedback)
            teacherCaption(feedback)
            speakThen(feedback, token) {
                enterSegment(segmentIndex + 1, playing)
            }
        }
    }

    fun raiseHand(question: String) {
        val wasPlaying = playing
        playing = false
        invalidate()
        interrupted = true
        busy = true
        addCaption("我", question, CaptionKind.ME)
        val token = runToken
        val atSlide = slide
        scope.launch {
            val answer = runCatching {
                viewModel.classroomTeacherAnswer(
                    teacherName,
                    deck,
                    atSlide,
                    question,
                )
            }.getOrNull()
                ?: "这个问题问得好。先记下来，我们把这一页讲完，" +
                "课后在会话里细聊。"
            if (token != runToken) return@launch
            busy = false
            teacherCaption(answer)
            if (prefs.classroomVoiceEnabled && !speaker.engineFailed) {
                speaker.speakTracked(answer) { }
            }
            // Resume is explicit （继续上课） so the learner controls
            // when the lesson moves on; wasPlaying is informational.
            if (!wasPlaying) interrupted = true
        }
    }

    fun submitInput() {
        val text = input.trim()
        if (text.isEmpty() || busy) return
        input = ""
        if (awaitingAnswer) {
            submitInteraction(text)
        } else {
            raiseHand(text)
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                input = if (input.isBlank()) spoken else input + spoken
            }
        }
    }

    fun launchSpeech() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话")
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            // No recognizer on device: typing still works.
        }
    }

    val captionListState = rememberLazyListState()
    LaunchedEffect(captions.size) {
        if (captions.isNotEmpty()) {
            captionListState.animateScrollToItem(captions.lastIndex)
        }
    }

    Dialog(
        onDismissRequest = { saveRecordAndExit() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Header: title + one-tap exit back to the session.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "课堂 · " +
                                deck.title.ifBlank { "本节课" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "$teacherName 老师" +
                                if (prefs.classroomClassmatesEnabled) {
                                    " · 同学 " +
                                        roster.joinToString("、") { it.name }
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = { saveRecordAndExit() }) {
                        Text("退出课堂")
                    }
                }

                // Phase progress strip.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    phases.forEach { phase ->
                        val active = segment?.phase == phase
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme
                                            .surfaceContainerLow
                                    },
                                )
                                .padding(
                                    horizontal = 10.dp,
                                    vertical = 4.dp,
                                ),
                        ) {
                            Text(
                                text = phase.label,
                                style = MaterialTheme.typography
                                    .labelMedium,
                                fontWeight = if (active) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                                color = if (active) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                },
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${segmentIndex + 1}/${plan.size} 环节",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LinearProgressIndicator(
                    progress = {
                        (segmentIndex + 1).toFloat() /
                            plan.size.coerceAtLeast(1)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                val stage: @Composable (Modifier) -> Unit = { modifier ->
                    Card(
                        modifier = modifier,
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme
                                .surfaceContainerLow,
                        ),
                        border = BorderStroke(
                            0.6.dp,
                            MaterialTheme.colorScheme.outlineVariant
                                .copy(alpha = 0.7f),
                        ),
                        elevation = CardDefaults.cardElevation(
                            defaultElevation = 0.dp,
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement =
                                Arrangement.spacedBy(10.dp),
                        ) {
                            when (segment?.phase) {
                                ClassroomPhase.QUIZ -> {
                                    val item = quizItems
                                        .getOrNull(quizIndex)
                                    when {
                                        busy && !quizLoaded -> Text(
                                            "老师正在出题…",
                                            style = MaterialTheme
                                                .typography.bodyLarge,
                                        )
                                        item != null -> {
                                            Text(
                                                "小测 ${quizIndex + 1}/" +
                                                    "${quizItems.size}",
                                                style = MaterialTheme
                                                    .typography.labelLarge,
                                                color = MaterialTheme
                                                    .colorScheme.primary,
                                                fontWeight =
                                                    FontWeight.Bold,
                                            )
                                            key(quizIndex) {
                                                QuizCard(
                                                    quiz = item,
                                                    attempt = null,
                                                    onAnswer =
                                                        { _, _, _ -> },
                                                    onResult = { result ->
                                                        if (!quizAnswered) {
                                                            quizAnswered =
                                                                true
                                                            outcomes +=
                                                                ClassroomQuizOutcome(
                                                                    question =
                                                                        item.question,
                                                                    correct =
                                                                        result.correct,
                                                                    scoreRatio =
                                                                        result.scoreRatio,
                                                                    concept =
                                                                        item.concept,
                                                                )
                                                            viewModel
                                                                .recordQuizResult(
                                                                    -(
                                                                        System
                                                                            .currentTimeMillis() +
                                                                            quizIndex
                                                                        ),
                                                                    result,
                                                                )
                                                        }
                                                    },
                                                    onShortAnswerGrade =
                                                        { quiz, answer ->
                                                            viewModel
                                                                .gradeShortAnswer(
                                                                    quiz,
                                                                    answer,
                                                                )
                                                        },
                                                )
                                            }
                                            if (quizAnswered) {
                                                Button(
                                                    onClick = {
                                                        if (quizIndex <
                                                            quizItems
                                                                .lastIndex
                                                        ) {
                                                            quizIndex += 1
                                                            quizAnswered =
                                                                false
                                                        } else {
                                                            enterSegment(
                                                                segmentIndex +
                                                                    1,
                                                                playing,
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .fillMaxWidth(),
                                                ) {
                                                    Text(
                                                        if (quizIndex <
                                                            quizItems
                                                                .lastIndex
                                                        ) {
                                                            "下一题"
                                                        } else {
                                                            "进入总结"
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                        else -> {
                                            Text(
                                                "本节小测未生成，" +
                                                    "直接进入总结。",
                                                style = MaterialTheme
                                                    .typography.bodyLarge,
                                            )
                                            Button(
                                                onClick = {
                                                    enterSegment(
                                                        segmentIndex + 1,
                                                        playing,
                                                    )
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth(),
                                            ) {
                                                Text("进入总结")
                                            }
                                        }
                                    }
                                }
                                ClassroomPhase.SUMMARY -> {
                                    Text(
                                        "课堂总结",
                                        style = MaterialTheme.typography
                                            .headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    val display = summaryDisplay
                                    if (display == null) {
                                        Text(
                                            "老师正在总结…",
                                            style = MaterialTheme
                                                .typography.bodyLarge,
                                        )
                                    } else {
                                        MarkdownText(
                                            text = display,
                                            baseStyle = MaterialTheme
                                                .typography.bodyLarge,
                                        )
                                        if (outcomes.isNotEmpty()) {
                                            Text(
                                                "小测 " +
                                                    outcomes.count {
                                                        it.correct
                                                    } +
                                                    "/${outcomes.size} " +
                                                    "题答对 · 互动回答 " +
                                                    "${answers.size} 次",
                                                style = MaterialTheme
                                                    .typography.bodyMedium,
                                                color = MaterialTheme
                                                    .colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                        Button(
                                            onClick = {
                                                saveRecordAndExit()
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        ) {
                                            Text("保存课堂纪要并下课")
                                        }
                                    }
                                }
                                else -> {
                                    if (slide != null) {
                                        SlideBody(
                                            slide = slide,
                                            index = slideIndex,
                                            spotlight = true,
                                            selectedElement =
                                                focusElement,
                                            onSelectElement = { element ->
                                                if (segment?.phase ==
                                                    ClassroomPhase.LECTURE
                                                ) {
                                                    val step = CoursePlayer
                                                        .stepForElement(
                                                            currentLectureSteps(),
                                                            slideIndex,
                                                            element,
                                                        )
                                                    if (step >= 0) {
                                                        lectureStep = step
                                                        if (playing) {
                                                            invalidate()
                                                            speakLectureStep()
                                                        }
                                                    }
                                                }
                                            },
                                        )
                                    } else {
                                        Text(
                                            deck.title.ifBlank { "本节课" },
                                            style = MaterialTheme
                                                .typography.headlineSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    if (showBoard &&
                                        !slide?.note.isNullOrBlank()
                                    ) {
                                        Card(
                                            shape = RoundedCornerShape(
                                                14.dp,
                                            ),
                                            colors = CardDefaults
                                                .cardColors(
                                                    containerColor =
                                                        MaterialTheme
                                                            .colorScheme
                                                            .surface,
                                                ),
                                            elevation = CardDefaults
                                                .cardElevation(
                                                    defaultElevation = 0.dp,
                                                ),
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .padding(14.dp),
                                                verticalArrangement =
                                                    Arrangement
                                                        .spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    "板书",
                                                    style = MaterialTheme
                                                        .typography
                                                        .labelLarge,
                                                    color = MaterialTheme
                                                        .colorScheme
                                                        .primary,
                                                    fontWeight =
                                                        FontWeight.Bold,
                                                )
                                                MarkdownText(
                                                    text = slide?.note
                                                        .orEmpty(),
                                                    baseStyle =
                                                        MaterialTheme
                                                            .typography
                                                            .bodyLarge,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val sidePanel: @Composable (Modifier) -> Unit = { modifier ->
                    Column(
                        modifier = modifier,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Classmate seats.
                        if (prefs.classroomClassmatesEnabled) {
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(14.dp),
                                verticalAlignment =
                                    Alignment.CenterVertically,
                            ) {
                                Column(
                                    horizontalAlignment =
                                        Alignment.CenterHorizontally,
                                ) {
                                    ChatAvatar(
                                        name = teacherName,
                                        size = 40.dp,
                                        colorArgb = teacherColor,
                                    )
                                    Text(
                                        teacherName,
                                        style = MaterialTheme.typography
                                            .labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                roster.forEach { classmate ->
                                    val speaking =
                                        speakingClassmateId ==
                                            classmate.id
                                    Column(
                                        horizontalAlignment =
                                            Alignment.CenterHorizontally,
                                        modifier = Modifier.alpha(
                                            if (speaking) 1f else 0.75f,
                                        ),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(
                                                    if (speaking) {
                                                        MaterialTheme
                                                            .colorScheme
                                                            .primaryContainer
                                                    } else {
                                                        MaterialTheme
                                                            .colorScheme
                                                            .surfaceContainerLow
                                                    },
                                                )
                                                .padding(3.dp),
                                        ) {
                                            ChatAvatar(
                                                name = classmate.name,
                                                size = 36.dp,
                                                colorArgb =
                                                    classmate.colorArgb,
                                            )
                                        }
                                        Text(
                                            classmate.name,
                                            style = MaterialTheme
                                                .typography.labelSmall,
                                            fontWeight = if (speaking) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            },
                                        )
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = if (busy) {
                                        "思考中…"
                                    } else if (playing) {
                                        "上课中"
                                    } else if (started) {
                                        "已暂停"
                                    } else {
                                        "待上课"
                                    },
                                    style = MaterialTheme.typography
                                        .labelMedium,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                        // Subtitle stream.
                        LazyColumn(
                            state = captionListState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            verticalArrangement =
                                Arrangement.spacedBy(8.dp),
                        ) {
                            items(
                                captions,
                                key = { it.id },
                            ) { caption ->
                                CaptionRow(caption)
                            }
                        }
                    }
                }

                if (adaptive.isWide && adaptive.isLandscape) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(12.dp),
                    ) {
                        stage(Modifier.weight(1.35f).fillMaxSize())
                        sidePanel(Modifier.weight(1f).fillMaxSize())
                    }
                } else {
                    stage(
                        Modifier
                            .weight(1.25f)
                            .fillMaxWidth(),
                    )
                    sidePanel(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }

                // Controls.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!started) {
                        Button(
                            onClick = { startLesson() },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("开始上课")
                        }
                    } else if (interrupted) {
                        Button(
                            onClick = { resumeLesson() },
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("继续上课")
                        }
                    } else if (playing) {
                        OutlinedButton(
                            onClick = { pauseLesson() },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("暂停")
                        }
                    } else {
                        Button(
                            onClick = { resumeLesson() },
                            enabled = segment?.phase !=
                                ClassroomPhase.SUMMARY,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("继续")
                        }
                    }
                    OutlinedButton(
                        onClick = { skipSegment() },
                        enabled = started &&
                            segmentIndex < plan.lastIndex && !busy,
                    ) {
                        Text("跳过本节")
                    }
                    if (!slide?.note.isNullOrBlank()) {
                        TextButton(
                            onClick = { showBoard = !showBoard },
                        ) {
                            Text(if (showBoard) "收起板书" else "板书")
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "同学",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Switch(
                        checked = prefs.classroomClassmatesEnabled,
                        onCheckedChange = { checked ->
                            viewModel.updatePrefs {
                                it.copy(
                                    classroomClassmatesEnabled = checked,
                                )
                            }
                        },
                    )
                    Text(
                        "讲授语音",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Switch(
                        checked = prefs.classroomVoiceEnabled,
                        onCheckedChange = { checked ->
                            viewModel.updatePrefs {
                                it.copy(
                                    classroomVoiceEnabled = checked,
                                )
                            }
                            if (!checked && playing) {
                                // stop() voids the tracked TTS callback
                                // and the beat would never advance:
                                // restart current beat in pacing mode
                                // once the pref lands.
                                scope.launch {
                                    delay(300)
                                    if (playing) resumeLesson()
                                }
                            }
                        },
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = when (segment?.phase) {
                            ClassroomPhase.INTERACTION ->
                                if (awaitingAnswer) {
                                    "轮到你回答"
                                } else {
                                    "互动环节"
                                }
                            ClassroomPhase.QUIZ -> "小测环节"
                            ClassroomPhase.SUMMARY -> "总结环节"
                            else -> "有问题随时举手"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Raise-hand / answer input (text or voice).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                if (awaitingAnswer) {
                                    "说说你的理解…"
                                } else {
                                    "举手提问…"
                                },
                            )
                        },
                        singleLine = false,
                        maxLines = 3,
                        enabled = started && !busy &&
                            segment?.phase != ClassroomPhase.QUIZ &&
                            segment?.phase != ClassroomPhase.SUMMARY,
                    )
                    TextButton(
                        onClick = { launchSpeech() },
                        enabled = started && !busy,
                    ) {
                        Text("语音")
                    }
                    Button(
                        onClick = { submitInput() },
                        enabled = started && !busy &&
                            input.isNotBlank(),
                    ) {
                        Text(if (awaitingAnswer) "回答" else "举手")
                    }
                }
            }
        }
    }
}

@Composable
private fun CaptionRow(caption: ClassroomCaption) {
    val scheme = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (caption.kind == CaptionKind.ME) {
            Spacer(Modifier.weight(1f))
        }
        if (caption.kind != CaptionKind.SYSTEM) {
            ChatAvatar(
                name = caption.speaker,
                size = 32.dp,
                colorArgb = caption.colorArgb.takeIf { it != 0L },
            )
        }
        Column(
            modifier = Modifier
                .weight(if (caption.kind == CaptionKind.ME) {
                    4f
                } else {
                    1f
                })
                .clip(RoundedCornerShape(14.dp))
                .background(
                    when (caption.kind) {
                        CaptionKind.TEACHER -> scheme.primaryContainer
                            .copy(alpha = 0.55f)
                        CaptionKind.ME -> scheme.secondaryContainer
                            .copy(alpha = 0.7f)
                        else -> scheme.surfaceContainerLow
                    },
                )
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = caption.speaker,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = scheme.primary,
            )
            MarkdownText(
                text = caption.text,
                baseStyle = MaterialTheme.typography.bodyMedium,
            )
        }
        if (caption.kind != CaptionKind.ME) {
            Spacer(Modifier.size(24.dp))
        }
    }
}
