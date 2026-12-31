package com.plenara.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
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
import com.plenara.app.agent.ActionPlayer
import com.plenara.app.agent.ActionPlayerState
import com.plenara.app.agent.BoardItem
import com.plenara.app.agent.ClassAction
import com.plenara.app.agent.ClassActionParser
import com.plenara.app.agent.Classroom
import com.plenara.app.agent.ClassroomAnswer
import com.plenara.app.agent.ClassroomPhase
import com.plenara.app.agent.ClassroomQuizOutcome
import com.plenara.app.agent.ClassroomResume
import com.plenara.app.agent.ClassroomResumeCodec
import com.plenara.app.agent.CoursePlayer
import com.plenara.app.agent.DeckData
import com.plenara.app.agent.PlotData
import com.plenara.app.agent.QuizData
import com.plenara.app.agent.SimSpec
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
 *
 * v0.17.0 Block B （老师操作界面）: a lecture slide may carry a
 * plenara-actions script (agent/ClassActions.kt) — the stage then
 * executes say/spotlight/laser/board/sim/setParam/plot/ask/pause/
 * highlight step by step through an ActionPlayer queue, with
 * pause/resume, skip-next-action, raise-hand interrupt that keeps
 * the queue position, and point-and-ask on slide elements, the
 * whiteboard, the sim and the plot. Slides without actions keep
 * the legacy narration flow exactly as before.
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
    /**
     * Stored deck id when the caller has one (deck library); 0 for
     * inline chat decks, whose resume identity falls back to a
     * content hash (see ClassroomResumeCodec.deckKey).
     */
    deckId: Long = 0L,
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
    val ttsModelConfig by viewModel.ttsModelConfig.collectAsState()
    val speaker = rememberTtsSpeaker(
        modelConfig = ttsModelConfig,
        onModelFallback = { reason -> viewModel.notify(reason) },
    )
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

    // Progress persistence (v0.19): snapshot into
    // prefs.classroomResumeJson on segment/answer change and on
    // exit; restored paused on re-entry; cleared at the summary.
    val deckKey = remember(deck, deckId) {
        ClassroomResumeCodec.deckKey(deck, deckId)
    }
    var resumeApplied by remember(deck) { mutableStateOf(false) }
    /** In-lesson time already banked (paused time excluded). */
    var elapsedBaseMs by remember(deck) { mutableStateOf(0L) }
    /** Wall-clock start of the current playing stretch; 0 = paused. */
    var sessionStartMs by remember(deck) { mutableStateOf(0L) }

    // Teacher action stage (v0.17.0 Block B). The player is pure
    // logic; playerTick mirrors its transitions into composition.
    val actionPlayer = remember(deck) { ActionPlayer() }
    var playerTick by remember(deck) { mutableIntStateOf(0) }
    var actionOriginLecture by remember(deck) { mutableStateOf(false) }
    var askFromAction by remember(deck) { mutableStateOf(false) }
    val boardItems = remember(deck) {
        mutableStateListOf<BoardItem>()
    }
    var showWhiteboard by remember(deck) { mutableStateOf(false) }
    var selectedBoardIndex by remember(deck) { mutableIntStateOf(-1) }
    var laserX by remember(deck) { mutableStateOf<Float?>(null) }
    var laserY by remember(deck) { mutableStateOf<Float?>(null) }
    var focusOverride by remember(deck) { mutableStateOf<Int?>(null) }
    var highlightElement by remember(deck) {
        mutableStateOf<Int?>(null)
    }
    var simSpec by remember(deck) { mutableStateOf<SimSpec?>(null) }
    var showSim by remember(deck) { mutableStateOf(false) }
    var simExternalParams by remember(deck) {
        mutableStateOf<Map<String, Double>>(emptyMap())
    }
    var simNonce by remember(deck) { mutableIntStateOf(0) }
    var plotData by remember(deck) { mutableStateOf<PlotData?>(null) }
    var showPlot by remember(deck) { mutableStateOf(false) }
    // Point-and-ask: what the learner tapped, shown as a chip above
    // the input. Local state only — no focus request, so the
    // keyboard never opens/closes on its own.
    var askContext by remember(deck) { mutableStateOf<String?>(null) }
    var askContextElement by remember(deck) {
        mutableStateOf<Int?>(null)
    }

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
    // Sanitized slide: plenara-actions blocks are stripped from the
    // note/script so narration and the 板书 card never speak or show
    // raw action JSON.
    val lectureSteps = remember(deck, slideIndex) {
        slide?.let {
            CoursePlayer.stepsForSlide(
                slideIndex,
                Classroom.sanitizedSlide(it),
            )
        }.orEmpty()
    }
    val cleanNote = remember(slide) {
        slide?.let { Classroom.cleanSlideText(it.note) }.orEmpty()
    }
    val focusElement = focusOverride
        ?: lectureSteps.getOrNull(lectureStep)?.focus ?: 0
    // Reading playerTick subscribes this composition to player
    // transitions (the player itself is plain, non-snapshot logic).
    val playerVersion = playerTick

    // Steps for the live segment, computed from state (not from a
    // composition-captured list) so advancing slide -> slide inside a
    // TTS callback never replays the previous slide.
    fun currentLectureSteps(): List<CoursePlayer.Step> {
        val seg = plan.getOrNull(segmentIndex) ?: return emptyList()
        val at = deck.slides.getOrNull(seg.slideIndex)
            ?: return emptyList()
        return CoursePlayer.stepsForSlide(
            seg.slideIndex,
            Classroom.sanitizedSlide(at),
        )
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

    fun elapsedNowMs(): Long = elapsedBaseMs +
        if (sessionStartMs > 0L) {
            (System.currentTimeMillis() - sessionStartMs)
                .coerceAtLeast(0L)
        } else {
            0L
        }

    /** Banks the current playing stretch into [elapsedBaseMs]. */
    fun foldElapsed() {
        if (sessionStartMs > 0L) {
            elapsedBaseMs = elapsedNowMs()
            sessionStartMs = 0L
        }
    }

    /**
     * Saves the lesson snapshot (deck, segment/page, phase, answers,
     * outcomes, classmate lines, elapsed). No-op before the lesson
     * starts or once the summary is up (completion clears instead).
     * Goes through updatePrefs, whose debounced flush lands in
     * DataStore well before a later kill in normal use.
     */
    fun persistResume() {
        if (!started || summaryDisplay != null) return
        val seg = plan.getOrNull(segmentIndex) ?: return
        val json = ClassroomResumeCodec.encode(
            ClassroomResume(
                deckKey = deckKey,
                deckTitle = deck.title,
                segmentIndex = segmentIndex,
                slideIndex = seg.slideIndex,
                phase = seg.phase.name,
                lectureStep = lectureStep,
                quizIndex = quizIndex,
                answers = answers.toList(),
                outcomes = outcomes.toList(),
                classmateLines = classmateLines.toList(),
                elapsedMs = elapsedNowMs(),
                updatedAt = System.currentTimeMillis(),
            ),
        )
        viewModel.updatePrefs { current ->
            if (current.classroomResumeJson == json) {
                current
            } else {
                current.copy(classroomResumeJson = json)
            }
        }
    }

    /** Clears the snapshot only if it is this deck's (single slot). */
    fun clearResumeIfMine() {
        viewModel.updatePrefs { current ->
            val saved = ClassroomResumeCodec
                .decode(current.classroomResumeJson)
            if (saved?.deckKey == deckKey) {
                current.copy(classroomResumeJson = "")
            } else {
                current
            }
        }
    }

    // Restore an in-progress lesson for this deck, paused, once the
    // stored prefs arrive (the flow starts at defaults). Starting
    // manually first wins: a started lesson is never rewound.
    LaunchedEffect(prefs.classroomResumeJson) {
        if (resumeApplied || started) return@LaunchedEffect
        val resume = ClassroomResumeCodec
            .decode(prefs.classroomResumeJson)
            ?: return@LaunchedEffect
        if (resume.deckKey != deckKey || !resume.hasProgress) {
            return@LaunchedEffect
        }
        val target = ClassroomResumeCodec
            .resumeSegmentIndex(resume, plan)
            ?: return@LaunchedEffect
        resumeApplied = true
        segmentIndex = target
        lectureStep = resume.lectureStep
        quizIndex = resume.quizIndex
        answers.clear()
        answers.addAll(resume.answers)
        outcomes.clear()
        outcomes.addAll(resume.outcomes)
        classmateLines.clear()
        classmateLines.addAll(resume.classmateLines)
        // Preserve the classmate throttle across the restart.
        if (classmateLines.isNotEmpty()) {
            lastClassmateSegment = target
        }
        elapsedBaseMs = resume.elapsedMs
        sessionStartMs = 0L
        started = true
        playing = false
        interrupted = true
        val minutes = (resume.elapsedMs / 60_000L).toInt()
        addCaption(
            "课堂",
            "已恢复上次进度：第 ${target + 1}/${plan.size} 环节" +
                "（${plan[target].phase.label}）" +
                if (resume.answers.isNotEmpty()) {
                    "，已回答 ${resume.answers.size} 次"
                } else {
                    ""
                } +
                if (minutes > 0) "，已上课约 $minutes 分钟" else "" +
                "。点「继续上课」接着讲。",
            CaptionKind.SYSTEM,
        )
    }

    // Save on every meaningful change (segment/page, narration
    // step, quiz item, answers, outcomes, classmate lines).
    LaunchedEffect(
        segmentIndex, lectureStep, quizIndex,
        answers.size, outcomes.size, classmateLines.size, started,
    ) {
        if (started) persistResume()
    }

    // Lesson complete once the summary is on stage: no resume.
    LaunchedEffect(summaryDisplay) {
        if (summaryDisplay != null) clearResumeIfMine()
    }

    // Speak (or pace by reading time when voice is off), then run
    // [onDone] only if this beat is still the live one.
    fun speakThen(text: String, token: Int, onDone: () -> Unit) {
        if (prefs.classroomVoiceEnabled && speaker.canSpeak) {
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
            val cleanLine = line?.let {
                ClassActionParser.extract(it).cleanText
            }
            if (!cleanLine.isNullOrBlank()) {
                classmateLines += classmate.name to cleanLine
                speakingClassmateId = classmate.id
                addCaption(
                    classmate.name,
                    cleanLine,
                    CaptionKind.CLASSMATE,
                    classmate.colorArgb,
                )
                // Classmate voice (v0.19): read the line aloud via
                // the same TTS speaker, then hand the floor back.
                // Throttling is the existing shouldClassmateSpeak
                // cap/gap plus the 90-char line cap; the toggle and
                // engine failure fall back to the silent beat.
                // Pause/exit stop() voids the tracked callback, so a
                // stale line can never advance a left lesson.
                if (prefs.classmateVoiceEnabled && speaker.canSpeak) {
                    speaker.speakTracked(cleanLine) {
                        if (token == runToken) {
                            speakingClassmateId = null
                            next()
                        }
                    }
                    return@launch
                }
                delay(900L)
                if (token != runToken) return@launch
                speakingClassmateId = null
            }
            next()
        }
    }


    // ---- Teacher action execution (v0.17.0 Block B) ----

    fun syncPlayer() {
        playerTick += 1
    }

    lateinit var executeCurrentAction: () -> Unit
    lateinit var advanceAction: () -> Unit

    // Queue exhausted: a lecture script hands over to the classmate
    // beat then the next segment; an ad-hoc demonstration (from a
    // raised-hand answer) returns to the interrupted lesson.
    fun finishActions() {
        syncPlayer()
        laserX = null
        laserY = null
        highlightElement = null
        askFromAction = false
        val phase = plan.getOrNull(segmentIndex)?.phase
        if (actionOriginLecture &&
            phase == ClassroomPhase.LECTURE
        ) {
            val token = runToken
            maybeClassmateThen {
                if (token == runToken) {
                    enterSegment(segmentIndex + 1, playing)
                }
            }
        } else {
            playing = false
            if (started) interrupted = true
        }
    }

    advanceAction = {
        val next = actionPlayer.advance()
        syncPlayer()
        if (next == null) {
            if (actionPlayer.isFinished) finishActions()
        } else {
            executeCurrentAction()
        }
    }

    executeCurrentAction = {
        val action = actionPlayer.current()
        if (action == null ||
            actionPlayer.state != ActionPlayerState.PLAYING
        ) {
            syncPlayer()
        } else {
            val token = runToken
            // Non-speech actions hold the stage briefly so the
            // learner sees each move land; token-guarded like TTS.
            fun pace(ms: Long) {
                scope.launch {
                    delay(ms)
                    if (token == runToken) advanceAction()
                }
            }
            when (action) {
                is ClassAction.Say -> {
                    teacherCaption(action.text)
                    speakThen(action.text, token) { advanceAction() }
                }
                is ClassAction.Spotlight -> {
                    focusOverride = action.element
                    highlightElement = null
                    pace(420L)
                }
                is ClassAction.Highlight -> {
                    focusOverride = action.element
                    highlightElement = action.element
                    pace(650L)
                }
                is ClassAction.Laser -> {
                    laserX = action.x
                    laserY = action.y
                    pace(520L)
                }
                is ClassAction.Board -> {
                    boardItems += action.item
                    if (boardItems.size > 40) {
                        boardItems.subList(
                            0,
                            boardItems.size - 40,
                        ).clear()
                    }
                    selectedBoardIndex = -1
                    showWhiteboard = true
                    pace(560L)
                }
                ClassAction.ClearBoard -> {
                    boardItems.clear()
                    selectedBoardIndex = -1
                    pace(320L)
                }
                is ClassAction.Sim -> {
                    simSpec = action.spec
                    simExternalParams = emptyMap()
                    simNonce += 1
                    showSim = true
                    pace(700L)
                }
                ClassAction.CloseSim -> {
                    showSim = false
                    pace(320L)
                }
                is ClassAction.SetParam -> {
                    if (simSpec != null) {
                        showSim = true
                        simExternalParams = simExternalParams +
                            (action.name to action.value)
                        simNonce += 1
                        pace(850L)
                    } else {
                        // No sim on stage: the move has nowhere to
                        // land, skip it without stalling the queue.
                        pace(200L)
                    }
                }
                is ClassAction.Plot -> {
                    plotData = action.spec
                    showPlot = true
                    pace(700L)
                }
                is ClassAction.Ask -> {
                    actionPlayer.awaitAnswer()
                    askFromAction = true
                    interactionQuestion = action.question
                    interactionDone = false
                    awaitingAnswer = true
                    teacherCaption(action.question)
                    if (prefs.classroomVoiceEnabled &&
                        speaker.canSpeak
                    ) {
                        speaker.speakTracked(action.question) { }
                    }
                }
                is ClassAction.Pause -> pace(
                    (action.seconds * 1_000).toLong()
                        .coerceIn(200L, 15_000L),
                )
            }
            syncPlayer()
        }
    }

    fun startActions(
        actions: List<ClassAction>,
        originLecture: Boolean,
        autoplay: Boolean,
    ) {
        actionOriginLecture = originLecture
        actionPlayer.load(actions, autoplay)
        syncPlayer()
        if (autoplay && actions.isNotEmpty()) executeCurrentAction()
    }

    // Learner-driven skip of the action on stage. Works playing,
    // paused, interrupted, or while an ask awaits its answer
    // (skipping the ask abandons the question and plays on).
    fun skipNextAction() {
        if (!actionPlayer.isActive) return
        invalidate()
        busy = false
        if (askFromAction) {
            askFromAction = false
            awaitingAnswer = false
        }
        val next = actionPlayer.skip()
        syncPlayer()
        if (next == null) {
            finishActions()
        } else if (playing &&
            actionPlayer.state == ActionPlayerState.PLAYING
        ) {
            executeCurrentAction()
        }
    }

    // Point-and-ask: tapping a slide element / whiteboard item /
    // sim / plot arms the input with a context chip. It never
    // touches playback or keyboard focus by itself.
    fun pointAsk(label: String, element: Int? = null) {
        if (!started || busy || awaitingAnswer) return
        val phase = plan.getOrNull(segmentIndex)?.phase
        if (phase == ClassroomPhase.QUIZ ||
            phase == ClassroomPhase.SUMMARY
        ) {
            return
        }
        askContext = label
        askContextElement = element
        if (element != null) focusOverride = element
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
            laserX = null
            laserY = null
            highlightElement = null
            focusOverride = null
            if (next.phase != ClassroomPhase.LECTURE &&
                actionPlayer.isActive
            ) {
                actionPlayer.clear()
                askFromAction = false
                syncPlayer()
            }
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
                    val actions = Classroom.slideActions(
                        deck.slides.getOrNull(next.slideIndex),
                    )
                    if (actions.isNotEmpty()) {
                        startActions(
                            actions,
                            originLecture = true,
                            autoplay = autoplay,
                        )
                    } else {
                        actionPlayer.clear()
                        syncPlayer()
                        if (autoplay) speakLectureStep()
                    }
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
                        val cleanQuestion = ClassActionParser
                            .extract(question).cleanText
                            .ifBlank { question }
                        interactionQuestion = cleanQuestion
                        awaitingAnswer = true
                        teacherCaption(cleanQuestion)
                        if (prefs.classroomVoiceEnabled &&
                            speaker.canSpeak
                        ) {
                            speaker.speakTracked(cleanQuestion) { }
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
                            val cleanDisplay = ClassActionParser
                                .extract(display).cleanText
                                .ifBlank { display }
                            summaryDisplay = cleanDisplay
                            teacherCaption(cleanDisplay)
                            playing = false
                            if (prefs.classroomVoiceEnabled &&
                                speaker.canSpeak
                            ) {
                                speaker.speakTracked(
                                    cleanDisplay.take(320),
                                ) { }
                            }
                        }
                    }
                }
            }
        }
    }

    fun startLesson() {
        // Fresh lesson: any restored/other snapshot is superseded
        // by the first persistResume from segment 0.
        answers.clear()
        outcomes.clear()
        classmateLines.clear()
        lastClassmateSegment = -1
        elapsedBaseMs = 0L
        sessionStartMs = System.currentTimeMillis()
        started = true
        playing = true
        boardItems.clear()
        showWhiteboard = false
        selectedBoardIndex = -1
        simSpec = null
        showSim = false
        simExternalParams = emptyMap()
        plotData = null
        showPlot = false
        askContext = null
        askContextElement = null
        askFromAction = false
        actionPlayer.clear()
        syncPlayer()
        invalidate()
        enterSegment(0, true)
    }

    fun pauseLesson() {
        playing = false
        busy = false
        foldElapsed()
        actionPlayer.pause()
        syncPlayer()
        invalidate()
        persistResume()
    }

    fun resumeLesson() {
        if (!started) {
            startLesson()
            return
        }
        if (sessionStartMs == 0L) {
            sessionStartMs = System.currentTimeMillis()
        }
        interrupted = false
        playing = true
        invalidate()
        if (actionPlayer.isActive) {
            // Resume the action queue at the exact position the
            // pause/interrupt froze it; an interrupted ask goes
            // back to awaiting its answer.
            actionPlayer.resume()
            syncPlayer()
            when (actionPlayer.state) {
                ActionPlayerState.PLAYING -> executeCurrentAction()
                ActionPlayerState.AWAITING_ANSWER ->
                    awaitingAnswer = true
                else -> Unit
            }
            return
        }
        if (actionPlayer.isFinished && actionOriginLecture &&
            segment?.phase == ClassroomPhase.LECTURE
        ) {
            enterSegment(segmentIndex + 1, true)
            return
        }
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
        askFromAction = false
        actionPlayer.clear()
        syncPlayer()
        enterSegment(segmentIndex + 1, playing)
    }

    fun saveRecordAndExit() {
        // Exit mid-lesson keeps a resume snapshot; exit after the
        // summary (complete) clears it.
        foldElapsed()
        if (summaryDisplay != null) {
            clearResumeIfMine()
        } else {
            persistResume()
        }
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
            val extracted = ClassActionParser.extract(feedback)
            val cleanFeedback = extracted.cleanText
                .ifBlank { feedback }
            answers += ClassroomAnswer(
                question,
                answer,
                cleanFeedback,
            )
            teacherCaption(cleanFeedback)
            // Demonstration moves inside the feedback play right
            // after the ask, before the lecture queue continues.
            if (extracted.actions.isNotEmpty() &&
                actionPlayer.isActive
            ) {
                actionPlayer.insertNext(extracted.actions)
                syncPlayer()
            }
            speakThen(cleanFeedback, token) {
                if (askFromAction) {
                    askFromAction = false
                    val next = actionPlayer.answerGiven()
                    syncPlayer()
                    if (next == null) {
                        finishActions()
                    } else {
                        executeCurrentAction()
                    }
                } else {
                    enterSegment(segmentIndex + 1, playing)
                }
            }
        }
    }

    fun raiseHand(question: String, displayText: String = question) {
        val wasPlaying = playing
        playing = false
        invalidate()
        // Freeze the action queue at its current position; the
        // lesson resumes from exactly this action afterwards.
        actionPlayer.interrupt()
        syncPlayer()
        interrupted = true
        busy = true
        addCaption("我", displayText, CaptionKind.ME)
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
            val extracted = ClassActionParser.extract(answer)
            val cleanAnswer = extracted.cleanText.ifBlank { answer }
            teacherCaption(cleanAnswer)
            if (extracted.actions.isEmpty()) {
                if (prefs.classroomVoiceEnabled &&
                    speaker.canSpeak
                ) {
                    speaker.speakTracked(cleanAnswer) { }
                }
                // Resume is explicit （继续上课） so the learner
                // controls when the lesson moves on; wasPlaying is
                // informational.
                if (!wasPlaying) interrupted = true
            } else {
                // The teacher demonstrates while answering: speak the
                // answer first, then run the demo moves — inserted
                // after the frozen action when a lecture queue is
                // live, so the queue position is never lost.
                speakThen(cleanAnswer, token) {
                    interrupted = false
                    playing = true
                    if (actionPlayer.isActive) {
                        actionPlayer.insertNext(extracted.actions)
                        actionPlayer.resume()
                        syncPlayer()
                        if (actionPlayer.state ==
                            ActionPlayerState.PLAYING
                        ) {
                            executeCurrentAction()
                        } else {
                            awaitingAnswer = true
                        }
                    } else {
                        startActions(
                            extracted.actions,
                            originLecture = false,
                            autoplay = true,
                        )
                    }
                }
            }
        }
    }

    fun submitInput() {
        val text = input.trim()
        if (text.isEmpty() || busy) return
        input = ""
        if (awaitingAnswer) {
            submitInteraction(text)
        } else {
            val context = askContext
            askContext = null
            askContextElement = null
            selectedBoardIndex = -1
            if (context != null) {
                raiseHand(
                    question = "（指着$context）$text",
                    displayText = text,
                )
            } else {
                raiseHand(text)
            }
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
                  Box(modifier = modifier) {
                    Card(
                        modifier = Modifier.fillMaxSize(),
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
                                                val text = CoursePlayer
                                                    .elementsOf(slide)
                                                    .getOrNull(element)
                                                    ?.replace(
                                                        Regex("\\s+"),
                                                        " ",
                                                    )
                                                    ?.trim()
                                                    ?.take(28)
                                                pointAsk(
                                                    label = if (
                                                        text.isNullOrBlank()
                                                    ) {
                                                        "讲义第 " +
                                                            "${element + 1}" +
                                                            " 个要点"
                                                    } else {
                                                        "讲义「$text」"
                                                    },
                                                    element = element,
                                                )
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
                                    val highlighted = highlightElement
                                    if (highlighted != null) {
                                        Box(
                                            modifier = Modifier
                                                .clip(
                                                    RoundedCornerShape(50),
                                                )
                                                .background(
                                                    MaterialTheme
                                                        .colorScheme
                                                        .primaryContainer,
                                                )
                                                .padding(
                                                    horizontal = 10.dp,
                                                    vertical = 4.dp,
                                                ),
                                        ) {
                                            Text(
                                                "高亮：第 " +
                                                    "${highlighted + 1}" +
                                                    " 个要点",
                                                style = MaterialTheme
                                                    .typography.labelMedium,
                                                fontWeight =
                                                    FontWeight.Bold,
                                                color = MaterialTheme
                                                    .colorScheme
                                                    .onPrimaryContainer,
                                            )
                                        }
                                    }
                                    if (showWhiteboard) {
                                        Whiteboard(
                                            items = boardItems,
                                            selectedIndex =
                                                selectedBoardIndex,
                                            onItemTap = { index, item ->
                                                selectedBoardIndex = index
                                                pointAsk(
                                                    item.contextLabel(),
                                                )
                                            },
                                        )
                                    }
                                    val activeSim = simSpec
                                    if (showSim && activeSim != null) {
                                        Row(
                                            verticalAlignment =
                                                Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                "仿真 · " +
                                                    activeSim.title
                                                        .ifBlank { "实验" },
                                                style = MaterialTheme
                                                    .typography.labelLarge,
                                                color = MaterialTheme
                                                    .colorScheme.primary,
                                                fontWeight =
                                                    FontWeight.Bold,
                                                modifier =
                                                    Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow =
                                                    TextOverflow.Ellipsis,
                                            )
                                            TextButton(
                                                onClick = {
                                                    pointAsk(
                                                        "仿真「" +
                                                            activeSim.title
                                                                .ifBlank {
                                                                    "实验"
                                                                } +
                                                            "」",
                                                    )
                                                },
                                            ) {
                                                Text("指着仿真问")
                                            }
                                            TextButton(
                                                onClick = {
                                                    showSim = false
                                                },
                                            ) {
                                                Text("收起")
                                            }
                                        }
                                        SimCard(
                                            spec = activeSim,
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                            externalParams =
                                                simExternalParams,
                                            paramNonce = simNonce,
                                        )
                                    }
                                    val activePlot = plotData
                                    if (showPlot && activePlot != null) {
                                        Row(
                                            verticalAlignment =
                                                Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                "图像 · " +
                                                    activePlot.title
                                                        .ifBlank {
                                                            "函数图像"
                                                        },
                                                style = MaterialTheme
                                                    .typography.labelLarge,
                                                color = MaterialTheme
                                                    .colorScheme.primary,
                                                fontWeight =
                                                    FontWeight.Bold,
                                                modifier =
                                                    Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow =
                                                    TextOverflow.Ellipsis,
                                            )
                                            TextButton(
                                                onClick = {
                                                    pointAsk(
                                                        "图像「" +
                                                            activePlot.title
                                                                .ifBlank {
                                                                    "函数图像"
                                                                } +
                                                            "」",
                                                    )
                                                },
                                            ) {
                                                Text("指着图像问")
                                            }
                                            TextButton(
                                                onClick = {
                                                    showPlot = false
                                                },
                                            ) {
                                                Text("收起")
                                            }
                                        }
                                        PlotCard(
                                            plot = activePlot,
                                            modifier = Modifier
                                                .fillMaxWidth(),
                                        )
                                    }
                                    if (showBoard &&
                                        cleanNote.isNotBlank()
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
                                                    text = cleanNote,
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
                    // Teacher laser pointer (relative stage coords).
                    val lx = laserX
                    val ly = laserY
                    if (lx != null && ly != null) {
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Box(
                                modifier = Modifier
                                    .offset(
                                        x = maxWidth * lx - 7.dp,
                                        y = maxHeight * ly - 7.dp,
                                    )
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme.error,
                                    )
                                    .border(
                                        2.dp,
                                        MaterialTheme.colorScheme.surface,
                                        CircleShape,
                                    ),
                            )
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

                // Teacher action readout: where the queue is, what
                // the teacher is doing, and whether it is waiting.
                if (playerVersion >= 0 && actionPlayer.isActive) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement =
                            Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "老师操作 " +
                                "${actionPlayer.index + 1}/" +
                                "${actionPlayer.size} · " +
                                (actionPlayer.current()?.label ?: "") +
                                when (actionPlayer.state) {
                                    ActionPlayerState.PAUSED ->
                                        "（已暂停）"
                                    ActionPlayerState.INTERRUPTED ->
                                        "（已打断，位置保留）"
                                    ActionPlayerState
                                        .AWAITING_ANSWER ->
                                        "（等你回答）"
                                    else -> ""
                                },
                            style = MaterialTheme.typography
                                .labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        LinearProgressIndicator(
                            progress = { actionPlayer.progress() },
                            modifier = Modifier.weight(1f),
                        )
                    }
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
                    if (actionPlayer.isActive) {
                        OutlinedButton(
                            onClick = { skipNextAction() },
                            enabled = started && !busy,
                        ) {
                            Text("下一动作")
                        }
                    }
                    OutlinedButton(
                        onClick = { skipSegment() },
                        enabled = started &&
                            segmentIndex < plan.lastIndex && !busy,
                    ) {
                        Text("跳过本节")
                    }
                    TextButton(
                        onClick = {
                            showWhiteboard = !showWhiteboard
                        },
                    ) {
                        Text(if (showWhiteboard) "收起白板" else "白板")
                    }
                    if (cleanNote.isNotBlank()) {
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
                    Text(
                        "同学语音",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Switch(
                        checked = prefs.classmateVoiceEnabled,
                        onCheckedChange = { checked ->
                            viewModel.updatePrefs {
                                it.copy(
                                    classmateVoiceEnabled = checked,
                                )
                            }
                        },
                    )
                    Text(
                        text = when {
                            awaitingAnswer -> "轮到你回答"
                            segment?.phase ==
                                ClassroomPhase.INTERACTION ->
                                "互动环节"
                            segment?.phase == ClassroomPhase.QUIZ ->
                                "小测环节"
                            segment?.phase ==
                                ClassroomPhase.SUMMARY -> "总结环节"
                            askContext != null -> "指着问老师"
                            else -> "有问题随时举手或点选提问"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // Shrinks/ellipsizes on narrow screens so the
                        // three voice switches never overflow the row.
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Point-and-ask context chip.
                val pointedContext = askContext
                if (pointedContext != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement =
                            Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    MaterialTheme.colorScheme
                                        .primaryContainer,
                                )
                                .padding(
                                    horizontal = 12.dp,
                                    vertical = 6.dp,
                                ),
                        ) {
                            Text(
                                "指着$pointedContext 提问",
                                style = MaterialTheme.typography
                                    .labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme
                                    .onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (askContextElement != null &&
                            segment?.phase == ClassroomPhase.LECTURE
                        ) {
                            TextButton(
                                onClick = {
                                    val element = askContextElement
                                    askContext = null
                                    askContextElement = null
                                    if (element != null) {
                                        focusOverride = element
                                        val step = CoursePlayer
                                            .stepForElement(
                                                currentLectureSteps(),
                                                slideIndex,
                                                element,
                                            )
                                        if (step >= 0) {
                                            lectureStep = step
                                        }
                                        if (playing &&
                                            !actionPlayer.isActive
                                        ) {
                                            invalidate()
                                            speakLectureStep()
                                        }
                                    }
                                },
                            ) {
                                Text("讲到这里")
                            }
                        }
                        TextButton(
                            onClick = {
                                askContext = null
                                askContextElement = null
                                selectedBoardIndex = -1
                            },
                        ) {
                            Text("取消")
                        }
                    }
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
                                when {
                                    awaitingAnswer -> "说说你的理解…"
                                    askContext != null ->
                                        "指着这里问老师…"
                                    else -> "举手提问…"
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
