package com.plenara.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.plenara.app.agent.BackgroundTaskStatus
import com.plenara.app.agent.BackgroundTasks
import com.plenara.app.agent.BackupCrypto
import com.plenara.app.agent.Classmate
import com.plenara.app.agent.ClassActionParser
import com.plenara.app.agent.Classroom
import com.plenara.app.agent.ClassroomAnswer
import com.plenara.app.agent.ClassroomQuizOutcome
import com.plenara.app.agent.DeckData
import com.plenara.app.agent.DeckSnapshot
import com.plenara.app.agent.DeckUndoCodec
import com.plenara.app.agent.LessonSteering
import com.plenara.app.agent.LessonSteeringState
import com.plenara.app.agent.SteeringKind
import com.plenara.app.agent.UndoStack
import com.plenara.app.agent.PblMilestoneStatus
import com.plenara.app.agent.PblProject
import com.plenara.app.agent.PblProjects
import com.plenara.app.agent.PblTransition
import com.plenara.app.agent.QuizIdentity
import com.plenara.app.agent.QuizResult
import com.plenara.app.agent.QuizType
import com.plenara.app.agent.ShortAnswerGrade
import com.plenara.app.agent.SlideData
import com.plenara.app.agent.BlockParser
import com.plenara.app.agent.DataPolicy
import com.plenara.app.agent.DeepSeek
import com.plenara.app.agent.Fsrs
import com.plenara.app.agent.Goals
import com.plenara.app.agent.Growth
import com.plenara.app.agent.GrowthStats
import com.plenara.app.agent.JsSandbox
import com.plenara.app.agent.LearningTools
import com.plenara.app.agent.MemoryParser
import com.plenara.app.agent.QuizData
import com.plenara.app.agent.SourceRetrieval
import com.plenara.app.agent.StorageCategory
import com.plenara.app.agent.StorageScanner
import com.plenara.app.agent.CustomTools
import com.plenara.app.agent.FileIngest
// FEED v0.18 imports （动态页）.
import com.plenara.app.agent.FeedCardDraft
import com.plenara.app.agent.FeedCards
import com.plenara.app.agent.FeedContext
import com.plenara.app.agent.FeedFallbackInput
import com.plenara.app.agent.FeedPeriodic
import com.plenara.app.agent.FeedTasteSignal
import com.plenara.app.agent.ReminderScheduler
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.DeckEntity
import com.plenara.app.data.DeckStatus
import com.plenara.app.data.ModelSlot
import com.plenara.app.data.ConceptEvidenceEntity
import com.plenara.app.data.FeedCardEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.GoalEntity
import com.plenara.app.data.GoalTaskEntity
import com.plenara.app.data.GrowthEntity
import com.plenara.app.data.AppLockGate
import com.plenara.app.data.KeystoreCrypto
import com.plenara.app.data.LongMemoryEntity
import com.plenara.app.data.ReminderEntity
import com.plenara.app.data.SourceEmbeddingEntity
import com.plenara.app.data.MessageEntity
import com.plenara.app.data.PlanStateEntity
import com.plenara.app.data.PinLock
import com.plenara.app.data.PlenaraDatabase
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.ProviderSettings
import com.plenara.app.data.QuizAttemptEntity
import com.plenara.app.data.SessionEntity
import com.plenara.app.data.SettingsStore
import com.plenara.app.data.SourceEntity
import com.plenara.app.data.TutorProfile
import com.plenara.app.data.UsageRow
import com.plenara.app.data.WrongAnswerEntity
import com.plenara.app.data.appPreferencesFromJson
import com.plenara.app.data.matchThinkingRule
import com.plenara.app.data.modelList
import com.plenara.app.data.normalizeBaseUrl
import com.plenara.app.data.providerProfileFromConfigJson
import com.plenara.app.data.toConfigJson
import com.plenara.app.data.toJson
import com.plenara.app.net.BalanceInfo
import com.plenara.app.net.ChatClient
import com.plenara.app.net.ChatException
import com.plenara.app.net.ChatTurn
import com.plenara.app.net.EmbeddingClient
import com.plenara.app.net.VectorMath
import com.plenara.app.widget.WidgetData
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import com.plenara.app.net.CompletionResult
import com.plenara.app.net.ModelParams
import com.plenara.app.net.RequestOptions
import com.plenara.app.net.ToolCallData
import com.plenara.app.net.UsageInfo
import com.plenara.app.net.WebDavClient
import com.plenara.app.net.WebFetcher
import com.plenara.app.net.SearchClient
import com.plenara.app.net.TtsModelConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import org.json.JSONArray
import org.json.JSONObject

/** DeepSeek balance query state shown in 我的. */
data class BalanceState(
    val loading: Boolean = false,
    val info: BalanceInfo? = null,
    val error: String? = null,
    val queriedAt: Long = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
/** One executed tool call, shown in the expandable timeline UI. */
data class ToolTimelineItem(
    val name: String,
    val label: String,
    val argsSummary: String = "",
    val resultSummary: String = "",
    val ok: Boolean = true,
    val durationMs: Long = 0,
)

/** v0.10.0: structured question from ask_user tool awaiting UI answer. */
data class AskRequest(
    val question: String,
    val options: List<String>,
    val deferred: CompletableDeferred<String>,
)

/** v0.10.0: one step of the model's own task plan (update_plan). */
data class AgentPlanStep(val title: String, val status: String)

/** Last request composition snapshot for the context inspector. */
data class ContextSnapshot(
    val text: String,
    val capturedAt: Long,
)

/** v0.11.1: one local (SAF) or remote backup, shown in backup history. */
data class BackupRecord(
    val uri: String,
    val name: String,
    val createdAt: Long,
    val sizeBytes: Long,
    val encrypted: Boolean,
    val remote: Boolean = false,
)

/** v0.11.1: storage page state (file categories + live row counts). */
data class StorageUiState(
    val categories: List<StorageCategory> = emptyList(),
    val liveSessions: Int = 0,
    val messages: Int = 0,
    val liveSources: Int = 0,
    val liveCards: Int = 0,
    val liveWrong: Int = 0,
    val concepts: Int = 0,
    val trashCount: Int = 0,
    val loading: Boolean = false,
)

/** One section of a whole-lesson outline draft (v0.12). */
data class LessonOutlineSection(
    val title: String,
    val goal: String = "",
)

/** Outline-first whole-lesson draft awaiting learner confirmation. */
data class LessonOutlineDraft(
    val topic: String,
    val minutes: Int,
    val depthLabel: String,
    val sections: List<LessonOutlineSection>,
    val loading: Boolean = false,
    val error: String? = null,
)

/** v0.17: per-deck undo/redo availability for the deck library. */
data class DeckUndoUiState(
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoLabel: String? = null,
    val redoLabel: String? = null,
)

/**
 * v0.17: mid-generation steering shown in the generation progress
 * area. [active] while sections are being generated;
 * [resumableDeckId] set after cancel/failure so the learner can
 * continue the remaining sections with steering intact;
 * [followUp] when steering arrived too late to apply and became a
 * follow-up suggestion instead.
 */
data class LessonSteeringUiState(
    val topic: String,
    val active: Boolean = false,
    /** Section being generated (0-based); == totalSections in final phase. */
    val sectionIndex: Int = 0,
    val totalSections: Int = 0,
    /** Formatted instruction labels, e.g. 更简单（第 3 节起生效）. */
    val instructionLabels: List<String> = emptyList(),
    val skipPending: Boolean = false,
    val followUp: String? = null,
    val deckId: Long = 0L,
    val resumableDeckId: Long? = null,
    val remainingSections: Int = 0,
)


/**
 * Composer drafts keyed by session (v0.19 draft-to-ViewModel).
 * Key [NEW_SESSION_KEY] is the uncreated/new session, so its draft
 * survives rotation and (via SharedPreferences in the ViewModel)
 * process death exactly like a real session's DB-backed draft.
 *
 * Pure logic, no Android deps, so the race rules are unit-testable:
 * - [seed] (DB/prefs restore) only fills ABSENT keys and never
 *   overwrites a key edited this process — a stale sessions
 *   emission landing after typing cannot clobber the newer text
 *   (the old restore race: switch A->B->A inside the debounce
 *   window restored A's stale DB draft over the last keystrokes).
 * - [update] is synchronous and per-key: typing in one session
 *   can never bleed into another, whatever the UI switch timing.
 * - [claimNewSession] moves the new-session draft into a just
 *   created session only when that session has no draft of its
 *   own; otherwise both drafts stay separate.
 * All methods are synchronized; callers may hit it from the main
 * thread (typing) and IO/Default (import/clear) alike.
 */
internal class ComposerDraftStore {
    private val drafts = mutableMapOf<Long, String>()
    private val edited = mutableSetOf<Long>()

    fun key(sessionId: Long?): Long = sessionId ?: NEW_SESSION_KEY

    /** Draft for [sessionId], or null when not known/loaded yet. */
    @Synchronized
    fun get(sessionId: Long?): String? = drafts[key(sessionId)]

    /** Restore path: fills only absent, unedited keys. */
    @Synchronized
    fun seed(sessionId: Long?, text: String): Boolean {
        val k = key(sessionId)
        if (k in drafts || k in edited) return false
        drafts[k] = text
        return true
    }

    @Synchronized
    fun seedAll(bySessionId: Map<Long, String>) {
        bySessionId.forEach { (id, text) -> seed(id, text) }
    }

    /** Typing path. Returns true when the text actually changed. */
    @Synchronized
    fun update(sessionId: Long?, text: String): Boolean {
        val k = key(sessionId)
        edited += k
        if (drafts[k] == text) return false
        drafts[k] = text
        return true
    }

    @Synchronized
    fun clear(sessionId: Long?) {
        val k = key(sessionId)
        drafts[k] = ""
        edited += k
    }

    /**
     * Clears only when the stored draft is still [expected]
     * (trim-insensitive): a programmatic send (follow-up chip,
     * goal card) must not erase an unrelated composer draft, and
     * text typed after tapping send must not be wiped by the
     * send coroutine landing later.
     */
    @Synchronized
    fun clearIfMatches(sessionId: Long?, expected: String): Boolean {
        val k = key(sessionId)
        val current = drafts[k] ?: return false
        if (current.trim() != expected.trim()) return false
        drafts[k] = ""
        edited += k
        return true
    }

    /**
     * The new session just became real session [sessionId] (send
     * created it): text typed after tapping send belongs to it.
     * Moves the new-session draft over only when the created
     * session has no non-blank draft; returns the draft the
     * composer should now show for [sessionId].
     */
    @Synchronized
    fun claimNewSession(sessionId: Long): String {
        val newDraft = drafts[NEW_SESSION_KEY].orEmpty()
        val sessionDraft = drafts[sessionId]
        return when {
            newDraft.isBlank() -> {
                drafts[NEW_SESSION_KEY] = ""
                sessionDraft.orEmpty()
            }
            sessionDraft.isNullOrBlank() -> {
                drafts[sessionId] = newDraft
                edited += sessionId
                drafts[NEW_SESSION_KEY] = ""
                edited += NEW_SESSION_KEY
                newDraft
            }
            else -> sessionDraft
        }
    }

    /** Drops every draft (import / clear-all replace all data). */
    @Synchronized
    fun reset() {
        drafts.clear()
        edited.clear()
    }

    @Synchronized
    fun snapshot(): Map<Long, String> = drafts.toMap()

    companion object {
        /** Draft key of the uncreated/new session. */
        const val NEW_SESSION_KEY = -1L
    }
}

class PlenaraViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = PlenaraDatabase.get(application).dao()
    private val settingsStore = SettingsStore(application)
    private val chatClient = ChatClient()
    private val searchClient = SearchClient()

    // v0.10.1 zero-latency: optimistic prefs overlay. A tap updates
    // the UI in the same frame; DataStore writes are coalesced
    // (sliders fire dozens of transforms per drag) and flushed in
    // order shortly after.
    //
    // v0.18 fix: the overlay is always the queued transforms folded
    // over the LATEST stored value, recomputed on every stored
    // emission. The old overlay was transform(prefs.value) captured
    // at tap time: an updatePrefs landing before the first DataStore
    // emission (cold start, feed auto-generate finishing early)
    // folded over the default AppPreferences and masked every real
    // stored field (profiles, keys, passwords) until the overlay
    // timed out, and repeated taps kept re-folding the stale base.
    // Now a pre-load transform simply queues and applies on top of
    // the stored value the moment it arrives; it can never hide it.
    private val optimisticPrefs = MutableStateFlow<AppPreferences?>(null)
    private val pendingPrefTransforms =
        mutableListOf<(AppPreferences) -> AppPreferences>()
    // Transforms already written to the store but held in the
    // overlay until the stored flow catches up (short timeout, so
    // direct store writes like saveConfig are never masked long).
    // All updatePrefs transforms are idempotent copy-style updates,
    // so folding them over the caught-up stored value is a no-op.
    private val flushedPrefTransforms =
        mutableListOf<(AppPreferences) -> AppPreferences>()
    private var prefFlushJob: Job? = null

    /** Latest stored prefs; null until the first DataStore emission. */
    private val storedPrefs: StateFlow<AppPreferences?> =
        settingsStore.prefs.stateIn(
            viewModelScope, SharingStarted.Eagerly, null,
        )

    val prefs: StateFlow<AppPreferences> = combine(
        storedPrefs, optimisticPrefs,
    ) { stored, optimistic ->
        optimistic ?: stored ?: AppPreferences()
    }.stateIn(
        viewModelScope, SharingStarted.Eagerly, AppPreferences(),
    )

    /** Re-folds queued transforms over the latest stored value. */
    private fun recomputeOptimisticPrefs() {
        val stored = storedPrefs.value
        optimisticPrefs.value = if (stored == null) {
            null
        } else {
            val transforms = synchronized(pendingPrefTransforms) {
                flushedPrefTransforms.toList() +
                    pendingPrefTransforms.toList()
            }
            if (transforms.isEmpty()) {
                null
            } else {
                transforms.fold(stored) { acc, t -> t(acc) }
            }
        }
    }

    /** Active provider profile as connection settings (key decrypted in memory). */
    val settings: StateFlow<ProviderSettings> = prefs.map { p ->
        val profile = p.activeProfile()
        if (profile == null) {
            ProviderSettings(apiKey = "")
        } else {
            ProviderSettings(
                baseUrl = profile.baseUrl,
                model = profile.modelList().firstOrNull() ?: profile.model,
                apiKey = decryptKey(profile.encryptedKey).ifBlank {
                    if (profile.advanced.keyPoolEnabled) {
                        profile.keyPool.firstOrNull()
                            ?.let { decryptKey(it.encryptedKey) } ?: ""
                    } else {
                        ""
                    }
                },
            )
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ProviderSettings(apiKey = ""))

    /**
     * Model-TTS config assembled from the tts* preferences plus the
     * TTS-slot profile's key (the slot falls back to the active
     * profile when unset, so this is the active key by default).
     * The key is decrypted in memory only, exactly like [settings];
     * it is never logged or persisted. A blank ttsBaseUrl follows
     * the profile's base URL. Null while prefs have not loaded.
     */
    val ttsModelConfig: StateFlow<TtsModelConfig?> =
        prefs.map<AppPreferences, TtsModelConfig?> { p ->
            val profile = p.profileForSlot(ModelSlot.TTS)
            TtsModelConfig(
                ttsMode = p.ttsMode,
                ttsBaseUrl = p.ttsBaseUrl.ifBlank { profile?.baseUrl.orEmpty() },
                ttsModel = p.ttsModel,
                ttsVoice = p.ttsVoice,
                ttsCustomVoiceId = p.ttsCustomVoiceId,
                apiKey = profile?.let { prof ->
                    decryptKey(prof.encryptedKey).ifBlank {
                        if (prof.advanced.keyPoolEnabled) {
                            prof.keyPool.firstOrNull()
                                ?.let { decryptKey(it.encryptedKey) } ?: ""
                        } else {
                            ""
                        }
                    }
                } ?: "",
            )
        }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val sessions: StateFlow<List<SessionEntity>> = dao.observeSessions().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )
    val concepts: StateFlow<List<ConceptEntity>> = dao.observeConcepts().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )
    val flashcards: StateFlow<List<FlashcardEntity>> = dao.observeFlashcards().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
    )
    val messageTimestamps: StateFlow<List<Long>> = dao.observeMessageTimestamps().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
    )
    val sources: StateFlow<List<SourceEntity>> = dao.observeSources().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )
    val wrongAnswers: StateFlow<List<WrongAnswerEntity>> = dao.observeWrongAnswers().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )
    val goals: StateFlow<List<GoalEntity>> = dao.observeGoals().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )
    val goalTasks: StateFlow<List<GoalTaskEntity>> = dao.observeGoalTasks().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
    )
    val growth: StateFlow<GrowthEntity> = dao.observeGrowth()
        .map { it ?: GrowthEntity() }
        .stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), GrowthEntity(),
        )

    /** v5: per-reply token usage for 今日 / 我的 stats. */
    val usageRows: StateFlow<List<UsageRow>> = dao.observeUsageRows().stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
    )

    private val _currentSessionId = MutableStateFlow<Long?>(null)
    val currentSessionId: StateFlow<Long?> = _currentSessionId.asStateFlow()

    val messages: StateFlow<List<MessageEntity>> = _currentSessionId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else dao.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val planStates: StateFlow<Map<Long, Set<Int>>> = dao.observePlanStates()
        .map { list ->
            list.associate { state ->
                state.messageId to runCatching {
                    val array = JSONArray(state.checkedJson)
                    (0 until array.length()).map { array.optInt(it) }.toSet()
                }.getOrDefault(emptySet())
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    // Keyed by message for the legacy bubble restore, which can only
    // describe the first question: with composite-PK rows (DB v11)
    // the lowest questionIndex wins, never an arbitrary sibling.
    val quizAttempts: StateFlow<Map<Long, QuizAttemptEntity>> = dao.observeQuizAttempts()
        .map { list ->
            list.groupBy { it.messageId }
                .mapValues { (_, rows) ->
                    rows.minByOrNull { it.questionIndex } ?: rows.first()
                }
        }
        .stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap(),
        )

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    /** v5: live chain-of-thought of the in-flight reply (DeepSeek). */
    private val _streamingReasoning = MutableStateFlow("")
    val streamingReasoning: StateFlow<String> = _streamingReasoning.asStateFlow()

    /** v5: model actually answering the in-flight round (routing label). */
    private val _streamingModelName = MutableStateFlow<String?>(null)
    val streamingModelName: StateFlow<String?> = _streamingModelName.asStateFlow()

    /** v5: when the in-flight reply started (reasoning elapsed timer). */
    private val _streamingStartedAt = MutableStateFlow(0L)
    val streamingStartedAt: StateFlow<Long> = _streamingStartedAt.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    /** Name/color of the tutor currently speaking in a roundtable. */
    private val _streamingSpeakerName = MutableStateFlow<String?>(null)
    val streamingSpeakerName: StateFlow<String?> = _streamingSpeakerName.asStateFlow()
    private val _streamingSpeakerColor = MutableStateFlow(0L)
    val streamingSpeakerColor: StateFlow<Long> = _streamingSpeakerColor.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _selectedMode = MutableStateFlow("free")
    val selectedMode: StateFlow<String> = _selectedMode.asStateFlow()

    private val _selectedDepth = MutableStateFlow(2)
    val selectedDepth: StateFlow<Int> = _selectedDepth.asStateFlow()

    private val _selectedRoundtable = MutableStateFlow(false)
    val selectedRoundtable: StateFlow<Boolean> = _selectedRoundtable.asStateFlow()

    private val _selectedSourceIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedSourceIds: StateFlow<Set<Long>> = _selectedSourceIds.asStateFlow()

    private val _webSearchOn = MutableStateFlow(false)
    val webSearchOn: StateFlow<Boolean> = _webSearchOn.asStateFlow()

    private val _modelList = MutableStateFlow<List<String>>(emptyList())
    val modelList: StateFlow<List<String>> = _modelList.asStateFlow()

    private val _connectionState = MutableStateFlow<String?>(null)
    val connectionState: StateFlow<String?> = _connectionState.asStateFlow()

    /** v5: DeepSeek balance query state for 我的. */
    private val _balanceState = MutableStateFlow<BalanceState?>(null)
    val balanceState: StateFlow<BalanceState?> = _balanceState.asStateFlow()

    /** v0.6: requests waiting in the client queue (queueEnabled configs). */
    val queueWaiting: StateFlow<Int> = chatClient.queueWaiting

    /** v0.6: labels of tool calls made by the in-flight reply. */
    private val _streamingToolNames = MutableStateFlow<List<String>>(emptyList())
    val streamingToolNames: StateFlow<List<String>> =
        _streamingToolNames.asStateFlow()

    /** v0.8.0: live tool timeline of the in-flight reply. */
    private val _toolTimeline =
        MutableStateFlow<List<ToolTimelineItem>>(emptyList())
    val toolTimeline: StateFlow<List<ToolTimelineItem>> =
        _toolTimeline.asStateFlow()

    /** v0.8.0: last request composition for 本轮上下文 inspector. */
    private val _contextSnapshot = MutableStateFlow<ContextSnapshot?>(null)
    val contextSnapshot: StateFlow<ContextSnapshot?> =
        _contextSnapshot.asStateFlow()

    /** v0.8.0: answer verification pass in progress. */
    private val _reviewing = MutableStateFlow(false)
    val reviewing: StateFlow<Boolean> = _reviewing.asStateFlow()

    /** v0.10.0: pending ask_user question card. */
    private val _askRequest = MutableStateFlow<AskRequest?>(null)
    val askRequest: StateFlow<AskRequest?> = _askRequest.asStateFlow()

    /** v0.10.0: model's own task plan progress (update_plan). */
    private val _agentPlan = MutableStateFlow<List<AgentPlanStep>>(emptyList())
    val agentPlan: StateFlow<List<AgentPlanStep>> = _agentPlan.asStateFlow()

    /** v0.10.0: file import progress text, null when idle. */
    private val _importProgress = MutableStateFlow<String?>(null)
    val importProgress: StateFlow<String?> = _importProgress.asStateFlow()

    /** v0.10.0: cross-session long-term memory entries. */
    val longMemory: StateFlow<List<LongMemoryEntity>> =
        dao.observeLongMemory().stateIn(
            viewModelScope, SharingStarted.Eagerly, emptyList(),
        )

    val reminders: StateFlow<List<ReminderEntity>> =
        dao.observeReminders().stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
        )

    // ---- v0.11.1: trash / backup / WebDAV / storage / app lock ----

    val trashSessions: StateFlow<List<SessionEntity>> =
        dao.observeTrashSessions().stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
        )
    val trashSources: StateFlow<List<SourceEntity>> =
        dao.observeTrashSources().stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
        )
    val trashWrong: StateFlow<List<WrongAnswerEntity>> =
        dao.observeTrashWrong().stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
        )
    val trashCards: StateFlow<List<FlashcardEntity>> =
        dao.observeTrashCards().stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
        )

    // ---- v0.12: decks / PBL / lesson outline / background tasks ----

    val decks: StateFlow<List<DeckEntity>> =
        dao.observeDecks().stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
        )
    val trashDecks: StateFlow<List<DeckEntity>> =
        dao.observeTrashDecks().stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
        )

    /** PBL projects, persisted as prefs JSON (PblProjects.listToJson). */
    val pblProjects: StateFlow<List<PblProject>> = prefs
        .map { PblProjects.listFromJson(it.pblProjectsJson) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _lessonOutline = MutableStateFlow<LessonOutlineDraft?>(null)
    val lessonOutline: StateFlow<LessonOutlineDraft?> =
        _lessonOutline.asStateFlow()

    private val _deckBusyPage = MutableStateFlow<Pair<Long, Int>?>(null)
    val deckBusyPage: StateFlow<Pair<Long, Int>?> = _deckBusyPage.asStateFlow()

    // v0.17: deck edit undo/redo. History lives in SharedPreferences
    // keyed by deck id (no DB schema change); stacks are loaded
    // lazily/preloaded and every deck mutation is serialized through
    // deckEditMutex so rapid taps cannot interleave snapshots.
    private val _deckUndoStates =
        MutableStateFlow<Map<Long, DeckUndoUiState>>(emptyMap())
    val deckUndoStates: StateFlow<Map<Long, DeckUndoUiState>> =
        _deckUndoStates.asStateFlow()
    private val deckUndoStacks =
        mutableMapOf<Long, UndoStack<DeckSnapshot>>()
    private val deckUndoLoaded = mutableSetOf<Long>()
    private val deckEditMutex = Mutex()

    // v0.17: mid-generation steering for the whole-lesson loop.
    // Written from the UI thread (submit) and read by the generation
    // coroutine (main dispatcher), so plain volatile state is enough.
    @Volatile
    private var lessonSteeringState = LessonSteeringState()
    private val _lessonSteering =
        MutableStateFlow<LessonSteeringUiState?>(null)
    val lessonSteering: StateFlow<LessonSteeringUiState?> =
        _lessonSteering.asStateFlow()

    private val _pblRunningMilestoneId = MutableStateFlow<String?>(null)
    val pblRunningMilestoneId: StateFlow<String?> =
        _pblRunningMilestoneId.asStateFlow()

    /** Background-task states (foreground-service backed, v0.12). */
    val backgroundTasks = BackgroundTasks.states

    /** Jobs cancellable via BackgroundTasks state changes / UI. */
    private val backgroundJobs = mutableMapOf<String, Job>()

    /** Past backups, newest first, parsed from prefs.backupHistoryJson. */
    val backupHistory: StateFlow<List<BackupRecord>> = prefs
        .map { parseBackupHistory(it.backupHistoryJson) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** True when a backup password is stored (Keystore-encrypted). */
    val backupPasswordSet: StateFlow<Boolean> = prefs
        .map { it.backupEncryptedPassword.isNotBlank() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _dataBusy = MutableStateFlow(false)
    val dataBusy: StateFlow<Boolean> = _dataBusy.asStateFlow()

    private val _dataStatus = MutableStateFlow<String?>(null)
    val dataStatus: StateFlow<String?> = _dataStatus.asStateFlow()

    private val _storageState = MutableStateFlow(StorageUiState())
    val storageState: StateFlow<StorageUiState> = _storageState.asStateFlow()

    private val _webdavBusy = MutableStateFlow(false)
    val webdavBusy: StateFlow<Boolean> = _webdavBusy.asStateFlow()

    private val _webdavStatus = MutableStateFlow<String?>(null)
    val webdavStatus: StateFlow<String?> = _webdavStatus.asStateFlow()

    /** Remote mtime awaiting overwrite confirmation; 0 = no conflict. */
    private val _webdavConflictAt = MutableStateFlow(0L)
    val webdavConflictAt: StateFlow<Long> = _webdavConflictAt.asStateFlow()

    private val _appLocked = MutableStateFlow(false)
    val appLocked: StateFlow<Boolean> = _appLocked.asStateFlow()

    /**
     * False until the first stored prefs decide the initial lock
     * state; UI gates its first frame on this to avoid showing
     * unlocked content before a locked install is known.
     */
    private val _appLockReady = MutableStateFlow(false)
    val appLockReady: StateFlow<Boolean> = _appLockReady.asStateFlow()

    /** Serializes backup / restore / clear-all against each other. */
    private val dataMutex = Mutex()

    // v0.19 composer drafts live in the ViewModel (rotation-proof),
    // keyed by session incl. the uncreated/new session. Existing
    // sessions persist debounced to SessionEntity.draft; the new
    // session has no row yet, so its draft persists debounced to
    // SharedPreferences (process-kill safe). The UI keeps a local
    // text state as the typing source (keyboard red line) and only
    // mirrors keystrokes here; nothing feeds back into the field.
    private val composerDrafts = ComposerDraftStore().apply {
        // Synchronous read: the composer must show the restored
        // new-session draft on its very first frame after process
        // death, not pop it in a frame later.
        runCatching {
            getApplication<Application>()
                .getSharedPreferences(
                    COMPOSER_DRAFT_PREFS, Context.MODE_PRIVATE,
                )
                .getString(NEW_SESSION_DRAFT_KEY, null)
        }.getOrNull()?.let { seed(null, it) }
    }
    /** One debounce job per draft key; keys never share a job. */
    private val draftPersistJobs = mutableMapOf<Long, Job>()
    private var backgroundedAt: Long = 0L
    private var pendingWebdavRestoreName: String? = null

    init {
        // Keep the optimistic overlay rebased on the latest stored
        // prefs (see recomputeOptimisticPrefs).
        viewModelScope.launch {
            storedPrefs.collect { recomputeOptimisticPrefs() }
        }
        // Seed composer drafts from stored session rows. seed()
        // never overwrites an edited key, so late/stale emissions
        // cannot clobber typing (restore race).
        viewModelScope.launch {
            sessions.collect { list ->
                composerDrafts.seedAll(
                    list.associate { it.id to it.draft },
                )
            }
        }
        // Re-arm one-time reminders (boot / process death recovery).
        viewModelScope.launch {
            runCatching {
                dao.futureReminders(System.currentTimeMillis())
                    .forEach { reminder ->
                        ReminderScheduler.schedule(
                            getApplication(), reminder.id,
                            reminder.title, reminder.triggerAt,
                        )
                    }
            }
        }
        // Keep the home-screen widget fresh (due count + streak).
        viewModelScope.launch {
            var lastDue = -1
            var lastStreak = -1
            while (true) {
                val now = System.currentTimeMillis()
                val due = runCatching {
                    dao.allCardsOnce().count { it.nextReviewAt <= now } +
                        dao.allConceptsOnce().count { it.nextReviewAt in 1..now }
                }.getOrDefault(0)
                val streak = runCatching {
                    dao.growthOnce()?.streakDays ?: 0
                }.getOrDefault(0)
                if (due != lastDue || streak != lastStreak) {
                    lastDue = due
                    lastStreak = streak
                    runCatching {
                        WidgetData.update(getApplication(), due, streak)
                    }
                }
                delay(60_000)
            }
        }
        // v0.11.1: initial app-lock decision, startup maintenance and
        // due auto backup. Prefs are async, so the lock state is only
        // decided after the first stored value (appLockReady gates UI).
        viewModelScope.launch {
            val first = runCatching { settingsStore.currentPrefs() }
                .getOrNull()
            if (first != null && first.appLockEnabled &&
                first.appLockPinHash.isNotBlank()
            ) {
                _appLocked.value = true
            }
            _appLockReady.value = true
            if (first == null) return@launch
            // v0.19: (re)arm periodic feed generation from the real
            // stored prefs (no-op/cancel inside when disabled).
            runCatching {
                FeedPeriodic.schedule(getApplication<Application>(), first)
            }
            val summary = runCatching {
                DataPolicy.runStartupMaintenance(
                    getApplication(), dao, settingsStore.currentPrefs(),
                )
            }.getOrDefault("")
            val backupMessage = runCatching { maybeAutoBackup() }
                .getOrNull()
            val messages = listOf(summary, backupMessage.orEmpty())
                .filter { it.isNotBlank() }
            if (messages.isNotEmpty()) {
                _notice.value = messages.joinToString("；")
            }
        }
    }

    /**
     * v0.7.0 PERF: streaming UI batching. Token/reasoning deltas arrive on a
     * background thread per fragment; publishing every fragment recomposes
     * the bubble (and re-parses Markdown) far faster than the display can
     * show. Deltas accumulate in full here and are published to the
     * StateFlows at most once per [STREAM_PUBLISH_INTERVAL_MS]; the first
     * fragment of a reply publishes immediately. [flushNow] is called on
     * round/tool boundaries, completion, error and stop, and
     * [snapshot] always returns the complete accumulated text, so no tail
     * is ever lost to conflation.
     */
    private inner class StreamBatcher {
        private val lock = Any()
        private val text = StringBuilder()
        private val reasoning = StringBuilder()
        private var lastPublishNanos = 0L
        private var flushJob: Job? = null
        private var generation = 0

        fun appendText(delta: String) {
            synchronized(lock) {
                text.append(delta)
                maybePublishLocked()
            }
        }

        fun appendReasoning(delta: String) {
            synchronized(lock) {
                reasoning.append(delta)
                maybePublishLocked()
            }
        }

        /** Publishes the complete accumulated text/reasoning immediately. */
        fun flushNow() {
            synchronized(lock) {
                flushJob?.cancel()
                flushJob = null
                publishLocked(System.nanoTime())
            }
        }

        /** Clears both streams and publishes the empty state immediately. */
        fun reset() {
            synchronized(lock) {
                generation++
                flushJob?.cancel()
                flushJob = null
                text.setLength(0)
                reasoning.setLength(0)
                lastPublishNanos = 0L
                _streamingText.value = ""
                _streamingReasoning.value = ""
            }
        }

        /** Replaces the text stream (placeholder / final / clear) at once. */
        fun setText(value: String) {
            synchronized(lock) {
                generation++
                flushJob?.cancel()
                flushJob = null
                text.setLength(0)
                text.append(value)
                lastPublishNanos = System.nanoTime()
                _streamingText.value = value
                _streamingReasoning.value = reasoning.toString()
            }
        }

        /** Complete accumulated (text, reasoning), published or not. */
        fun snapshot(): Pair<String, String> = synchronized(lock) {
            text.toString() to reasoning.toString()
        }

        private fun maybePublishLocked() {
            val now = System.nanoTime()
            val elapsedMs = (now - lastPublishNanos) / 1_000_000L
            if (lastPublishNanos == 0L ||
                elapsedMs >= STREAM_PUBLISH_INTERVAL_MS
            ) {
                publishLocked(now)
            } else if (flushJob?.isActive != true) {
                val scheduledGeneration = generation
                val waitMs = STREAM_PUBLISH_INTERVAL_MS - elapsedMs
                flushJob = viewModelScope.launch {
                    delay(waitMs)
                    synchronized(lock) {
                        if (scheduledGeneration == generation) {
                            flushJob = null
                            publishLocked(System.nanoTime())
                        }
                    }
                }
            }
        }

        private fun publishLocked(nowNanos: Long) {
            lastPublishNanos = nowNanos
            _streamingText.value = text.toString()
            _streamingReasoning.value = reasoning.toString()
        }
    }

    private val streamBatcher = StreamBatcher()

    /** v0.6: a conversation summary is being generated. */
    private val _summarizing = MutableStateFlow(false)
    val summarizing: StateFlow<Boolean> = _summarizing.asStateFlow()

    /**
     * v0.6: config chosen for the next/current session;
     * null = 跟随默认 (the active profile).
     */
    private val _selectedConfigId = MutableStateFlow<String?>(null)
    val selectedConfigId: StateFlow<String?> = _selectedConfigId.asStateFlow()

    fun setSelectedConfigId(id: String?) {
        _selectedConfigId.value = id
    }

    /** Binds the current session (and future new ones) to a config. */
    fun setSessionConfig(configId: String?) {
        _selectedConfigId.value = configId
        _currentSessionId.value?.let { id ->
            viewModelScope.launch { dao.setSessionConfig(id, configId) }
        }
    }

    /** Rotate-mode start offsets, advanced once per generation round. */
    private var rotateCounter = 0
    private var keyRotateCounter = 0

    /**
     * Current round's user text, read by smart routing as a difficulty
     * signal. Set at generation start, cleared when it ends so one-shot
     * calls outside a round (OCR, repair) never inherit a stale signal.
     */
    @Volatile private var routingUserText: String = ""

    /** Configs whose provider rejected native tools this process run. */
    private val toolFallbackConfigs = mutableSetOf<String>()

    private var generationJob: Job? = null
    @Volatile private var generationStarting = false
    @Volatile private var stopRequested = false

    fun dismissError() { _error.value = null }
    fun dismissNotice() { _notice.value = null }

    /** Global snackbar message from UI error paths (never silent). */
    fun notify(message: String) { _notice.value = message }

    /** True from send tap until generation fully ends. */
    fun isGenerationBusy(): Boolean = _isStreaming.value || generationStarting

    /** Synchronous configured check so UI can keep the draft. */
    fun modelConfigured(): Boolean {
        val prefs = prefs.value
        val sessionId = _currentSessionId.value
        val bound = sessions.value.firstOrNull { it.id == sessionId }?.configId
        val config = bound?.takeIf { it.isNotBlank() }
            ?.let { id -> prefs.profiles.firstOrNull { it.id == id } }
            ?: _selectedConfigId.value?.let { id ->
                prefs.profiles.firstOrNull { it.id == id }
            } ?: prefs.activeProfile()
        return configIsConfigured(config)
    }

    // ---------- Sessions ----------

    fun newSession() {
        if (isGenerationBusy()) {
            _notice.value = "正在生成中，先停止或等回复完成再切换会话"
            return
        }
        _currentSessionId.value = null
        _error.value = null
    }

    fun openSession(sessionId: Long) {
        if (isGenerationBusy()) {
            _notice.value = "正在生成中，先停止或等回复完成再切换会话"
            return
        }
        _currentSessionId.value = sessionId
        _error.value = null
        sessions.value.firstOrNull { it.id == sessionId }?.let { session ->
            _selectedMode.value = session.mode
            _selectedDepth.value = session.depth
            _selectedRoundtable.value = session.roundtable
            _webSearchOn.value = session.webSearch
            _selectedSourceIds.value = parseIdSet(session.sourceIdsJson)
            _selectedConfigId.value = session.configId
        }
    }

    fun deleteSession(sessionId: Long) {
        if (isGenerationBusy() && _currentSessionId.value == sessionId) {
            _notice.value = "生成中不能删除当前会话，先停止生成"
            return
        }
        viewModelScope.launch {
            dao.softDeleteSession(sessionId, System.currentTimeMillis())
            if (_currentSessionId.value == sessionId) _currentSessionId.value = null
            _notice.value = "已移入回收站，可恢复"
        }
    }

    fun renameSession(sessionId: Long, title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { dao.renameSession(sessionId, trimmed.take(60)) }
    }

    fun togglePin(session: SessionEntity) {
        viewModelScope.launch { dao.setSessionPinned(session.id, !session.pinned) }
    }

    fun setMode(modeId: String) {
        _selectedMode.value = modeId
        _currentSessionId.value?.let { id ->
            viewModelScope.launch { dao.setSessionModeDepth(id, modeId, _selectedDepth.value) }
        }
    }

    fun setDepth(depth: Int) {
        _selectedDepth.value = depth.coerceIn(0, 4)
        _currentSessionId.value?.let { id ->
            viewModelScope.launch { dao.setSessionModeDepth(id, _selectedMode.value, _selectedDepth.value) }
        }
    }

    fun setRoundtable(enabled: Boolean) {
        _selectedRoundtable.value = enabled
        _currentSessionId.value?.let { id ->
            viewModelScope.launch { dao.setSessionRoundtable(id, enabled) }
        }
    }

    fun setWebSearchOn(enabled: Boolean) {
        _webSearchOn.value = enabled
        _currentSessionId.value?.let { id ->
            viewModelScope.launch { dao.setSessionWebSearch(id, enabled) }
        }
    }

    fun toggleSourceSelection(sourceId: Long) {
        val next = _selectedSourceIds.value.toMutableSet()
        if (!next.add(sourceId)) next.remove(sourceId)
        _selectedSourceIds.value = next
        _currentSessionId.value?.let { id ->
            viewModelScope.launch {
                dao.setSessionSources(id, JSONArray(next.sorted()).toString())
            }
        }
    }

    fun deleteMessage(message: MessageEntity) {
        viewModelScope.launch { dao.deleteMessage(message.id) }
    }

    /** Starts a fresh session about [conceptName] (knowledge map entry). */
    fun startConceptSession(conceptName: String) {
        if (isGenerationBusy()) {
            _notice.value = "正在生成中，先停止或等回复完成"
            return
        }
        _currentSessionId.value = null
        _error.value = null
        send("我想系统学习「$conceptName」。请先用一两个问题诊断我的基础，再带我一步步学透。")
    }

    private fun parseIdSet(json: String): Set<Long> = runCatching {
        val array = JSONArray(json)
        (0 until array.length()).map { array.optLong(it) }.toSet()
    }.getOrDefault(emptySet())

    // ---------- Generation (solo + roundtable) ----------

    fun send(
        text: String,
        imagePath: String? = null,
        attachmentPath: String? = null,
        attachmentKind: String? = null,
    ) {
        val trimmed = text.trim()
        if ((trimmed.isEmpty() && imagePath == null && attachmentPath == null) ||
            _isStreaming.value || generationStarting
        ) {
            return
        }
        generationStarting = true
        generationJob = viewModelScope.launch {
          try {
            val currentPrefs = settingsStore.currentPrefs()
            val existingSession = _currentSessionId.value
                ?.let { dao.sessionById(it) }
            // Bound config for an existing session; the selector choice
            // (or the default) for a brand-new one.
            val config = if (existingSession != null) {
                resolveConfig(currentPrefs, existingSession)
            } else {
                _selectedConfigId.value?.let { id ->
                    currentPrefs.profiles.firstOrNull { it.id == id }
                } ?: currentPrefs.activeProfile()
            }
            if (!configIsConfigured(config) || config == null) {
                _error.value = "还没有配置模型。去「我的」里添加模型配置并填入 API Key。"
                return@launch
            }
            _error.value = null
            val now = System.currentTimeMillis()
            val sessionId = existingSession?.id ?: dao.insertSession(
                SessionEntity(
                    title = trimmed.lineSequence().firstOrNull()?.take(24)
                        ?.ifBlank { "附件学习" } ?: "附件学习",
                    createdAt = now,
                    updatedAt = now,
                    mode = _selectedMode.value,
                    depth = _selectedDepth.value,
                    roundtable = _selectedRoundtable.value,
                    sourceIdsJson = JSONArray(_selectedSourceIds.value.sorted()).toString(),
                    webSearch = _webSearchOn.value,
                    configId = _selectedConfigId.value,
                    autoDeleteDays = currentPrefs.autoDeleteDefaultDays,
                ),
            ).also { _currentSessionId.value = it }

            dao.insertMessage(
                MessageEntity(
                    sessionId = sessionId,
                    role = "user",
                    content = trimmed,
                    createdAt = now,
                    imagePath = imagePath,
                    attachmentPath = attachmentPath,
                    attachmentKind = attachmentKind,
                ),
            )
            dao.touchSession(sessionId, now)
            // Sent successfully: the composer draft holding this
            // exact text is obsolete. clearIfMatches (not a blind
            // clear) so a programmatic send keeps an unrelated
            // draft and text typed after tapping send survives;
            // the new-session key is checked too, since the sent
            // text may have been drafted before the session existed.
            clearDraftIfMatches(sessionId, trimmed)
            if (existingSession == null) {
                clearDraftIfMatches(null, trimmed)
            }
            awardXp(2)

            runGeneration(sessionId, config, currentPrefs, trimmed, imagePath)
          } finally {
            generationStarting = false
          }
        }
    }

    fun stopGeneration() {
        stopRequested = true
        backgroundJobs["lesson-generate"]?.cancel()
        backgroundJobs["lesson-outline"]?.cancel()
        _askRequest.value?.deferred?.complete("（学习者停止了生成）")
        _askRequest.value = null
        streamBatcher.flushNow()
        // Per-request cancel: only this session's foreground
        // generation dies; background tasks (summary / diagnosis /
        // feed / slot one-shots) keep their own requestIds.
        _currentSessionId.value?.let { sessionId ->
            chatClient.cancel("session:$sessionId")
        }
        generationJob?.cancel()
    }

    fun regenerate() = regenerateInternal(forcePro = false)

    /** v5: re-answer the last turn with DeepSeek Pro + max thinking. */
    fun regenerateWithPro() = regenerateInternal(forcePro = true)

    /**
     * Retry after an error (429/503/balance...). Works whether the failed
     * round left a partial assistant message or none at all.
     */
    fun retryLast() = regenerateInternal(forcePro = false)

    private fun regenerateInternal(forcePro: Boolean) {
        if (_isStreaming.value || generationStarting) return
        generationStarting = true
        val sessionId = _currentSessionId.value
        if (sessionId == null) {
            generationStarting = false
            return
        }
        generationJob = viewModelScope.launch {
          try {
            val currentPrefs = settingsStore.currentPrefs()
            val session = dao.sessionById(sessionId)
            val config = resolveConfig(currentPrefs, session)
            if (!configIsConfigured(config) || config == null) {
                _error.value = "还没有配置模型。去「我的」里添加模型配置并填入 API Key。"
                return@launch
            }
            _error.value = null
            val history = dao.messagesOnce(sessionId)
            val lastAssistant = history.lastOrNull { it.role == "assistant" }
            val lastUser = history.lastOrNull { it.role == "user" }
            if (lastUser == null && lastAssistant == null) return@launch
            // Drop the previous answer (or partial) when it came after the
            // last user turn; a lone system notice is kept.
            var onlySpeakerId: String? = null
            if (lastAssistant != null &&
                (lastUser == null || lastAssistant.id > lastUser.id) &&
                lastAssistant.speakerName != "系统"
            ) {
                dao.deleteMessagesFrom(sessionId, lastAssistant.id)
                onlySpeakerId = lastAssistant.speakerId
            }
            runGeneration(
                sessionId, config, currentPrefs,
                lastUser?.content.orEmpty(), lastUser?.imagePath,
                onlySpeakerId = onlySpeakerId,
                forcePro = forcePro,
            )
          } finally {
            generationStarting = false
          }
        }
    }

    fun editAndResend(message: MessageEntity, newText: String) {
        if (isGenerationBusy() || newText.isBlank()) return
        // Never delete history for a send that will be rejected.
        if (!modelConfigured()) {
            _error.value = "还没有配置模型。去「我的」里添加模型配置并填入 API Key。"
            return
        }
        viewModelScope.launch {
            dao.deleteMessagesFrom(message.sessionId, message.id)
            _currentSessionId.value = message.sessionId
            send(
                newText, message.imagePath,
                message.attachmentPath, message.attachmentKind,
            )
        }
    }

    // ---------- Model-config resolution (v0.6) ----------

    /**
     * Effective config for a session: the session-bound config if it
     * still exists, else the active (default) profile.
     */
    private fun resolveConfig(
        currentPrefs: AppPreferences,
        session: SessionEntity?,
    ): ProviderProfile? {
        val boundId = session?.configId?.takeIf { it.isNotBlank() }
        return boundId?.let { id ->
            currentPrefs.profiles.firstOrNull { it.id == id }
        } ?: currentPrefs.activeProfile()
    }

    private fun decryptKey(encrypted: String): String =
        encrypted.takeIf { it.isNotBlank() }
            ?.let { KeystoreCrypto.decrypt(it) } ?: ""

    /** True when the config has a usable key (main key or key pool). */
    private fun configHasKey(config: ProviderProfile): Boolean =
        config.encryptedKey.isNotBlank() ||
            (config.advanced.keyPoolEnabled &&
                config.keyPool.any { it.encryptedKey.isNotBlank() })

    private fun configIsConfigured(config: ProviderProfile?): Boolean =
        config != null && config.baseUrl.isNotBlank() &&
            config.modelList().isNotEmpty() && configHasKey(config)

    /** One usable API key; [entryId] is set for key-pool entries. */
    private data class KeyChoice(val plain: String, val entryId: String?)

    /**
     * Keys to try for one generation round, in order. With the key pool
     * enabled this is the pool (round-robin rotates the start each
     * round; failover starts from the first); otherwise just the main
     * key. Pool entries that fail to decrypt are skipped, and an empty
     * pool falls back to the main key.
     */
    private fun keyChoices(config: ProviderProfile): List<KeyChoice> {
        if (config.advanced.keyPoolEnabled && config.keyPool.isNotEmpty()) {
            val pool = config.keyPool.mapNotNull { entry ->
                decryptKey(entry.encryptedKey).takeIf { it.isNotBlank() }
                    ?.let { KeyChoice(it, entry.id) }
            }
            if (pool.isNotEmpty()) {
                return if (config.advanced.keyRotation == "roundRobin" &&
                    pool.size > 1
                ) {
                    val start = (keyRotateCounter++ % pool.size + pool.size) %
                        pool.size
                    pool.drop(start) + pool.take(start)
                } else {
                    pool
                }
            }
        }
        val main = decryptKey(config.encryptedKey)
        return if (main.isBlank()) emptyList() else listOf(KeyChoice(main, null))
    }

    /** Best-effort key-pool stats; never blocks the reply. */
    private fun recordKeyStats(configId: String, entryId: String?, status: String) {
        if (entryId == null) return
        viewModelScope.launch {
            runCatching {
                settingsStore.updateProfile(configId) { profile ->
                    profile.copy(
                        keyPool = profile.keyPool.map { entry ->
                            if (entry.id == entryId) {
                                entry.copy(
                                    requestCount = entry.requestCount + 1,
                                    lastStatus = status,
                                )
                            } else {
                                entry
                            }
                        },
                    )
                }
            }
        }
    }

    /**
     * Models to try for one round, in order. DeepSeek smart routing
     * (and Pro re-answers) collapse to a single Flash/Pro; rotate mode
     * advances the start each round; fallback tries the list in order.
     */
    private fun orderedModels(
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        forcePro: Boolean,
    ): List<String> {
        if (DeepSeek.isDeepSeek(config.baseUrl) &&
            (forcePro || currentPrefs.smartRouting)
        ) {
            val escalate = forcePro ||
                (currentPrefs.smartRouting &&
                    (_selectedMode.value in DeepSeek.ESCALATE_MODES ||
                        isHardQuestion(routingUserText, forcePro = false)))
            return listOf(
                if (escalate) DeepSeek.MODEL_PRO else DeepSeek.MODEL_FLASH,
            )
        }
        val models = config.modelList()
            .ifEmpty { listOf(config.model.trim()).filter { it.isNotBlank() } }
        if (config.multiModelMode == "rotate" && models.size > 1) {
            val start = (rotateCounter++ % models.size + models.size) %
                models.size
            return models.drop(start) + models.take(start)
        }
        return models
    }

    /** First model for one-shot calls (search / summary), routing-aware. */
    private fun primaryModel(
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        forcePro: Boolean,
        // One-shot helpers (delegate / repair / OCR) opt out: the main
        // question being hard does not make their sub-task hard.
        useRoutingSignal: Boolean = true,
    ): String {
        if (DeepSeek.isDeepSeek(config.baseUrl) &&
            (forcePro || currentPrefs.smartRouting)
        ) {
            val escalate = forcePro ||
                (currentPrefs.smartRouting &&
                    (_selectedMode.value in DeepSeek.ESCALATE_MODES ||
                        (useRoutingSignal &&
                            isHardQuestion(
                                routingUserText, forcePro = false,
                            ))))
            return if (escalate) DeepSeek.MODEL_PRO else DeepSeek.MODEL_FLASH
        }
        return config.modelList().firstOrNull() ?: config.model.trim()
    }

    /** Native tool calling on, and not fallen back for this config. */
    private fun effectiveToolMode(config: ProviderProfile): Boolean =
        config.toolCallEnabled && !config.toolCallFallback &&
            config.id !in toolFallbackConfigs

    private fun requestOptions(config: ProviderProfile): RequestOptions =
        RequestOptions(
            headers = config.customHeaders
                .filter { it.name.isNotBlank() }
                .map { it.name.trim() to it.value },
            extraBodyJson = config.advanced.extraBodyJson,
            connectTimeoutSec = config.advanced.connectTimeoutSec,
            readTimeoutSec = config.advanced.readTimeoutSec,
            retryCount = config.advanced.retryCount,
            queueEnabled = config.advanced.queueEnabled,
            maxConcurrency = config.advanced.maxConcurrency,
            minIntervalMs = config.advanced.minIntervalMs,
        )

    /** Thinking level for one round; Pro re-answers think at max. */
    private fun routedThinkingLevel(
        currentPrefs: AppPreferences,
        forcePro: Boolean,
        useRoutingSignal: Boolean = true,
    ): String = if (forcePro) {
        DeepSeek.THINKING_MAX
    } else if (currentPrefs.smartRouting &&
        (_selectedMode.value in DeepSeek.ESCALATE_MODES ||
            (useRoutingSignal &&
                isHardQuestion(routingUserText, forcePro = false))) &&
        DeepSeek.thinkingEnabled(currentPrefs.deepSeekThinking)
    ) {
        DeepSeek.THINKING_MAX
    } else {
        currentPrefs.deepSeekThinking
    }

    /**
     * Request params from the config: enabled-flagged sampling values
     * (disabled ones fall back to the global preferences, since the
     * wire format cannot omit temperature/top_p individually),
     * thinking-rule level, and native tools when [toolsJson] is set.
     */
    private fun buildParams(
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        model: String,
        forcePro: Boolean,
        toolsJson: String?,
        thinkingOff: Boolean = false,
        streaming: Boolean = currentPrefs.streaming,
        useRoutingSignal: Boolean = true,
    ): ModelParams {
        val isDeepSeek = DeepSeek.isDeepSeek(config.baseUrl)
        val rule = matchThinkingRule(config.thinkingRules, model)
        val rawLevel = when {
            thinkingOff -> DeepSeek.THINKING_OFF
            rule != null -> rule.level
            isDeepSeek -> routedThinkingLevel(
                currentPrefs, forcePro, useRoutingSignal,
            )
            currentPrefs.reasoningEnabled ->
                if (currentPrefs.reasoningEffort == "medium") {
                    "high"
                } else {
                    currentPrefs.reasoningEffort
                }
            else -> DeepSeek.THINKING_OFF
        }
        val level = when (rawLevel.trim().lowercase()) {
            "none", "off", "" -> DeepSeek.THINKING_OFF
            "medium" -> DeepSeek.THINKING_HIGH
            "low" -> DeepSeek.THINKING_LOW
            "max" -> DeepSeek.THINKING_MAX
            else -> DeepSeek.THINKING_HIGH
        }
        val thinkingOn = DeepSeek.thinkingEnabled(level)
        val params = config.params
        var maxTokens = if (params.maxTokensEnabled) {
            params.maxTokens
        } else {
            currentPrefs.maxTokens
        }
        if (maxTokens > 0 && thinkingOn) {
            // Reasoning tokens count against the cap; floors keep the
            // actual answer from being truncated. 0 stays unlimited.
            if (isDeepSeek) {
                maxTokens = DeepSeek.effectiveMaxTokens(maxTokens, level)
            }
            rule?.let { maxTokens = maxOf(maxTokens, it.maxTokensFloor) }
        }
        val deepSeekThinking = isDeepSeek && thinkingOn
        return ModelParams(
            temperature = if (params.temperatureEnabled) {
                params.temperature.toDouble()
            } else {
                currentPrefs.temperature.toDouble()
            },
            topP = if (params.topPEnabled) {
                params.topP.toDouble()
            } else {
                currentPrefs.topP.toDouble()
            },
            maxTokens = maxTokens,
            streaming = streaming,
            reasoningEffort = when {
                !thinkingOn -> null
                isDeepSeek -> level
                level == DeepSeek.THINKING_MAX -> "high"
                else -> level
            },
            thinkingEnabled = if (isDeepSeek) thinkingOn else null,
            // Sampling params have no effect in DeepSeek thinking mode;
            // with both disabled in the config they are omitted entirely.
            sendSamplingParams = !deepSeekThinking &&
                (params.temperatureEnabled || params.topPEnabled),
            includeUsage = true,
            presencePenalty = if (params.presencePenaltyEnabled &&
                !deepSeekThinking
            ) {
                params.presencePenalty.toDouble()
            } else {
                null
            },
            frequencyPenalty = if (params.frequencyPenaltyEnabled &&
                !deepSeekThinking
            ) {
                params.frequencyPenalty.toDouble()
            } else {
                null
            },
            seed = if (params.seedEnabled) params.seed else null,
            stopSequences = if (params.stopEnabled) {
                params.stopSequences
            } else {
                emptyList()
            },
            toolsJson = toolsJson,
        )
    }

    /**
     * One generation round: solo reply, or a roundtable sequence of
     * tutor replies. Grounding (sources / web search) is resolved once
     * per round; the bound model config drives params, context,
     * summary, tools and capability gates.
     */
    private suspend fun runGeneration(
        sessionId: Long,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        userText: String,
        imagePath: String?,
        onlySpeakerId: String? = null,
        forcePro: Boolean = false,
    ) {
        stopRequested = false
        routingUserText = userText
        _isStreaming.value = true
        streamBatcher.reset()
        _streamingSpeakerName.value = null
        _streamingToolNames.value = emptyList()
        _toolTimeline.value = emptyList()
        var currentSpeaker: TutorProfile? = null
        // v0.12: long generations (roundtable / whole lesson / deck)
        // run under the foreground-service background task so leaving
        // the app keeps them alive and shows progress/cancel.
        val longTaskId = if (_selectedRoundtable.value ||
            userText.contains("整课") || userText.contains("讲义")
        ) {
            "generation-$sessionId"
        } else {
            null
        }
        if (longTaskId != null) {
            BackgroundTasks.start(
                getApplication<Application>(), longTaskId,
                if (_selectedRoundtable.value) "圆桌讨论生成中" else "长内容生成中",
                userText.take(60),
            )
            generationJob?.let { backgroundJobs[longTaskId] = it }
        }
        try {
            var session = dao.sessionById(sessionId)
            if (session != null && config.summary.enabled) {
                maybeSummarize(
                    session, config, currentPrefs,
                    force = false, fromScratch = false, notify = false,
                )
                session = dao.sessionById(sessionId)
            }
            val roundtable = _selectedRoundtable.value
            val deepSeekSearch = config.deepSeekSearchEnabled &&
                DeepSeek.isDeepSeek(config.baseUrl)
            if (deepSeekSearch && roundtable) {
                insertSystemNotice(
                    sessionId,
                    "DeepSeek 网络搜索暂不支持圆桌模式，本轮按普通方式生成。",
                )
            }
            // v0.12: @资料/@文件夹 mentions inject those sources for
            // this round (and select them, so the UI shows the state).
            val mentionedIds = mentionedSourceIds(userText, currentPrefs)
            if (mentionedIds.isNotEmpty()) {
                _selectedSourceIds.value =
                    _selectedSourceIds.value + mentionedIds
            }
            val sourcesContext = if (config.context.sendSources ||
                mentionedIds.isNotEmpty()
            ) {
                buildSourcesContext(
                    sessionId, currentPrefs, userText, mentionedIds,
                )
            } else {
                ""
            }
            if (deepSeekSearch && !roundtable) {
                val handled = tryDeepSeekSearch(
                    sessionId, session, config, currentPrefs,
                    userText, sourcesContext, forcePro,
                )
                if (handled) return
            }
            val webContext = buildWebContext(sessionId, currentPrefs, userText)
            var gated = false
            if (!roundtable) {
                val history = dao.messagesOnce(sessionId)
                gateNotices(sessionId, config, history)
                val reply = streamOne(
                    config, currentPrefs,
                    turnsFor = { toolMode ->
                        buildSoloTurns(
                            config, currentPrefs, session, history,
                            sourcesContext, webContext, toolMode,
                        )
                    },
                    forcePro = forcePro,
                    sessionId = sessionId,
                )
                persistAssistantReply(sessionId, reply, currentPrefs, null)
                streamBatcher.reset()
                maybeRepairBlocks(sessionId, config, currentPrefs, reply)
                maybeVerifyAnswer(
                    sessionId, config, currentPrefs, userText, reply,
                    forcePro,
                )
            } else {
                val baseRoster = currentPrefs.tutors.filter { it.enabled }
                    .ifEmpty { currentPrefs.tutors.take(2) }
                // v0.12: optional AI classmate joins as a peer voice.
                val roster = if (currentPrefs.roundtableClassmateEnabled &&
                    baseRoster.none {
                        it.id == SystemPrompt.CLASSMATE_TUTOR_ID
                    }
                ) {
                    baseRoster + TutorProfile(
                        id = SystemPrompt.CLASSMATE_TUTOR_ID,
                        name = "小满",
                        role = "AI 同学",
                        prompt = "你和学习者是同学，一起听课、一起想。" +
                            "用同伴口吻提问、说出你的理解和困惑、" +
                            "偶尔猜一个答案请导师确认；不要讲课、" +
                            "不要下结论，把舞台留给学习者。",
                        colorArgb = 0xFF2E7D32,
                        enabled = true,
                    )
                } else {
                    baseRoster
                }
                val sequence = speakerSequence(
                    roster, userText, currentPrefs, onlySpeakerId,
                )
                for (tutor in sequence) {
                    if (stopRequested) break
                    currentSpeaker = tutor
                    _streamingSpeakerName.value = "${tutor.name}（${tutor.role}）"
                    _streamingSpeakerColor.value = tutor.colorArgb
                    streamBatcher.setText("")
                    val history = dao.messagesOnce(sessionId)
                    if (!gated) {
                        gateNotices(sessionId, config, history)
                        gated = true
                    }
                    val reply = streamOne(
                        config, currentPrefs,
                        turnsFor = { toolMode ->
                            buildTutorTurns(
                                config, currentPrefs, session, history,
                                tutor, roster, sourcesContext, webContext,
                                imagePath, toolMode,
                            )
                        },
                        forcePro = forcePro,
                        sessionId = sessionId,
                    )
                    persistAssistantReply(sessionId, reply, currentPrefs, tutor)
                }
            }
        } catch (e: CancellationException) {
            val partial = partialResult()
            if ((partial.text.isNotBlank() &&
                    partial.text != SEARCH_PLACEHOLDER) ||
                partial.reasoning.isNotBlank()
            ) {
                withContext(NonCancellable) {
                    persistAssistantReply(
                        sessionId, partial, currentPrefs, currentSpeaker,
                    )
                }
            }
            if (stopRequested) _notice.value = "已停止生成"
            throw e
        } catch (e: ChatException) {
            val partial = partialResult()
            if ((partial.text.isNotBlank() &&
                    partial.text != SEARCH_PLACEHOLDER) ||
                partial.reasoning.isNotBlank()
            ) {
                withContext(NonCancellable) {
                    persistAssistantReply(
                        sessionId, partial, currentPrefs, currentSpeaker,
                    )
                }
            }
            if (stopRequested) {
                _notice.value = "已停止生成"
            } else {
                _error.value = e.message
            }
        } catch (e: Exception) {
            if (!stopRequested) {
                _error.value = "出了点问题：${e.message ?: e.javaClass.simpleName}"
            }
        } finally {
            if (longTaskId != null) {
                val app = getApplication<Application>()
                when {
                    stopRequested -> BackgroundTasks.cancel(app, longTaskId)
                    _error.value != null -> BackgroundTasks.fail(
                        app, longTaskId, _error.value.orEmpty(),
                    )
                    else -> BackgroundTasks.complete(app, longTaskId, "生成完成")
                }
                backgroundJobs.remove(longTaskId)
            }
            routingUserText = ""
            _isStreaming.value = false
            streamBatcher.reset()
            _streamingSpeakerName.value = null
            _streamingSpeakerColor.value = 0
            _streamingModelName.value = null
            _streamingToolNames.value = emptyList()
        }
    }

    /**
     * Snapshot of the in-flight reply for partial persistence. Reads the
     * batcher's complete accumulated text (not the conflated StateFlow),
     * so stopping/erroring mid-interval never loses the tail, and
     * publishes it immediately for the UI.
     */
    private fun partialResult(): CompletionResult {
        streamBatcher.flushNow()
        val (text, reasoning) = streamBatcher.snapshot()
        return CompletionResult(
            text = text,
            reasoning = reasoning,
            model = _streamingModelName.value.orEmpty(),
        )
    }

    /**
     * Capability backstop notices for the last user message: image /
     * audio / video the bound config cannot parse, or oversize media.
     * The turn builders drop the payload; this explains why.
     */
    private suspend fun gateNotices(
        sessionId: Long,
        config: ProviderProfile,
        history: List<MessageEntity>,
    ) {
        val lastUser = history.lastOrNull { it.role == "user" } ?: return
        val imagePath = lastUser.imagePath
        if (!imagePath.isNullOrBlank() && !config.visionEnabled) {
            insertSystemNotice(
                sessionId,
                "当前配置未启用识图，本轮图片未发送给模型。" +
                    "可在「我的 → 模型配置」中开启识图。",
            )
        } else if (!imagePath.isNullOrBlank()) {
            val imageState = withContext(Dispatchers.IO) {
                val file = File(imagePath)
                file.exists() to file.length()
            }
            when {
                !imageState.first -> insertSystemNotice(
                    sessionId,
                    "图片文件找不到了，本轮只发送文字，模型看不到这张图。",
                )
                imageState.second > MAX_IMAGE_BYTES -> insertSystemNotice(
                    sessionId,
                    "图片超过 8MB，无法发送给模型，本轮只发送文字。" +
                        "可以压缩或截图后重发。",
                )
            }
        }
        val attPath = lastUser.attachmentPath
        val attKind = lastUser.attachmentKind
        if (attPath.isNullOrBlank() || attKind.isNullOrBlank()) return
        val enabled = if (attKind == "audio") {
            config.audioEnabled
        } else {
            config.videoEnabled
        }
        val label = if (attKind == "audio") "音频解析" else "视频解析"
        val fileState = withContext(Dispatchers.IO) {
            val file = File(attPath)
            file.exists() to file.length()
        }
        when {
            !enabled -> insertSystemNotice(
                sessionId,
                "当前配置未启用$label，本轮只把附件文件名发给模型。" +
                    "可在「我的 → 模型配置」中开启。",
            )
            !fileState.first -> insertSystemNotice(
                sessionId,
                "附件文件找不到了，本轮只发送文件名说明。",
            )
            fileState.second > MAX_MEDIA_BYTES -> insertSystemNotice(
                sessionId,
                "附件超过 10MB，无法发送给模型，本轮只发送文件名说明。",
            )
        }
    }

    /** Tutor speaking order; @名字 in the user text leads the round. */
    private fun speakerSequence(
        roster: List<TutorProfile>,
        userText: String,
        currentPrefs: AppPreferences,
        onlySpeakerId: String?,
    ): List<TutorProfile> {
        if (roster.isEmpty()) return emptyList()
        if (onlySpeakerId != null) {
            roster.firstOrNull { it.id == onlySpeakerId }?.let { return listOf(it) }
        }
        val mentioned = roster.firstOrNull { userText.contains("@${it.name}") }
        val ordered = if (mentioned != null) {
            listOf(mentioned) + roster.filter { it.id != mentioned.id }
        } else {
            roster
        }
        val rounds = currentPrefs.roundtableRounds.coerceIn(1, 3)
        return (0 until rounds).flatMap { ordered }
    }

    /**
     * Retrieval query for this round. Short follow-ups (「为什么呢」
     * 「再举个例子」) carry no topic of their own, so prepend the
     * previous user turn's topic; otherwise retrieval matches noise.
     */
    private suspend fun retrievalQuery(
        sessionId: Long,
        userText: String,
    ): String {
        val text = userText.trim()
        if (text.isEmpty()) return text
        val referential = listOf(
            "这个", "那个", "它", "继续", "然后呢", "为什么呢",
            "再讲", "展开", "举例", "例子", "不懂", "什么意思",
            "上面", "刚才", "上一", "接着",
        ).any { text.contains(it) }
        if (text.length > 12 && !(referential && text.length <= 30)) {
            return text
        }
        val history = runCatching { dao.messagesOnce(sessionId) }
            .getOrDefault(emptyList())
            .filter { it.speakerName != "系统" }
        // The current message is already persisted as the last user
        // turn; the topic lives in the user turn before it.
        val userTurns = history.filter { it.role == "user" }
        val previous = (if (userTurns.lastOrNull()?.content?.trim() == text) {
            userTurns.dropLast(1)
        } else {
            userTurns
        }).lastOrNull()?.content?.trim().orEmpty()
        if (previous.isEmpty() || previous == text) return text
        return previous.take(200) + " " + text
    }

    private suspend fun buildSourcesContext(
        sessionId: Long,
        currentPrefs: AppPreferences,
        userText: String,
        extraIds: Set<Long> = emptySet(),
    ): String {
        val wantedIds = _selectedSourceIds.value + extraIds
        val selected = sources.value.filter { it.id in wantedIds }
        if (selected.isEmpty()) return ""
        val query = retrievalQuery(sessionId, userText)
        // v0.10.0: hybrid keyword + embedding retrieval when configured.
        val vector = queryVector(currentPrefs, query)
        val embeddings = if (vector != null) {
            runCatching {
                dao.embeddingsForSources(selected.map { it.id })
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        return withContext(Dispatchers.Default) {
            val excerpts = SourceRetrieval.retrieveHybrid(
                selected, query, embeddings, vector,
            )
            SourceRetrieval.contextSection(excerpts)
        }
    }

    private suspend fun buildWebContext(
        sessionId: Long,
        currentPrefs: AppPreferences,
        userText: String,
    ): String {
        if (!_webSearchOn.value) return ""
        if (!currentPrefs.searchEnabled) return ""
        val key = currentPrefs.searchEncryptedKey.takeIf { it.isNotBlank() }
            ?.let { KeystoreCrypto.decrypt(it) }.orEmpty()
        if (key.isBlank() || userText.isBlank()) {
            insertSystemNotice(sessionId, "联网已开启，但还没有配置搜索 API Key，本轮未联网。可在「我的」里配置。")
            return ""
        }
        return try {
            val results = searchClient.search(
                currentPrefs.searchEndpoint, key,
                retrievalQuery(sessionId, userText),
            )
            if (results.isEmpty()) {
                insertSystemNotice(sessionId, "联网搜索没有返回结果，本轮基于模型自身知识回答。")
                ""
            } else {
                SearchClient.contextSection(results)
            }
        } catch (e: ChatException) {
            insertSystemNotice(sessionId, "${e.message}\n本轮已降级为不联网回答。")
            ""
        } catch (e: Exception) {
            insertSystemNotice(sessionId, "联网搜索出错（${e.message ?: e.javaClass.simpleName}），本轮已降级为不联网回答。")
            ""
        }
    }

    private suspend fun insertSystemNotice(sessionId: Long, text: String) {
        dao.insertMessage(
            MessageEntity(
                sessionId = sessionId,
                role = "assistant",
                content = text,
                createdAt = System.currentTimeMillis(),
                speakerName = "系统",
            ),
        )
    }

    /**
     * History messages sent as context. DeepSeek's ~1M-token context
     * gets a much higher floor so long sessions stay coherent; the
     * settings UI explains this. Only applies when the config follows
     * the global limit (maxMessages = 0).
     */
    private fun effectiveContextLimit(
        currentPrefs: AppPreferences,
        isDeepSeek: Boolean,
    ): Int {
        val configured = currentPrefs.contextLimit.coerceAtLeast(1)
        return if (isDeepSeek) maxOf(configured, 120) else configured
    }

    /** Rough token estimate: ceil(chars * 0.6) + 4 per message. */
    private fun estimateTokens(text: String): Int =
        ceil(text.length * 0.6).toInt() + 4

    /**
     * Messages sent as context: not yet folded into the summary, and
     * never 系统 notices (capability/fallback notes are for the
     * learner, not conversation the model should react to).
     */
    private fun historyAfterSummary(
        session: SessionEntity?,
        history: List<MessageEntity>,
    ): List<MessageEntity> {
        val afterSummary = if (!session?.summary.isNullOrBlank()) {
            history.filter { it.id > session.summaryUpToMessageId }
        } else {
            history
        }
        return afterSummary.filter { it.speakerName != "系统" }
    }

    /**
     * History form of a message: giant plenara-* blocks (deck / cards
     * / audio JSON the model already produced) collapse to a one-line
     * placeholder, and plenara-memory always does. Small blocks such
     * as a quiz stay verbatim so follow-up answers keep their context.
     */
    private fun foldHistoryBlocks(text: String): String =
        PLENARA_BLOCK_REGEX.replace(text) { match ->
            val label = match.groupValues[1]
            if (label == "plenara-memory" || match.value.length > 600) {
                "[已生成 $label 组件，内容省略]"
            } else {
                match.value
            }
        }

    /**
     * Applies the config's context limits: message-count cap, then the
     * token budget (drop oldest first, always keep the last message).
     * Strategy "token" with a zero budget behaves like "recent";
     * "summary" relies on the summary engine + injection.
     */
    private fun truncateHistory(
        history: List<MessageEntity>,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
    ): List<MessageEntity> {
        val ctx = config.context
        val limit = if (ctx.maxMessages > 0) {
            ctx.maxMessages
        } else {
            effectiveContextLimit(
                currentPrefs, DeepSeek.isDeepSeek(config.baseUrl),
            )
        }
        var result = history.takeLast(limit.coerceAtLeast(1))
        if (ctx.tokenBudget > 0) {
            // Budget against what is actually sent (blocks folded).
            fun sentTokens(msg: MessageEntity): Int =
                estimateTokens(foldHistoryBlocks(msg.content))
            var total = result.sumOf { sentTokens(it) }
            while (result.size > 1 && total > ctx.tokenBudget) {
                total -= sentTokens(result.first())
                result = result.drop(1)
            }
        }
        return result
    }

    private fun attachmentNote(message: MessageEntity): String {
        val kind = message.attachmentKind ?: return ""
        val path = message.attachmentPath ?: return ""
        val label = if (kind == "audio") "音频" else "视频"
        return "[${label}附件：${File(path).name}]"
    }

    private fun buildSoloTurns(
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        session: SessionEntity?,
        history: List<MessageEntity>,
        sourcesContext: String,
        webContext: String,
        toolCallMode: Boolean,
    ): List<ChatTurn> {
        val ctx = config.context
        val turns = mutableListOf<ChatTurn>()
        if (ctx.sendSystemPrompt) {
            val conceptList = if (currentPrefs.memoryEnabled && ctx.sendMemory) {
                concepts.value
            } else {
                emptyList()
            }
            turns += ChatTurn(
                "system",
                SystemPrompt.build(
                    prefs = currentPrefs,
                    modeId = _selectedMode.value,
                    depth = _selectedDepth.value,
                    concepts = conceptList,
                    sourcesContext = if (ctx.sendSources) sourcesContext else "",
                    webContext = webContext,
                    toolCallMode = toolCallMode,
                ),
            )
        }
        session?.summary?.takeIf { it.isNotBlank() }?.let { summary ->
            turns += ChatTurn("system", "## 此前对话总结\n$summary")
        }
        if (currentPrefs.memoryEnabled) {
            val memories = longMemory.value.take(30)
            if (memories.isNotEmpty()) {
                turns += ChatTurn(
                    "system",
                    "## 长期记忆（跨会话）\n" + memories.joinToString("\n") {
                        "- [${it.kind}] ${it.text}"
                    },
                )
            }
        }
        // Reasoning is display-only: history sent to the API carries
        // content only (DeepSeek ignores reasoning_content in plain
        // chat; stripping keeps requests lean and cache-friendly).
        // Audio/video payloads ride only on the last user message;
        // older attachments degrade to a filename note.
        val visible = truncateHistory(
            historyAfterSummary(session, history), config, currentPrefs,
        )
        val lastUserId = visible.lastOrNull { it.role == "user" }?.id
        // Only the two most recent images ride along; older ones
        // degrade to a note instead of re-sending megabytes each round.
        val recentImageIds = visible
            .filter { !it.imagePath.isNullOrBlank() }
            .takeLast(2)
            .map { it.id }
            .toSet()
        for (msg in visible) {
            var content = foldHistoryBlocks(msg.content)
            var audioBase64: String? = null
            var audioFormat = "mp3"
            var videoBase64: String? = null
            var videoMime = "video/mp4"
            val attPath = msg.attachmentPath
            val attKind = msg.attachmentKind
            if (!attPath.isNullOrBlank() && !attKind.isNullOrBlank()) {
                val enabled = if (attKind == "audio") {
                    config.audioEnabled
                } else {
                    config.videoEnabled
                }
                val encoded = if (msg.id == lastUserId && enabled) {
                    fileBase64(attPath, MAX_MEDIA_BYTES)
                } else {
                    null
                }
                when {
                    encoded != null && attKind == "audio" -> {
                        audioBase64 = encoded
                        audioFormat = audioFormatOf(attPath)
                    }
                    encoded != null -> {
                        videoBase64 = encoded
                        videoMime = videoMimeOf(attPath)
                    }
                    else -> content =
                        (content + "\n" + attachmentNote(msg)).trim()
                }
            }
            var imageEncoded: String? = null
            if (!msg.imagePath.isNullOrBlank()) {
                imageEncoded = if (config.visionEnabled &&
                    msg.id in recentImageIds
                ) {
                    imageBase64(msg.imagePath)
                } else {
                    null
                }
                if (imageEncoded == null) {
                    val note = when {
                        !config.visionEnabled ->
                            "[图片未发送：当前配置未启用识图]"
                        msg.id !in recentImageIds ->
                            "[较早的图片已省略，仅保留最近 2 张]"
                        else ->
                            "[图片未能发送：文件缺失或超过 8MB]"
                    }
                    content = (content + "\n" + note).trim()
                }
            }
            turns += ChatTurn(
                role = msg.role,
                content = content,
                imageBase64 = imageEncoded,
                imageMime = imageMimeOf(msg.imagePath),
                audioBase64 = audioBase64,
                audioFormat = audioFormat,
                videoBase64 = videoBase64,
                videoMime = videoMime,
            )
        }
        return turns
    }

    private fun buildTutorTurns(
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        session: SessionEntity?,
        history: List<MessageEntity>,
        tutor: TutorProfile,
        roster: List<TutorProfile>,
        sourcesContext: String,
        webContext: String,
        imagePath: String?,
        toolCallMode: Boolean,
    ): List<ChatTurn> {
        val ctx = config.context
        val turns = mutableListOf<ChatTurn>()
        if (ctx.sendSystemPrompt) {
            val conceptList = if (currentPrefs.memoryEnabled && ctx.sendMemory) {
                concepts.value
            } else {
                emptyList()
            }
            turns += ChatTurn(
                "system",
                SystemPrompt.buildTutor(
                    prefs = currentPrefs,
                    modeId = _selectedMode.value,
                    depth = _selectedDepth.value,
                    concepts = conceptList,
                    tutor = tutor,
                    roster = roster,
                    sourcesContext = if (ctx.sendSources) sourcesContext else "",
                    webContext = webContext,
                    toolCallMode = toolCallMode,
                ),
            )
        }
        val visible = truncateHistory(
            historyAfterSummary(session, history), config, currentPrefs,
        )
        val transcript = visible.joinToString("\n\n") { msg ->
            val label = when {
                msg.role == "user" -> "学习者"
                msg.speakerName != null -> {
                    val role = roster.firstOrNull { it.id == msg.speakerId }?.role
                    if (role != null) "${msg.speakerName}（$role）" else msg.speakerName
                }
                else -> "导师"
            }
            val note = attachmentNote(msg)
            val imageNote = if (msg.imagePath.isNullOrBlank()) {
                ""
            } else {
                "\n[附图]"
            }
            val body = foldHistoryBlocks(
                MemoryParser.stripForDisplay(msg.content),
            ) + imageNote +
                if (note.isNotEmpty()) "\n$note" else ""
            "$label：$body"
        }
        val summarySection = session?.summary?.takeIf { it.isNotBlank() }
            ?.let { "## 此前对话总结\n$it\n\n" } ?: ""
        val prompt = summarySection + "以下是圆桌对话记录：\n\n$transcript\n\n" +
            "现在轮到你（${tutor.name}，${tutor.role}）发言。直接说你的内容，不要写名字前缀。"
        // Media payloads ride on the tutor prompt turn, gated like solo.
        val lastUser = visible.lastOrNull { it.role == "user" }
        var audioBase64: String? = null
        var audioFormat = "mp3"
        var videoBase64: String? = null
        var videoMime = "video/mp4"
        val attPath = lastUser?.attachmentPath
        val attKind = lastUser?.attachmentKind
        if (!attPath.isNullOrBlank() && !attKind.isNullOrBlank()) {
            val enabled = if (attKind == "audio") {
                config.audioEnabled
            } else {
                config.videoEnabled
            }
            val encoded = if (enabled) fileBase64(attPath, MAX_MEDIA_BYTES) else null
            if (encoded != null && attKind == "audio") {
                audioBase64 = encoded
                audioFormat = audioFormatOf(attPath)
            } else if (encoded != null) {
                videoBase64 = encoded
                videoMime = videoMimeOf(attPath)
            }
        }
        val tutorImage = if (config.visionEnabled) {
            imageBase64(imagePath)
        } else {
            null
        }
        val tutorPrompt = if (!imagePath.isNullOrBlank() &&
            tutorImage == null
        ) {
            prompt + "\n[图片未能发送：未启用识图、文件缺失或超过 8MB]"
        } else {
            prompt
        }
        turns += ChatTurn(
            role = "user",
            content = tutorPrompt,
            imageBase64 = tutorImage,
            imageMime = imageMimeOf(imagePath),
            audioBase64 = audioBase64,
            audioFormat = audioFormat,
            videoBase64 = videoBase64,
            videoMime = videoMime,
        )
        return turns
    }

    private fun imageBase64(imagePath: String?): String? =
        imagePath?.takeIf { it.isNotBlank() }
            ?.let { fileBase64(it, MAX_IMAGE_BYTES) }

    /** MIME from the file extension; unknown formats fall back to jpeg. */
    private fun imageMimeOf(imagePath: String?): String =
        when (imagePath?.let { File(it).extension.lowercase() }) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "avif" -> "image/avif"
            else -> "image/jpeg"
        }

    private fun fileBase64(path: String, maxBytes: Long): String? =
        runCatching {
            val file = File(path)
            if (!file.exists() || file.length() > maxBytes) return null
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }.getOrNull()

    private fun audioFormatOf(path: String): String =
        when (File(path).extension.lowercase()) {
            "wav" -> "wav"
            "m4a" -> "m4a"
            "ogg" -> "ogg"
            "flac" -> "flac"
            else -> "mp3"
        }

    private fun videoMimeOf(path: String): String =
        when (File(path).extension.lowercase()) {
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            else -> "video/mp4"
        }

    /** Tracks whether an attempt already streamed anything to the UI. */
    private class AttemptState {
        var textReceived = false
        var anyReceived = false
    }

    /**
     * Streams one reply, walking the model list and key pool on
     * failure: key failover on 401/402/429, next model on other
     * errors — but only while nothing has streamed yet, so a partial
     * reply is never duplicated. A 400 with native tools on falls
     * back to block parsing once and persists that choice.
     */
    private suspend fun streamOne(
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        turnsFor: (Boolean) -> List<ChatTurn>,
        forcePro: Boolean,
        sessionId: Long,
    ): CompletionResult {
        streamBatcher.reset()
        _streamingToolNames.value = emptyList()
        _streamingStartedAt.value = System.currentTimeMillis()
        val models = orderedModels(config, currentPrefs, forcePro)
        val keys = keyChoices(config)
        if (models.isEmpty() || keys.isEmpty()) {
            throw ChatException(
                "还没有配置模型。去「我的」里添加模型配置并填入 API Key。",
            )
        }
        var toolMode = effectiveToolMode(config)
        // v0.7.0: turn building (file read + Base64 + prompt assembly) off main.
        var turns = withContext(Dispatchers.Default) { turnsFor(toolMode) }
        var lastError: ChatException? = null
        for (model in models) {
            _streamingModelName.value = model
            var keyIndex = 0
            while (keyIndex < keys.size) {
                val key = keys[keyIndex]
                val state = AttemptState()
                try {
                    val result = attemptCompletion(
                        config, currentPrefs, turns, model, key,
                        forcePro, toolMode, state, sessionId,
                    )
                    recordKeyStats(config.id, key.entryId, "成功")
                    return result
                } catch (e: ChatException) {
                    recordKeyStats(
                        config.id, key.entryId,
                        if (e.httpCode > 0) "HTTP ${e.httpCode}" else "失败",
                    )
                    if (toolMode && e.httpCode == 400 && !state.textReceived) {
                        toolMode = false
                        toolFallbackConfigs += config.id
                        viewModelScope.launch {
                            runCatching {
                                settingsStore.updateProfile(config.id) {
                                    it.copy(toolCallFallback = true)
                                }
                            }
                        }
                        insertSystemNotice(
                            sessionId,
                            "该服务商拒绝了原生工具调用，已自动回退到内置块解析机制。",
                        )
                        _streamingToolNames.value = emptyList()
                        streamBatcher.reset()
                        turns = withContext(Dispatchers.Default) { turnsFor(false) }
                        val retryState = AttemptState()
                        try {
                            val result = attemptCompletion(
                                config, currentPrefs, turns, model, key,
                                forcePro, false, retryState, sessionId,
                            )
                            recordKeyStats(config.id, key.entryId, "成功")
                            return result
                        } catch (e2: ChatException) {
                            recordKeyStats(
                                config.id, key.entryId,
                                if (e2.httpCode > 0) {
                                    "HTTP ${e2.httpCode}"
                                } else {
                                    "失败"
                                },
                            )
                            if (retryState.anyReceived) throw e2
                            lastError = e2
                            if (e2.httpCode in KEY_FAILOVER_CODES &&
                                keyIndex < keys.lastIndex
                            ) {
                                keyIndex++
                                continue
                            }
                            break
                        }
                    }
                    if (state.anyReceived) throw e
                    lastError = e
                    if (e.httpCode in KEY_FAILOVER_CODES &&
                        keyIndex < keys.lastIndex
                    ) {
                        keyIndex++
                        continue
                    }
                    break
                }
            }
        }
        throw lastError ?: ChatException("生成失败，请稍后重试。")
    }

    /**
     * One model+key attempt. With tools on, loops up to the
     * configured agent rounds (default 8; final round withdraws
     * tools to force an answer):
     * stream, collect tool calls, feed results back, and append the
     * synthesized plenara blocks to the final text so persistence
     * (cards / tasks / memory) works exactly like block mode. A reply
     * cut off by the length cap (finish_reason=length) is continued
     * once from the breakpoint instead of ending mid-sentence.
     */
    private suspend fun attemptCompletion(
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        turns: List<ChatTurn>,
        model: String,
        key: KeyChoice,
        forcePro: Boolean,
        toolsEnabled: Boolean,
        state: AttemptState,
        sessionId: Long,
    ): CompletionResult {
        val settings = ProviderSettings(
            baseUrl = normalizeBaseUrl(config.baseUrl),
            model = model,
            apiKey = key.plain,
        )
        val options = requestOptions(config)
        var currentTurns = turns
        val allCalls = mutableListOf<ToolCallData>()
        val blocks = mutableListOf<String>()
        val textAll = StringBuilder()
        val reasoningAll = StringBuilder()
        var usage = UsageInfo()
        var resultModel = model
        var finishReason = ""
        val maxRounds = if (toolsEnabled) {
            currentPrefs.agentToolRounds.coerceIn(1, 12)
        } else {
            1
        }
        val timeline = mutableListOf<ToolTimelineItem>()
        var roundsExhausted = false
        // Tool rounds and length continuations advance separate
        // counters; every iteration increments one of them or breaks,
        // so the loop is bounded by maxRounds + MAX_LENGTH_CONTINUATIONS.
        var round = 0
        var continuations = 0
        var snapshotCaptured = false
        while (true) {
            val lastRound = round >= maxRounds - 1
            val params = buildParams(
                config, currentPrefs, model, forcePro,
                toolsJson = if (toolsEnabled && !lastRound) {
                    LearningTools.toolsJson(
                        includeWebSearch = searchToolAvailable(currentPrefs),
                        includeFetchUrl = currentPrefs.agentWebFetchEnabled,
                        includeRunJs = currentPrefs.agentJsEnabled,
                        includeAskUser = currentPrefs.askUserEnabled,
                        includeDelegate = currentPrefs.delegateEnabled,
                        includeImageGen = currentPrefs.imageGenEnabled,
                        customToolSchemas = customToolSchemas(currentPrefs) + mcpToolSchemas(currentPrefs),
                    )
                } else if (toolsEnabled && maxRounds == 1) {
                    // Single-round budget: still offer tools once; calls
                    // execute and blocks render, no follow-up round.
                    LearningTools.toolsJson(
                        includeWebSearch = searchToolAvailable(currentPrefs),
                        includeFetchUrl = currentPrefs.agentWebFetchEnabled,
                        includeRunJs = currentPrefs.agentJsEnabled,
                        includeAskUser = currentPrefs.askUserEnabled,
                        includeDelegate = currentPrefs.delegateEnabled,
                        includeImageGen = currentPrefs.imageGenEnabled,
                        customToolSchemas = customToolSchemas(currentPrefs) + mcpToolSchemas(currentPrefs),
                    )
                } else {
                    // Final round: tools withdrawn so the model must
                    // produce the answer instead of calling forever.
                    null
                },
            )
            if (!snapshotCaptured) {
                snapshotCaptured = true
                captureContextSnapshot(
                    config, currentPrefs, model, currentTurns, params,
                    toolsEnabled,
                )
            }
            val result = try {
                chatClient.streamCompletion(
                    settings = settings,
                    turns = currentTurns,
                    params = params,
                    options = options,
                    requestId = "session:$sessionId",
                    onReasoning = { delta ->
                        if (delta.isNotEmpty()) {
                            state.anyReceived = true
                            streamBatcher.appendReasoning(delta)
                        }
                    },
                ) { delta ->
                    if (delta.isNotEmpty()) {
                        state.textReceived = true
                        state.anyReceived = true
                        streamBatcher.appendText(delta)
                    }
                }
            } catch (e: Exception) {
                streamBatcher.flushNow()
                throw e
            }
            streamBatcher.flushNow()
            textAll.append(result.text)
            reasoningAll.append(result.reasoning)
            usage = sumUsage(usage, result.usage)
            if (result.model.isNotBlank()) resultModel = result.model
            if (result.finishReason.isNotBlank()) {
                finishReason = result.finishReason
            }
            if (result.toolCalls.isEmpty()) {
                val truncated = result.finishReason == "length" ||
                    result.finishReason == "max_tokens"
                if (truncated && result.text.isNotBlank() &&
                    continuations < MAX_LENGTH_CONTINUATIONS &&
                    !stopRequested
                ) {
                    continuations++
                    currentTurns = currentTurns + ChatTurn(
                        role = "assistant",
                        content = result.text,
                        reasoningContent = result.reasoning,
                    ) + ChatTurn(
                        role = "user",
                        content = "（系统提示：你上一段回复因长度上限" +
                            "被截断。请从断点处直接续写，不要重复" +
                            "已写内容，不要加开场白或道歉。）",
                    )
                    continue
                }
                break
            }
            state.anyReceived = true
            allCalls += result.toolCalls
            _streamingToolNames.value =
                allCalls.map { LearningTools.label(it.name) }
            // Execute: read tools (and fetch/search) in parallel,
            // write tools + JS sequentially, preserving call order
            // for the tool-result turns.
            val outcomes = executeToolCalls(
                result.toolCalls, config, currentPrefs,
                allowedNames = if (lastRound && maxRounds > 1) {
                    emptySet()
                } else {
                    null
                },
            )
            outcomes.forEach { outcome ->
                outcome.block?.let { blocks += it }
                timeline += outcome.timeline
            }
            _toolTimeline.value = timeline.toList()
            if (lastRound) {
                roundsExhausted = true
                break
            }
            currentTurns = currentTurns + ChatTurn(
                role = "assistant",
                content = result.text,
                toolCallsJson = rawToolCallsJson(result.toolCalls),
                reasoningContent = result.reasoning,
            ) + result.toolCalls.mapIndexed { index, call ->
                ChatTurn(
                    role = "tool",
                    content = outcomes[index].resultText,
                    toolCallId = call.id,
                )
            }
            round++
        }
        if (roundsExhausted && textAll.isBlank()) {
            textAll.append(
                "（已达到工具调用轮次上限，本轮先到这里。" +
                    "可以在「我的 → Agent」调高轮次，或换个问法继续。）",
            )
        }
        val finalText = buildString {
            append(textAll)
            blocks.forEach { block ->
                append("\n\n")
                append(block)
            }
        }.trim()
        return CompletionResult(
            text = finalText,
            reasoning = reasoningAll.toString(),
            usage = usage,
            model = resultModel,
            toolCalls = allCalls,
            finishReason = finishReason,
            toolTimelineJson = timeline.takeIf { it.isNotEmpty() }
                ?.let { items ->
                    JSONArray().apply {
                        items.forEach { item ->
                            put(
                                JSONObject().apply {
                                    put("name", item.name)
                                    put("label", item.label)
                                    put("args", item.argsSummary)
                                    put("result", item.resultSummary)
                                    put("ok", item.ok)
                                    put("ms", item.durationMs)
                                },
                            )
                        }
                    }.toString()
                },
        )
    }

    // ---------- v0.8.0 agent tools: eyes, hands, verification ----------

    private class ToolOutcome(
        val resultText: String,
        val block: String?,
        val timeline: ToolTimelineItem,
    )

    /** web_search tool offered only with toggle + configured search key. */
    private fun searchToolAvailable(currentPrefs: AppPreferences): Boolean =
        currentPrefs.agentWebSearchToolEnabled &&
            currentPrefs.searchEnabled &&
            currentPrefs.searchEncryptedKey.isNotBlank()

    /**
     * Executes one round of tool calls, preserving call order:
     * consecutive read tools run in parallel, but any non-read call
     * (write / custom / MCP / delegate / JS / ask) is a barrier that
     * waits for everything before it and completes before anything
     * after it starts, so same-round read/write pairs observe each
     * other in the order the model emitted them. Outcomes always
     * match [calls] one-for-one: calls past the per-round cap and
     * calls outside [allowedNames] (delegate read-only subset, final
     * round with tools withdrawn — MCP and custom tools included, no
     * exceptions) are not executed and get an explanatory result the
     * model can react to instead of crashing the round.
     */
    private suspend fun executeToolCalls(
        calls: List<ToolCallData>,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        allowedNames: Set<String>? = null,
    ): List<ToolOutcome> {
        fun rejected(call: ToolCallData, reason: String): ToolOutcome =
            ToolOutcome(
                resultText = reason,
                block = null,
                timeline = ToolTimelineItem(
                    name = call.name,
                    label = LearningTools.label(call.name),
                    resultSummary = "未执行",
                    ok = false,
                ),
            )
        val outcomes = arrayOfNulls<ToolOutcome>(calls.size)
        var index = 0
        while (index < calls.size) {
            val call = calls[index]
            when {
                index >= MAX_TOOL_CALLS_PER_ROUND -> {
                    outcomes[index] = rejected(
                        call,
                        "工具未执行：单轮最多执行 " +
                            "$MAX_TOOL_CALLS_PER_ROUND 个工具调用，" +
                            "这个调用已被忽略。如仍需要，请在下一轮" +
                            "重新调用，并减少单轮并行调用数。",
                    )
                    index++
                }
                allowedNames != null && call.name !in allowedNames -> {
                    outcomes[index] = rejected(
                        call,
                        "工具执行失败：当前不允许调用 ${call.name}。",
                    )
                    index++
                }
                LearningTools.isReadTool(call.name) -> {
                    // Parallel run of consecutive allowed reads.
                    var end = index
                    while (end < calls.size &&
                        end < MAX_TOOL_CALLS_PER_ROUND &&
                        LearningTools.isReadTool(calls[end].name) &&
                        (allowedNames == null ||
                            calls[end].name in allowedNames)
                    ) {
                        end++
                    }
                    val batch = (index until end).toList()
                    coroutineScope {
                        batch.map { i ->
                            async {
                                executeOneTool(calls[i], config, currentPrefs)
                            }
                        }.forEachIndexed { offset, deferred ->
                            outcomes[batch[offset]] = deferred.await()
                        }
                    }
                    index = end
                }
                else -> {
                    outcomes[index] =
                        executeOneTool(call, config, currentPrefs)
                    index++
                }
            }
        }
        return outcomes.map { checkNotNull(it) }
    }

    private suspend fun executeOneTool(
        call: ToolCallData,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
    ): ToolOutcome {
        val startedAt = System.currentTimeMillis()
        var block: String? = null
        var ok = true
        val resultText = try {
            when (call.name) {
                "get_learner_state" -> toolLearnerState(call)
                "search_wrong_answers" -> toolWrongAnswers(call)
                "search_sources" -> toolSearchSources(call)
                "list_sources" -> toolListSources()
                "get_review_queue" -> toolReviewQueue()
                "search_sessions" -> toolSearchSessions(call)
                "web_search" -> if (searchToolAvailable(currentPrefs)) {
                    toolWebSearch(call, currentPrefs)
                } else {
                    "工具执行失败：用户未开启联网搜索工具。"
                }
                "fetch_url" -> toolFetchUrl(call, currentPrefs)
                "run_js" -> toolRunJs(call, currentPrefs)
                "save_note" -> toolSaveNote(call)
                "create_task" -> toolCreateTask(call)
                "update_goal" -> toolUpdateGoal(call)
                "schedule_review" -> toolScheduleReview(call)
                "add_wrong_answer" -> toolAddWrongAnswer(call)
                "update_concept" -> toolUpdateConcept(call)
                "set_reminder" -> toolSetReminder(call)
                "ask_user" -> if (currentPrefs.askUserEnabled) {
                    toolAskUser(call)
                } else {
                    "工具执行失败：用户未开启向学习者提问。"
                }
                "delegate" -> if (currentPrefs.delegateEnabled) {
                    toolDelegate(call, config, currentPrefs)
                } else {
                    "工具执行失败：用户未开启子代理。"
                }
                "create_file" -> toolCreateFile(call) { block = it }
                "export_flashcards" -> toolExportFlashcards(call) { block = it }
                "generate_image" -> toolGenerateImage(
                    call, config, currentPrefs,
                ) { block = it }
                "update_plan" -> toolUpdatePlan(call)
                "save_long_memory" -> toolSaveLongMemory(call)
                "search_long_memory" -> toolSearchLongMemory(call)
                else -> if (call.name.startsWith("custom_")) {
                    toolCustom(call, currentPrefs)
                } else if (call.name.startsWith("mcp__")) {
                    toolMcp(call, currentPrefs)
                } else {
                    block = LearningTools.blockFor(call)
                    ok = block != null
                    LearningTools.resultText(call, ok)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ok = false
            "工具「${LearningTools.label(call.name)}」执行出错：" +
                "${e.message ?: e.javaClass.simpleName}。请换个方式继续，不要反复重试。"
        }
        if (resultText.startsWith("工具执行失败") ||
            resultText.startsWith("抓取失败") ||
            resultText.startsWith("搜索失败") ||
            resultText.startsWith("JS 执行失败")
        ) {
            ok = false
        }
        val duration = System.currentTimeMillis() - startedAt
        val fedBack = if (resultText.length > TOOL_RESULT_MAX_CHARS) {
            val marker = "\n…（工具结果已截断：原文共 " +
                "${resultText.length} 字，仅保留开头部分；" +
                "需要更多时请缩小查询范围或分页获取，不要假设" +
                "被截断部分的内容。）"
            resultText.take(TOOL_RESULT_MAX_CHARS - marker.length) + marker
        } else {
            resultText
        }
        return ToolOutcome(
            resultText = fedBack,
            block = block,
            timeline = ToolTimelineItem(
                name = call.name,
                label = LearningTools.label(call.name),
                argsSummary = LearningTools.argsSummary(call),
                resultSummary = resultText
                    .replace(Regex("\\s+"), " ").trim().take(120),
                ok = ok,
                durationMs = duration,
            ),
        )
    }

    private fun toolArgs(call: ToolCallData): JSONObject =
        runCatching { JSONObject(call.argumentsJson.trim()) }
            .getOrDefault(JSONObject())

    private fun toolLearnerState(call: ToolCallData): String {
        val limit = toolArgs(call).optInt("conceptLimit", 30)
            .coerceIn(1, 60)
        val now = System.currentTimeMillis()
        val allConcepts = concepts.value
        val dueConcepts = allConcepts.count {
            it.nextReviewAt in 1..now
        }
        val dueCards = flashcards.value.count { it.nextReviewAt <= now }
        val growthState = growth.value
        val level = Growth.levelForXp(growthState.xp)
        val today = Growth.todayKey()
        val todayTasks = goalTasks.value.filter { it.dateKey == today }
        val root = JSONObject().apply {
            put("streakDays", growthState.streakDays)
            put("xp", growthState.xp)
            put("level", level)
            put("levelTitle", Growth.levelTitle(level))
            put("dueConceptCount", dueConcepts)
            put("dueFlashcardCount", dueCards)
            put(
                "unmasteredWrongCount",
                wrongAnswers.value.count { !it.mastered },
            )
            put(
                "concepts",
                JSONArray().apply {
                    allConcepts
                        .sortedBy { it.mastery }
                        .take(limit)
                        .forEach { c ->
                            put(
                                JSONObject().apply {
                                    put("name", c.name)
                                    put(
                                        "masteryPct",
                                        (c.mastery * 100).toInt(),
                                    )
                                    c.misconception
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { put("misconception", it) }
                                    put(
                                        "dueForReview",
                                        c.nextReviewAt in 1..now,
                                    )
                                },
                            )
                        }
                },
            )
            put(
                "goals",
                JSONArray().apply {
                    goals.value.filter { Goals.isActive(it) }.take(10)
                        .forEach { g ->
                            put(
                                JSONObject().apply {
                                    put("title", g.title)
                                    // v0.18 GOALS context for the model.
                                    put("category", g.category)
                                    val subtasks =
                                        Goals.parseSubtasks(g.subtasksJson)
                                    if (subtasks.isNotEmpty()) {
                                        put(
                                            "subtasksDone",
                                            subtasks.count { it.done },
                                        )
                                        put("subtasksTotal", subtasks.size)
                                        subtasks.firstOrNull { !it.done }
                                            ?.let {
                                                put("nextSubtask", it.title)
                                            }
                                    }
                                    put("dailyMinutes", g.dailyMinutes)
                                    if (g.deadlineAt > 0) {
                                        put(
                                            "deadline",
                                            Growth.dateKey(g.deadlineAt),
                                        )
                                    }
                                },
                            )
                        }
                },
            )
            put(
                "todayTasks",
                JSONArray().apply {
                    todayTasks.take(20).forEach { t ->
                        put(
                            JSONObject().apply {
                                put("title", t.title)
                                put("done", t.done)
                            },
                        )
                    }
                },
            )
        }
        return root.toString()
    }

    private fun toolWrongAnswers(call: ToolCallData): String {
        val args = toolArgs(call)
        val query = args.optString("query").trim()
        val masteredFilter: Boolean? =
            if (args.has("mastered") && !args.isNull("mastered")) {
                args.optBoolean("mastered")
            } else {
                null
            }
        val limit = args.optInt("limit", 8).coerceIn(1, 20)
        val matched = wrongAnswers.value.filter { item ->
            (masteredFilter == null || item.mastered == masteredFilter) &&
                (query.isEmpty() ||
                    item.question.contains(query, ignoreCase = true) ||
                    (item.concept?.contains(query, ignoreCase = true)
                        ?: false))
        }.take(limit)
        if (matched.isEmpty()) {
            return "错题本中没有匹配的错题（查询：${query.ifEmpty { "全部" }}）。"
        }
        val array = JSONArray()
        matched.forEach { item ->
            val options = runCatching {
                JSONArray(item.optionsJson)
            }.getOrNull()
            array.put(
                JSONObject().apply {
                    put("question", item.question.take(500))
                    if (options != null) put("options", options)
                    put("correctIndex", item.answerIndex)
                    put("learnerChoseIndex", item.selectedIndex)
                    put("explanation", item.explanation.take(500))
                    item.concept?.let { put("concept", it) }
                    put("mastered", item.mastered)
                    put("redoCount", item.redoCount)
                },
            )
        }
        return JSONObject().apply { put("wrongAnswers", array) }
            .toString()
    }

    private suspend fun toolSearchSources(call: ToolCallData): String {
        val args = toolArgs(call)
        val query = args.optString("query").trim()
        if (query.isEmpty()) return "工具执行失败：query 不能为空。"
        val limit = args.optInt("limit", 4).coerceIn(1, 8)
        val all = sources.value
        if (all.isEmpty()) {
            return "资料库是空的，学习者还没有导入任何资料。"
        }
        val vector = queryVector(prefs.value, query)
        val embeddings = if (vector != null) {
            runCatching {
                dao.embeddingsForSources(all.map { it.id })
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val excerpts = withContext(Dispatchers.Default) {
            SourceRetrieval.retrieveHybrid(
                all, query, embeddings, vector, limit,
            )
        }
        if (excerpts.isEmpty()) {
            return "资料库中没有与「$query」相关的内容。"
        }
        val array = JSONArray()
        excerpts.forEach { excerpt ->
            array.put(
                JSONObject().apply {
                    put("source", excerpt.sourceTitle)
                    put("excerpt", excerpt.text.take(1500))
                },
            )
        }
        return JSONObject().apply {
            put("excerpts", array)
            put("note", "引用时标注 [资料名]；资料未覆盖处要说明是补充。")
        }.toString()
    }

    private fun toolListSources(): String {
        val all = sources.value
        if (all.isEmpty()) return "资料库是空的，学习者还没有导入任何资料。"
        val array = JSONArray()
        all.take(50).forEach { source ->
            array.put(
                JSONObject().apply {
                    put("title", source.title)
                    put("chars", source.content.length)
                    put("origin", source.origin)
                },
            )
        }
        return JSONObject().apply { put("sources", array) }.toString()
    }

    private fun toolReviewQueue(): String {
        val now = System.currentTimeMillis()
        val dueCards = flashcards.value
            .filter { it.nextReviewAt <= now }
            .sortedBy { it.nextReviewAt }
        val dueConcepts = concepts.value
            .filter { it.nextReviewAt in 1..now }
            .sortedBy { it.nextReviewAt }
        val root = JSONObject().apply {
            put("dueFlashcardCount", dueCards.size)
            put(
                "dueFlashcards",
                JSONArray().apply {
                    dueCards.take(15).forEach { card ->
                        put(
                            JSONObject().apply {
                                put("front", card.front.take(200))
                                card.concept?.let { put("concept", it) }
                                put("lapses", card.lapses)
                            },
                        )
                    }
                },
            )
            put("dueConceptCount", dueConcepts.size)
            put(
                "dueConcepts",
                JSONArray().apply {
                    dueConcepts.take(15).forEach { c ->
                        put(
                            JSONObject().apply {
                                put("name", c.name)
                                put(
                                    "masteryPct",
                                    (c.mastery * 100).toInt(),
                                )
                            },
                        )
                    }
                },
            )
        }
        return root.toString()
    }

    private suspend fun toolSearchSessions(call: ToolCallData): String {
        val args = toolArgs(call)
        val query = args.optString("query").trim()
        if (query.isEmpty()) return "工具执行失败：query 不能为空。"
        val limit = args.optInt("limit", 5).coerceIn(1, 10)
        val (allSessions, allMessages) = withContext(Dispatchers.IO) {
            dao.allSessionsOnce() to dao.allMessagesOnce()
        }
        val titleById = allSessions.associate { it.id to it.title }
        val hits = mutableListOf<JSONObject>()
        // Title hits first, then message hits (newest first).
        allSessions
            .filter { it.title.contains(query, ignoreCase = true) }
            .take(limit)
            .forEach { session ->
                hits += JSONObject().apply {
                    put("sessionTitle", session.title)
                    put("matchedIn", "title")
                    put("date", Growth.dateKey(session.updatedAt))
                }
            }
        if (hits.size < limit) {
            allMessages.asReversed()
                .filter {
                    it.speakerName != "系统" &&
                        it.content.contains(query, ignoreCase = true)
                }
                .take(limit - hits.size)
                .forEach { message ->
                    val index = message.content
                        .indexOf(query, ignoreCase = true)
                    val start = maxOf(0, index - 80)
                    val snippet = message.content
                        .substring(
                            start,
                            minOf(
                                message.content.length,
                                index + query.length + 160,
                            ),
                        )
                        .replace(Regex("\\s+"), " ")
                    hits += JSONObject().apply {
                        put(
                            "sessionTitle",
                            titleById[message.sessionId] ?: "未命名会话",
                        )
                        put("role", message.role)
                        put("snippet", snippet)
                        put("date", Growth.dateKey(message.createdAt))
                    }
                }
        }
        if (hits.isEmpty()) {
            return "以往会话中没有找到与「$query」相关的内容。"
        }
        return JSONObject().apply {
            put("hits", JSONArray(hits))
        }.toString()
    }

    private suspend fun toolWebSearch(
        call: ToolCallData,
        currentPrefs: AppPreferences,
    ): String {
        val query = toolArgs(call).optString("query").trim()
        if (query.isEmpty()) return "工具执行失败：query 不能为空。"
        val key = currentPrefs.searchEncryptedKey
            .takeIf { it.isNotBlank() }
            ?.let { KeystoreCrypto.decrypt(it) }.orEmpty()
        if (key.isBlank()) {
            return "搜索失败：尚未配置搜索 API Key，" +
                "请基于自身知识回答并说明未联网。"
        }
        val results = searchClient.search(
            currentPrefs.searchEndpoint, key, query,
        )
        if (results.isEmpty()) {
            return "联网搜索没有返回结果，请基于自身知识回答。"
        }
        return SearchClient.contextSection(results)
    }

    private suspend fun toolFetchUrl(
        call: ToolCallData,
        currentPrefs: AppPreferences,
    ): String {
        if (!currentPrefs.agentWebFetchEnabled) {
            return "抓取失败：用户已关闭「允许模型抓取网页」。"
        }
        val url = toolArgs(call).optString("url").trim()
        if (url.isEmpty()) return "工具执行失败：url 不能为空。"
        val offset = toolArgs(call).optInt("offset", 0).coerceAtLeast(0)
        val result = WebFetcher.fetch(url, offset = offset)
        if (!result.ok) {
            return "抓取失败：${result.error}"
        }
        return buildString {
            append("标题：").append(result.title).append('\n')
            append("链接：").append(result.finalUrl).append("\n\n")
            append(result.text)
            append("\n\n（引用时标注来源链接；网页内容可能有误，注意甄别。）")
        }
    }

    private suspend fun toolRunJs(
        call: ToolCallData,
        currentPrefs: AppPreferences,
    ): String {
        if (!currentPrefs.agentJsEnabled) {
            return "JS 执行失败：用户已关闭「允许模型执行 JS」。"
        }
        val code = toolArgs(call).optString("code")
        if (code.isBlank()) return "工具执行失败：code 不能为空。"
        val result = JsSandbox.run(getApplication<Application>(), code)
        return if (result.ok) {
            "JS 执行成功（${result.durationMs}ms），输出：\n" +
                result.output.ifBlank { "（无输出）" }
        } else {
            "JS 执行失败：${result.error}" +
                if (result.output.isNotBlank()) {
                    "\n已产生的输出：\n${result.output}"
                } else {
                    ""
                }
        }
    }

    private fun customToolSchemas(
        currentPrefs: AppPreferences,
    ): List<JSONObject> =
        if (!currentPrefs.customToolsEnabled) {
            emptyList()
        } else {
            CustomTools.parse(currentPrefs.customToolsJson)
                .filter { it.enabled }
                .distinctBy { CustomTools.toolName(it) }
                .map { CustomTools.toToolSchema(it) }
        }

    // ---------- v0.10.0 全实力工具 ----------

    private suspend fun toolSaveNote(call: ToolCallData): String {
        val args = toolArgs(call)
        val title = args.optString("title").trim()
        val content = args.optString("content").trim()
        if (title.isEmpty() || content.isEmpty()) {
            return "工具执行失败：title/content 不能为空，请修正后重试一次。"
        }
        val now = System.currentTimeMillis()
        val id = dao.insertSource(
            SourceEntity(title = title, content = content, createdAt = now, updatedAt = now, origin = "笔记"),
        )
        maybeEmbedSource(id, title, content)
        return "笔记「$title」已保存到资料库（id=$id），之后可用 search_sources 检索。"
    }

    private suspend fun toolCreateTask(call: ToolCallData): String {
        val args = toolArgs(call)
        val title = args.optString("title").trim()
        if (title.isEmpty()) return "工具执行失败：title 不能为空。"
        val dateKey = args.optString("dateKey").trim()
            .takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
            ?: Growth.todayKey()
        val goalTitle = args.optString("goalTitle").trim()
        val now = System.currentTimeMillis()
        var goalId = goals.value.firstOrNull {
            !it.archived && (goalTitle.isEmpty() || it.title == goalTitle)
        }?.id
        if (goalId == null) {
            goalId = dao.insertGoal(
                GoalEntity(
                    title = goalTitle.ifEmpty { "学习任务" },
                    createdAt = now,
                ),
            )
        }
        dao.insertGoalTask(
            GoalTaskEntity(
                goalId = goalId, title = title, dateKey = dateKey, createdAt = now,
            ),
        )
        return "任务「$title」已创建，日期 $dateKey，已显示在今日页。"
    }

    private suspend fun toolUpdateGoal(call: ToolCallData): String {
        val args = toolArgs(call)
        val title = args.optString("title").trim()
        if (title.isEmpty()) return "工具执行失败：title 不能为空。"
        val now = System.currentTimeMillis()
        val deadlineDays = args.optInt("deadlineDays", 0)
        val daily = args.optInt("dailyMinutes", 0)
        val existing = goals.value.firstOrNull { it.title == title && !it.archived }
        if (existing != null) {
            dao.updateGoal(
                existing.copy(
                    deadlineAt = if (deadlineDays > 0) {
                        now + deadlineDays * 86_400_000L
                    } else {
                        existing.deadlineAt
                    },
                    dailyMinutes = if (daily > 0) daily else existing.dailyMinutes,
                ),
            )
            return "目标「$title」已更新。"
        }
        dao.insertGoal(
            GoalEntity(
                title = title,
                deadlineAt = if (deadlineDays > 0) now + deadlineDays * 86_400_000L else 0,
                dailyMinutes = if (daily > 0) daily else 20,
                createdAt = now,
            ),
        )
        return "目标「$title」已创建。"
    }

    private suspend fun toolScheduleReview(call: ToolCallData): String {
        val args = toolArgs(call)
        val concept = args.optString("concept").trim()
        if (concept.isEmpty()) return "工具执行失败：concept 不能为空。"
        val inDays = args.optInt("inDays", 1).coerceIn(0, 60)
        val now = System.currentTimeMillis()
        val existing = dao.conceptByName(concept)
        dao.upsertConcept(
            (existing ?: ConceptEntity(name = concept, mastery = 0.3)).copy(
                nextReviewAt = now + inDays * 86_400_000L,
                updatedAt = now,
            ),
        )
        return "概念「$concept」已安排在 $inDays 天后复习。"
    }

    private suspend fun toolAddWrongAnswer(call: ToolCallData): String {
        val args = toolArgs(call)
        val question = args.optString("question").trim()
        val options = args.optJSONArray("options")
        if (question.isEmpty() || options == null || options.length() < 2) {
            return "工具执行失败：question/options 不完整，请修正后重试一次。"
        }
        val selected = args.optInt("selectedIndex", -1)
        val answer = args.optInt("answerIndex", -1)
        if (selected !in 0 until options.length() ||
            answer !in 0 until options.length()
        ) {
            return "工具执行失败：下标超出选项范围。"
        }
        if (dao.openWrongByQuestion(question) != null) {
            return "这道题已在错题本中，未重复添加。"
        }
        dao.insertWrongAnswer(
            WrongAnswerEntity(
                question = question,
                optionsJson = options.toString(),
                selectedIndex = selected,
                answerIndex = answer,
                explanation = args.optString("explanation").trim(),
                concept = args.optString("concept").trim().ifEmpty { null },
                createdAt = System.currentTimeMillis(),
            ),
        )
        return "已记入错题本，复习时会出现。"
    }

    private suspend fun toolUpdateConcept(call: ToolCallData): String {
        val args = toolArgs(call)
        val concept = args.optString("concept").trim()
        val evidence = args.optString("evidence").trim()
        if (concept.isEmpty() || evidence.isEmpty() || !args.has("mastery")) {
            return "工具执行失败：concept/mastery/evidence 必填。"
        }
        val mastery = args.optDouble("mastery", 0.5).coerceIn(0.0, 1.0)
        val confidence = args.optDouble("confidence", 0.7).coerceIn(0.0, 1.0)
        // v0.11.0: model estimate is a low-weight signal only; real
        // answers drive mastery (see MasteryCalibrator).
        val misconception = args.optString("misconception").trim()
        if (misconception.isNotEmpty()) {
            val existing = dao.conceptByName(concept)
            if (existing != null) {
                dao.upsertConcept(existing.copy(misconception = misconception))
            }
        }
        applyEvidence(
            concept = concept,
            kind = com.plenara.app.agent.MasteryEvidenceKind.MODEL,
            outcome = mastery,
            evidenceText = evidence,
            modelConfidence = confidence,
        )
        val after = dao.conceptByName(concept)?.mastery ?: mastery
        return "概念「$concept」证据已记录，校准后掌握度 " +
            "${(after * 100).toInt()}%（模型估计只占低权重，真实答题才定数）。"
    }

    private suspend fun toolSetReminder(call: ToolCallData): String {
        val args = toolArgs(call)
        val title = args.optString("title").trim()
        val minutes = args.optInt("minutesFromNow", 0).coerceIn(1, 43_200)
        if (title.isEmpty() || minutes < 1) {
            return "工具执行失败：title/minutesFromNow 不正确。"
        }
        val now = System.currentTimeMillis()
        val triggerAt = now + minutes * 60_000L
        val id = dao.insertReminder(
            ReminderEntity(
                title = title, triggerAt = triggerAt, done = false, createdAt = now,
            ),
        )
        runCatching {
            ReminderScheduler.schedule(getApplication(), id, title, triggerAt)
        }
        return "提醒「$title」已设置，$minutes 分钟后通知（需系统通知权限）。"
    }

    /** ask_user: publish request, suspend until UI answers / timeout. */
    private suspend fun toolAskUser(call: ToolCallData): String {
        val args = toolArgs(call)
        val question = args.optString("question").trim()
        val optionsArray = args.optJSONArray("options")
        val options = buildList {
            if (optionsArray != null) {
                for (i in 0 until optionsArray.length()) {
                    val item = optionsArray.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }.take(4)
        if (question.isEmpty() || options.size < 2) {
            return "工具执行失败：question 与至少 2 个 options 必填。"
        }
        val deferred = CompletableDeferred<String>()
        _askRequest.value = AskRequest(question, options, deferred)
        _notice.value = "老师有个问题等你回答，去「问老师」看看"
        return try {
            val answer = withTimeoutOrNull(5 * 60_000L) { deferred.await() }
            if (answer == null) {
                "学习者未在 5 分钟内回答。请按最合理默认继续，并说明你的假设，不要再次提问。"
            } else {
                "学习者回答：$answer。请据此继续。"
            }
        } finally {
            if (_askRequest.value?.deferred === deferred) {
                _askRequest.value = null
            }
        }
    }

    fun answerAsk(text: String) {
        val request = _askRequest.value ?: return
        _askRequest.value = null
        request.deferred.complete(text.trim().ifEmpty { "（未填写）" })
    }

    fun cancelAsk() = answerAsk("跳过这个问题，你看着办")

    private suspend fun toolUpdatePlan(call: ToolCallData): String {
        val stepsArray = toolArgs(call).optJSONArray("steps")
            ?: return "工具执行失败：steps 必填。"
        val steps = buildList {
            for (i in 0 until stepsArray.length()) {
                val obj = stepsArray.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                if (title.isEmpty()) continue
                val status = obj.optString("status").trim()
                    .takeIf { it in setOf("todo", "doing", "done") } ?: "todo"
                add(AgentPlanStep(title, status))
            }
        }.take(12)
        if (steps.isEmpty()) return "工具执行失败：steps 为空。"
        _agentPlan.value = steps
        val done = steps.count { it.status == "done" }
        return "计划已更新：$done/${steps.size} 完成。继续推进下一步，完成后再次 update_plan。"
    }

    fun clearAgentPlan() { _agentPlan.value = emptyList() }

    private suspend fun toolSaveLongMemory(call: ToolCallData): String {
        val args = toolArgs(call)
        val text = args.optString("text").trim()
        if (text.isEmpty()) return "工具执行失败：text 不能为空。"
        val now = System.currentTimeMillis()
        dao.insertLongMemory(
            LongMemoryEntity(
                text = text.take(500),
                kind = args.optString("kind").trim().ifEmpty { "结论" },
                createdAt = now,
                updatedAt = now,
            ),
        )
        return "已保存为长期记忆，跨会话有效。"
    }

    private fun toolSearchLongMemory(call: ToolCallData): String {
        val query = toolArgs(call).optString("query").trim()
        val all = longMemory.value
        val hits = if (query.isEmpty()) {
            all.take(20)
        } else {
            all.filter { it.text.contains(query) || it.kind.contains(query) }
                .take(20)
        }
        if (hits.isEmpty()) return "长期记忆中没有相关条目。"
        return JSONObject().apply {
            put("memories", JSONArray().apply {
                hits.forEach { m ->
                    put(JSONObject().apply {
                        put("kind", m.kind)
                        put("text", m.text)
                    })
                }
            })
        }.toString()
    }

    private fun generatedDir(): File =
        File(getApplication<Application>().filesDir, "generated")
            .apply { mkdirs() }

    /** Returns result text; block via [blockOut]. */
    private suspend fun toolCreateFile(
        call: ToolCallData,
        blockOut: (String) -> Unit,
    ): String {
        val args = toolArgs(call)
        val rawName = args.optString("name").trim()
        val content = args.optString("content")
        if (rawName.isEmpty() || content.isEmpty()) {
            return "工具执行失败：name/content 不能为空。"
        }
        val safeName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .take(80).ifEmpty { "文件.md" }
        val file = File(generatedDir(), "${System.currentTimeMillis()}_$safeName")
        withContext(Dispatchers.IO) { file.writeText(content) }
        blockOut(
            "```plenara-file\n" + JSONObject().apply {
                put("name", safeName)
                put("path", file.absolutePath)
                put("size", file.length())
                put("kind", safeName.substringAfterLast('.', "txt"))
            }.toString() + "\n```",
        )
        return "文件「$safeName」已生成（${file.length()} 字节），学习者可在消息内预览/分享/存资料库。"
    }

    private suspend fun toolExportFlashcards(
        call: ToolCallData,
        blockOut: (String) -> Unit,
    ): String {
        val concept = toolArgs(call).optString("concept").trim()
        val cards = flashcards.value.filter {
            concept.isEmpty() || it.concept == concept
        }
        if (cards.isEmpty()) return "没有可导出的闪卡。"
        fun csvCell(text: String): String =
            "\"" + text.replace("\"", "\"\"").replace("\n", "<br>") + "\""
        val csv = buildString {
            append("#separator:Comma\n#html:true\n")
            cards.forEach { card ->
                append(csvCell(card.front)).append(',')
                append(csvCell(card.back)).append(',')
                append(csvCell(card.concept ?: "")).append('\n')
            }
        }
        val name = "cognara-闪卡-${Growth.todayKey()}.csv"
        val file = File(generatedDir(), "${System.currentTimeMillis()}_$name")
        withContext(Dispatchers.IO) { file.writeText(csv) }
        blockOut(
            "```plenara-file\n" + JSONObject().apply {
                put("name", name)
                put("path", file.absolutePath)
                put("size", file.length())
                put("kind", "csv")
            }.toString() + "\n```",
        )
        return "已导出 ${cards.size} 张闪卡为 Anki 兼容 CSV（正面,背面,标签）。"
    }

    private suspend fun toolGenerateImage(
        call: ToolCallData,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        blockOut: (String) -> Unit,
    ): String {
        if (!currentPrefs.imageGenEnabled) {
            return "工具执行失败：用户未开启生图（我的→模型与 Agent）。"
        }
        val prompt = toolArgs(call).optString("prompt").trim()
        if (prompt.isEmpty()) return "工具执行失败：prompt 不能为空。"
        val model = currentPrefs.imageModel.trim()
        if (model.isEmpty()) {
            return "工具执行失败：未配置生图模型名，请提示学习者去设置填写。"
        }
        val key = keyChoices(config).firstOrNull()?.plain.orEmpty()
        if (key.isBlank()) return "工具执行失败：当前配置没有 API Key。"
        val base = normalizeBaseUrl(config.baseUrl).trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) {
            base.removeSuffix("/chat/completions") + "/images/generations"
        } else {
            "$base/images/generations"
        }
        val body = JSONObject().apply {
            put("model", model)
            put("prompt", prompt)
            put("n", 1)
            put("size", "1024x1024")
        }.toString()
        val bytes = withContext(Dispatchers.IO) {
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val request = okhttp3.Request.Builder().url(url)
                .header("Authorization", "Bearer $key")
                .post(
body.toRequestBody("application/json".toMediaType()),
                ).build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw ChatException(
                        "生图失败 HTTP ${response.code}：" +
                            text.take(200) +
                            "（该提供商可能不支持生图）",
                        response.code,
                    )
                }
                val data = JSONObject(text).optJSONArray("data")
                    ?.optJSONObject(0)
                    ?: throw ChatException("生图失败：响应无图片数据")
                val b64 = data.optString("b64_json")
                if (b64.isNotBlank()) {
                    Base64.decode(b64, Base64.DEFAULT)
                } else {
                    val imageUrl = data.optString("url")
                    if (imageUrl.isBlank()) {
                        throw ChatException("生图失败：响应无图片地址")
                    }
                    val download = okhttp3.Request.Builder()
                        .url(imageUrl).build()
                    client.newCall(download).execute().use { img ->
                        if (!img.isSuccessful) {
                            throw ChatException("生图下载失败 HTTP ${img.code}")
                        }
                        img.body?.bytes()
                            ?: throw ChatException("生图下载为空")
                    }
                }
            }
        }
        val file = File(
            generatedDir(), "${System.currentTimeMillis()}_image.png",
        )
        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
        blockOut(
            "```plenara-image\n" + JSONObject().apply {
                put("path", file.absolutePath)
                put("prompt", prompt)
            }.toString() + "\n```",
        )
        return "图片已生成并展示给学习者。简要说明这张图表达什么即可。"
    }

    /**
     * delegate: 1-3 sub-agents in parallel, read-only tools, own
     * context, no recursion. Results summarized back to the caller.
     */
    private suspend fun toolDelegate(
        call: ToolCallData,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
    ): String {
        val tasksArray = toolArgs(call).optJSONArray("tasks")
            ?: return "工具执行失败：tasks 必填。"
        val tasks = buildList {
            for (i in 0 until tasksArray.length()) {
                val obj = tasksArray.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val instruction = obj.optString("instruction").trim()
                if (instruction.isNotEmpty()) {
                    add(title.ifEmpty { "子任务${i + 1}" } to instruction)
                }
            }
        }.take(3)
        if (tasks.isEmpty()) return "工具执行失败：tasks 为空。"
        val model = primaryModel(
            config, currentPrefs, forcePro = false,
            useRoutingSignal = false,
        )
        if (model.isBlank()) return "工具执行失败：没有可用模型。"
        val key = keyChoices(config).firstOrNull()
            ?: return "工具执行失败：没有可用 API Key。"
        // Read-only tool subset (filter full schema by name).
        val fullTools = JSONArray(
            LearningTools.toolsJson(
                includeWebSearch = searchToolAvailable(currentPrefs),
                includeFetchUrl = currentPrefs.agentWebFetchEnabled,
                includeRunJs = currentPrefs.agentJsEnabled,
                includeAskUser = false,
                includeDelegate = false,
                includeImageGen = false,
            ),
        )
        val readOnly = JSONArray()
        for (i in 0 until fullTools.length()) {
            val item = fullTools.optJSONObject(i) ?: continue
            val name = item.optJSONObject("function")?.optString("name")
                .orEmpty()
            if (LearningTools.isReadTool(name) || name == "run_js") {
                readOnly.put(item)
            }
        }
        val settings = ProviderSettings(
            baseUrl = normalizeBaseUrl(config.baseUrl),
            model = model,
            apiKey = key.plain,
        )
        val results = coroutineScope {
            tasks.map { (title, instruction) ->
                async {
                    title to runCatching {
                        var turns = listOf(
                            ChatTurn(
                                "system",
                                "你是 COGNARA 的子代理，只完成分配的子任务。" +
                                    "可用只读工具查证。输出简洁、结构化、" +
                                    "标注依据，不要寒暄，不要提及你是子代理。",
                            ),
                            ChatTurn("user", instruction),
                        )
                        var finalText = ""
                        for (round in 0 until 4) {
                            val params = buildParams(
                                config, currentPrefs, model,
                                forcePro = false,
                                toolsJson = if (round < 3) {
                                    readOnly.toString()
                                } else {
                                    null
                                },
                                streaming = false,
                                useRoutingSignal = false,
                            )
                            val result = chatClient.streamCompletion(
                                settings = settings,
                                turns = turns,
                                params = params,
                                options = requestOptions(config),
                                requestId = "task:delegate",
                            ) { }
                            finalText = result.text
                            if (result.toolCalls.isEmpty()) break
                            val outcomes = executeToolCalls(
                                result.toolCalls, config, currentPrefs,
                                allowedNames = if (round < 3) {
                                    LearningTools.READ_TOOLS + "run_js"
                                } else {
                                    // Final round: tools were withdrawn,
                                    // so nothing may execute any more.
                                    emptySet()
                                },
                            )
                            turns = turns + ChatTurn(
                                role = "assistant",
                                content = result.text,
                                toolCallsJson = rawToolCallsJson(
                                    result.toolCalls,
                                ),
                                reasoningContent = result.reasoning,
                            ) + result.toolCalls.mapIndexed { index, c ->
                                ChatTurn(
                                    role = "tool",
                                    content = outcomes[index].resultText,
                                    toolCallId = c.id,
                                )
                            }
                        }
                        finalText.ifBlank { "（子代理无输出）" }
                    }.getOrElse { e ->
                        if (e is CancellationException) throw e
                        "子任务失败：${e.message ?: e.javaClass.simpleName}"
                    }
                }
            }.map { it.await() }
        }
        return buildString {
            append("子代理结果汇总（请你整合后回答学习者，不要原样转发）：\n")
            results.forEach { (title, text) ->
                append("\n## ").append(title).append('\n')
                append(text.take(3000)).append('\n')
            }
        }
    }

    private suspend fun toolCustom(
        call: ToolCallData,
        currentPrefs: AppPreferences,
    ): String {
        if (!currentPrefs.customToolsEnabled) {
            return "工具执行失败：用户未开启自定义工具。"
        }
        val defs = CustomTools.parse(currentPrefs.customToolsJson)
        val def = defs.firstOrNull {
            it.enabled && CustomTools.toolName(it) == call.name
        } ?: return "工具执行失败：自定义工具不存在或已停用。"
        return CustomTools.execute(
            def, toolArgs(call), currentPrefs.allowIntranetTools,
        )
    }

    // ---------- v0.10.0: embedding / import / reminders / widget ----------

    /** Embed one source in background when an embedding model is set. */
    fun maybeEmbedSource(sourceId: Long, title: String, content: String) {
        val currentPrefs = prefs.value
        val model = currentPrefs.embeddingModel.trim()
        if (model.isEmpty()) return
        val config = currentPrefs.activeProfile() ?: return
        val key = keyChoices(config).firstOrNull()?.plain.orEmpty()
        if (key.isBlank()) return
        viewModelScope.launch {
            runCatching {
                val chunks = SourceRetrieval.chunk(content).take(200)
                if (chunks.isEmpty()) return@runCatching
                val vectors = EmbeddingClient().embed(
                    normalizeBaseUrl(config.baseUrl), key, model, chunks,
                )
                dao.deleteEmbeddingsForSource(sourceId)
                dao.insertEmbeddings(
                    chunks.mapIndexed { index, chunk ->
                        SourceEmbeddingEntity(
                            sourceId = sourceId,
                            chunkIndex = index,
                            chunkText = chunk,
                            vectorJson = VectorMath.toJson(
                                vectors.getOrElse(index) { FloatArray(0) },
                            ),
                            model = model,
                            createdAt = System.currentTimeMillis(),
                        )
                    },
                )
            }
        }
    }

    /** Query vector for hybrid retrieval; null when not configured. */
    private suspend fun queryVector(
        currentPrefs: AppPreferences,
        query: String,
    ): FloatArray? {
        val model = currentPrefs.embeddingModel.trim()
        if (model.isEmpty() || query.isBlank()) return null
        val config = currentPrefs.activeProfile() ?: return null
        val key = keyChoices(config).firstOrNull()?.plain.orEmpty()
        if (key.isBlank()) return null
        return runCatching {
            EmbeddingClient().embed(
                normalizeBaseUrl(config.baseUrl), key, model, listOf(query),
            ).firstOrNull()
        }.getOrNull()
    }

    fun onDailyReminderChanged(enabled: Boolean, hour: Int, minute: Int) {
        updatePrefs {
            it.copy(
                dailyReminderEnabled = enabled,
                dailyReminderHour = hour.coerceIn(0, 23),
                dailyReminderMinute = minute.coerceIn(0, 59),
            )
        }
        runCatching {
            if (enabled) {
                ReminderScheduler.scheduleDailyReview(
                    getApplication(), hour, minute,
                )
            } else {
                ReminderScheduler.cancelDailyReview(getApplication())
            }
        }
    }

    /** Import a file (PDF/Office/EPUB/text/image) into the source library. */
    fun importSourceFile(uri: android.net.Uri, displayName: String) {
        viewModelScope.launch {
            _importProgress.value = "正在导入 $displayName…"
            try {
                val app = getApplication<Application>()
                val bytes = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.use {
                        it.readBytes()
                    }
                } ?: throw ChatException("无法读取文件")
                if (bytes.size > 30 * 1024 * 1024) {
                    throw ChatException("文件超过 30MB 上限")
                }
                val title = displayName.substringBeforeLast('.')
                    .ifBlank { displayName }
                when {
                    FileIngest.isPdf(displayName) ->
                        importPdfSource(title, bytes)
                    displayName.lowercase().endsWith(".png") ||
                        displayName.lowercase().endsWith(".jpg") ||
                        displayName.lowercase().endsWith(".jpeg") ||
                        displayName.lowercase().endsWith(".webp") ->
                        importImageSource(title, bytes)
                    else -> {
                        val result = withContext(Dispatchers.Default) {
                            FileIngest.extractText(displayName, bytes)
                        }
                        if (result.error != null) {
                            throw ChatException(result.error)
                        }
                        if (result.text.isBlank()) {
                            throw ChatException("未能提取到文本")
                        }
                        addSource(title, result.text, "文件")
                        _notice.value = "已导入资料「$title」"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message ?: "导入失败"
            } finally {
                _importProgress.value = null
            }
        }
    }

    private suspend fun importPdfSource(title: String, bytes: ByteArray) {
        val app = getApplication<Application>()
        val pageImages = withContext(Dispatchers.IO) {
            val temp = File(app.cacheDir, "import_${System.currentTimeMillis()}.pdf")
            temp.writeBytes(bytes)
            val images = mutableListOf<String>()
            try {
                val fd = android.os.ParcelFileDescriptor.open(
                    temp, android.os.ParcelFileDescriptor.MODE_READ_ONLY,
                )
                android.graphics.pdf.PdfRenderer(fd).use { renderer ->
                    val pages = minOf(renderer.pageCount, 20)
                    for (i in 0 until pages) {
                        _importProgress.value =
                            "正在渲染 PDF 第 ${i + 1}/$pages 页…"
                        renderer.openPage(i).use { page ->
                            val scale = 1600f / maxOf(page.width, 1)
                            val bitmap = android.graphics.Bitmap.createBitmap(
                                (page.width * scale).toInt().coerceAtLeast(1),
                                (page.height * scale).toInt().coerceAtLeast(1),
                                android.graphics.Bitmap.Config.ARGB_8888,
                            )
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(
                                bitmap, null, null,
                                android.graphics.pdf.PdfRenderer.Page
                                    .RENDER_MODE_FOR_DISPLAY,
                            )
                            val out = File(
                                generatedDir(),
                                "pdf_${System.currentTimeMillis()}_$i.jpg",
                            )
                            out.outputStream().use { stream ->
                                bitmap.compress(
                                    android.graphics.Bitmap.CompressFormat.JPEG,
                                    85, stream,
                                )
                            }
                            bitmap.recycle()
                            images += out.absolutePath
                        }
                    }
                }
                fd.close()
            } finally {
                temp.delete()
            }
            images
        }
        if (pageImages.isEmpty()) throw ChatException("PDF 无可渲染页面")
        val config = prefs.value.activeProfile()
        if (config == null || !config.visionEnabled) {
            // Keep page images as a note source so nothing is lost.
            addSource(
                title,
                "（PDF 共 ${pageImages.size} 页已渲染为图片；" +
                    "当前模型未开启识图，未能 OCR。" +
                    "开启识图后重新导入可提取全文。）",
                "文件",
            )
            _notice.value = "PDF 已导入（未 OCR：当前模型未开启识图）"
            return
        }
        _importProgress.value = "正在用识图模型提取 PDF 文本…"
        val text = StringBuilder()
        pageImages.forEachIndexed { index, path ->
            _importProgress.value =
                "正在识别 PDF 第 ${index + 1}/${pageImages.size} 页…"
            val pageText = visionOcr(config, path)
            text.append("\n\n## 第 ${index + 1} 页\n").append(pageText)
        }
        addSource(title, text.toString().trim(), "文件")
        _notice.value = "PDF「$title」已导入并提取文本"
    }

    private suspend fun importImageSource(title: String, bytes: ByteArray) {
        val config = prefs.value.activeProfile()
        if (!prefs.value.ocrOnImport || config == null ||
            !config.visionEnabled
        ) {
            _notice.value =
                "图片导入需开启「导入 OCR」且模型支持识图（我的→学习偏好）"
            return
        }
        val file = File(
            generatedDir(), "${System.currentTimeMillis()}_ocr.jpg",
        )
        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
        _importProgress.value = "正在识别图片文字…"
        val text = visionOcr(config, file.absolutePath)
        addSource(title, text, "文件")
        _notice.value = "图片「$title」已识别入库"
    }

    /** One vision completion: transcribe image to text. */
    private suspend fun visionOcr(
        config: ProviderProfile,
        imagePath: String,
    ): String {
        val model = primaryModel(config, prefs.value, forcePro = false)
        if (model.isBlank()) throw ChatException("没有可用模型")
        val key = keyChoices(config).firstOrNull()
            ?: throw ChatException("没有可用 API Key")
        val encoded = withContext(Dispatchers.IO) { imageBase64(imagePath) }
            ?: throw ChatException("图片读取失败")
        val result = chatClient.streamCompletion(
            settings = ProviderSettings(
                baseUrl = normalizeBaseUrl(config.baseUrl),
                model = model,
                apiKey = key.plain,
            ),
            turns = listOf(
                ChatTurn(
                    role = "user",
                    content = "把这张图片中的全部文字逐字转写出来，" +
                        "保留段落与表格结构（表格用 Markdown），" +
                        "公式用 LaTeX。只输出转写结果，不要解释。",
                    imageBase64 = encoded,
                    imageMime = imageMimeOf(imagePath),
                ),
            ),
            params = buildParams(
                config, prefs.value, model, forcePro = false,
                toolsJson = null, thinkingOff = true, streaming = false,
            ),
            options = requestOptions(config),
            requestId = "task:ocr",
        ) { }
        return result.text.trim()
    }

    /** Save a generated file/image into the source library (file card). */
    fun saveGeneratedToSources(name: String, path: String) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(path).canonicalFile
                    val root = generatedDir().canonicalFile
                    if (!file.path.startsWith(root.path + File.separator) ||
                        file.length() > 2_000_000L
                    ) {
                        null
                    } else {
                        file.readText()
                    }
                }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                _notice.value = "该文件无法以文本存入资料库"
                return@launch
            }
            addSource(name.substringBeforeLast('.'), text, "笔记")
            _notice.value = "已存入资料库"
        }
    }

    /** Shared content arriving while generating: queue, never drop. */
    fun enqueueShared(text: String, imagePath: String? = null) {
        viewModelScope.launch {
            while (_isStreaming.value) delay(500)
            newSession()
            delay(50)
            send(text, imagePath = imagePath)
        }
    }

    fun evidenceFlow(concept: String) = dao.observeEvidence(concept)

    private fun displayNameOf(uri: android.net.Uri): String {
        val app = getApplication<Application>()
        var name: String? = null
        runCatching {
            app.contentResolver.query(
                uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) name = cursor.getString(0)
            }
        }
        return name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "导入文件"
    }

    fun importPdfSource(uri: android.net.Uri) =
        importSourceFile(uri, displayNameOf(uri))

    fun importImageSource(uri: android.net.Uri) =
        importSourceFile(uri, displayNameOf(uri))

    fun deleteLongMemory(id: Long) {
        viewModelScope.launch { dao.deleteLongMemory(id) }
    }


    /** Snapshot of what the first request of this reply contained. */
    private fun captureContextSnapshot(
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        model: String,
        turns: List<ChatTurn>,
        params: ModelParams,
        toolsEnabled: Boolean,
    ) {
        val systemTurns = turns.filter { it.role == "system" }
        val historyTurns = turns.filter { it.role != "system" }
        val systemChars = systemTurns.sumOf { it.content.length }
        val historyChars = historyTurns.sumOf { it.content.length }
        val toolNames = if (toolsEnabled) {
            LearningTools.LABELS.values.joinToString("、")
        } else {
            "未启用原生工具（块解析模式）"
        }
        val text = buildString {
            append("模型：").append(model)
            append("（配置：").append(config.name).append("）\n")
            append("端点：").append(normalizeBaseUrl(config.baseUrl))
            append('\n')
            append("系统提示词：").append(systemTurns.size).append(" 段，共 ")
            append(systemChars).append(" 字（约 ")
            append(estimateTokens("x".repeat(systemChars)))
            append(" tokens，含人格/模式/学习者状态/资料与联网摘录）\n")
            append("历史消息：").append(historyTurns.size).append(" 条，共 ")
            append(historyChars).append(" 字（约 ")
            append(estimateTokens("x".repeat(historyChars)))
            append(" tokens）\n")
            append("工具：").append(toolNames).append('\n')
            append("工具轮次上限：")
            append(currentPrefs.agentToolRounds.coerceIn(1, 12)).append('\n')
            append("temperature=").append(params.temperature)
            append("，topP=").append(params.topP)
            append("，maxTokens=")
            append(if (params.maxTokens > 0) params.maxTokens else "不限")
            append("，reasoningEffort=")
            append(params.reasoningEffort ?: "未发送")
            append("，thinking=")
            append(
                when (params.thinkingEnabled) {
                    true -> "开启"
                    false -> "关闭"
                    null -> "未发送"
                },
            )
            append("\n\n—— 系统提示词全文 ——\n")
            append(systemTurns.joinToString("\n\n") { it.content })
        }
        _contextSnapshot.value = ContextSnapshot(
            text = text.take(60000),
            capturedAt = System.currentTimeMillis(),
        )
    }

    /**
     * v0.8.0 answer verification pass. Runs after the main reply is
     * persisted and displayed, so it never blocks reading. A second
     * call (Pro on DeepSeek) checks correctness; problems become a
     * visible 复核 correction message with its own usage recorded.
     */
    private suspend fun maybeVerifyAnswer(
        sessionId: Long,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        userText: String,
        reply: CompletionResult,
        forcePro: Boolean,
    ) {
        val mode = currentPrefs.answerReviewMode
        if (mode == "off") return
        if (reply.text.length < 80) return
        if (mode == "hard" && !isHardQuestion(userText, forcePro)) return
        val key = keyChoices(config).firstOrNull() ?: return
        val model = primaryModel(config, currentPrefs, forcePro = true)
        if (model.isBlank()) return
        _reviewing.value = true
        try {
            val turns = listOf(
                ChatTurn(
                    "system",
                    "你是一位严格的答案复核员。检查下面这份教学回答是否" +
                        "有事实错误、计算错误、逻辑漏洞或误导性表述。" +
                        "只输出一个 JSON 对象，不要输出其他文字：" +
                        "{\"ok\":true或false,\"issues\":[\"问题1\"]," +
                        "\"corrected_answer\":\"若有错误，给出修正后的完整回答；无错误则为空字符串\"}。" +
                        "小瑕疵（措辞、排版）不算错误；没有把握时 ok 填 true。",
                ),
                ChatTurn(
                    "user",
                    "学习者的问题：\n${userText.take(2000)}\n\n" +
                        "待复核的回答：\n${reply.text.take(12000)}",
                ),
            )
            val params = buildParams(
                config, currentPrefs, model, forcePro = true,
                toolsJson = null, streaming = false,
            )
            val result = chatClient.streamCompletion(
                settings = ProviderSettings(
                    baseUrl = normalizeBaseUrl(config.baseUrl),
                    model = model,
                    apiKey = key.plain,
                ),
                turns = turns,
                params = params,
                options = requestOptions(config),
                requestId = "task:review",
                onReasoning = {},
            ) {}
            val verdict = parseReviewVerdict(result.text) ?: return
            if (verdict.ok) {
                _notice.value = "答案复核通过"
                return
            }
            val now = System.currentTimeMillis()
            val body = buildString {
                append("## 复核修正\n\n")
                append("复核发现上面的回答有问题：\n")
                verdict.issues.forEach { append("- ").append(it).append('\n') }
                if (verdict.corrected.isNotBlank()) {
                    append("\n修正后的回答：\n\n")
                    append(verdict.corrected)
                }
            }
            dao.insertMessage(
                MessageEntity(
                    sessionId = sessionId,
                    role = "assistant",
                    content = body,
                    createdAt = now,
                    speakerName = "复核",
                    modelName = result.model.takeIf { it.isNotBlank() }
                        ?: model,
                    promptTokens = result.usage.promptTokens,
                    completionTokens = result.usage.completionTokens,
                    reasoningTokens = result.usage.reasoningTokens,
                    cacheHitTokens = result.usage.cacheHitTokens,
                    cacheMissTokens = result.usage.cacheMissTokens,
                ),
            )
            dao.touchSession(sessionId, now)
            _notice.value = "复核发现问题，已给出修正"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Verification is best-effort; never disturb the answer.
            _notice.value = "答案复核未完成（${e.message ?: "出错"}）"
        } finally {
            _reviewing.value = false
        }
    }

    private class ReviewVerdict(
        val ok: Boolean,
        val issues: List<String>,
        val corrected: String,
    )

    private fun parseReviewVerdict(text: String): ReviewVerdict? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = runCatching {
            JSONObject(text.substring(start, end + 1))
        }.getOrNull() ?: return null
        val issues = mutableListOf<String>()
        val array = obj.optJSONArray("issues")
        if (array != null) {
            for (i in 0 until array.length()) {
                array.optString(i).trim()
                    .takeIf { it.isNotEmpty() }?.let { issues += it }
            }
        }
        return ReviewVerdict(
            ok = obj.optBoolean("ok", true) && issues.isEmpty(),
            issues = issues,
            corrected = obj.optString("corrected_answer").trim(),
        )
    }

    private fun isHardQuestion(userText: String, forcePro: Boolean): Boolean {
        if (forcePro) return true
        if (_selectedMode.value in setOf("deep", "exam", "drill")) {
            return true
        }
        val text = userText.trim()
        if (text.isEmpty()) return false
        // Long, code-bearing or formula-bearing asks are rarely trivial.
        if (text.length >= 600) return true
        if (text.contains("```") || text.contains("$$")) return true
        val markers = listOf(
            "计算", "证明", "推导", "代码", "算法", "为什么", "原理",
            "解方程", "积分", "概率", "复杂度", "调试", "报错",
            "优化", "设计一个", "对比分析", "区别和联系",
        )
        if (markers.any { text.contains(it) }) return true
        // Several questions in one message usually need real reasoning.
        val questionMarks = text.count { it == '？' || it == '?' }
        return questionMarks >= 3 && text.length >= 80
    }

    /**
     * v0.8.0 structured-output repair (block mode): if the reply
     * contains plenara-* blocks that fail to parse, ask the model
     * once to re-emit them correctly and persist the repair as a
     * follow-up message instead of silently dropping the card.
     */
    private suspend fun maybeRepairBlocks(
        sessionId: Long,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        reply: CompletionResult,
    ) {
        val malformed = malformedBlocks(reply.text)
        if (malformed.isEmpty()) return
        val key = keyChoices(config).firstOrNull() ?: return
        val model = primaryModel(
            config, currentPrefs, forcePro = false,
            useRoutingSignal = false,
        )
        if (model.isBlank()) return
        try {
            val turns = listOf(
                ChatTurn(
                    "system",
                    "你是格式修复器。用户会给你一段格式有误的结构化块，" +
                        "请只输出修复后的合法代码块（保持原语言标记与内容意图，" +
                        "JSON 必须合法），不要输出任何解释文字。",
                ),
                ChatTurn(
                    "user",
                    malformed.joinToString("\n\n") { (label, body) ->
                        "```$label\n${body.take(3000)}\n```"
                    },
                ),
            )
            val params = buildParams(
                config, currentPrefs, model, forcePro = false,
                toolsJson = null, streaming = false,
            )
            val result = chatClient.streamCompletion(
                settings = ProviderSettings(
                    baseUrl = normalizeBaseUrl(config.baseUrl),
                    model = model,
                    apiKey = key.plain,
                ),
                turns = turns,
                params = params,
                options = requestOptions(config),
                requestId = "task:format-repair",
                onReasoning = {},
            ) {}
            if (result.text.isBlank() ||
                malformedBlocks(result.text).isNotEmpty()
            ) {
                return
            }
            // Persisting also extracts cards/tasks/memory from the
            // repaired blocks, exactly like a normal reply.
            persistAssistantReply(sessionId, result, currentPrefs, null)
            _notice.value = "已自动修复一处格式错误的学习组件"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort only.
        }
    }

    /** plenara-* blocks in [text] that fail their parser. */
    private fun malformedBlocks(text: String): List<Pair<String, String>> {
        val bad = mutableListOf<Pair<String, String>>()
        val checks: List<Pair<String, (String) -> Boolean>> = listOf(
            "plenara-quiz" to { BlockParser.parseQuizzes(it).isNotEmpty() },
            "plenara-cards" to { BlockParser.parseCards(it).isNotEmpty() },
            "plenara-plan" to { BlockParser.parsePlan(it) != null },
            "plenara-deck" to { BlockParser.parseDeck(it) != null },
            "plenara-audio" to { BlockParser.parseAudio(it) != null },
            "plenara-tasks" to { BlockParser.parseTasks(it) != null },
        )
        for ((label, check) in checks) {
            for (body in extractBlocks(text, label)) {
                val ok = runCatching { check(body) }
                    .getOrDefault(false)
                if (!ok) bad += label to body
            }
        }
        return bad.take(3)
    }

    /** OpenAI wire form of tool calls, for the follow-up request. */
    private fun rawToolCallsJson(calls: List<ToolCallData>): String =
        JSONArray().apply {
            calls.forEach { call ->
                put(
                    JSONObject().apply {
                        put("id", call.id)
                        put("type", "function")
                        put(
                            "function",
                            JSONObject().apply {
                                put("name", call.name)
                                put("arguments", call.argumentsJson)
                            },
                        )
                    },
                )
            }
        }.toString()

    private fun sumUsage(a: UsageInfo, b: UsageInfo): UsageInfo = UsageInfo(
        promptTokens = a.promptTokens + b.promptTokens,
        completionTokens = a.completionTokens + b.completionTokens,
        reasoningTokens = a.reasoningTokens + b.reasoningTokens,
        cacheHitTokens = a.cacheHitTokens + b.cacheHitTokens,
        cacheMissTokens = a.cacheMissTokens + b.cacheMissTokens,
    )

    /**
     * DeepSeek native web search (solo only). Returns true when the
     * reply was produced and persisted; on failure it leaves a notice
     * and returns false so normal generation takes over.
     */
    private suspend fun tryDeepSeekSearch(
        sessionId: Long,
        session: SessionEntity?,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        userText: String,
        sourcesContext: String,
        forcePro: Boolean,
    ): Boolean {
        val model = primaryModel(config, currentPrefs, forcePro)
        val key = keyChoices(config).firstOrNull() ?: return false
        _streamingModelName.value = model
        _streamingStartedAt.value = System.currentTimeMillis()
        streamBatcher.setText(SEARCH_PLACEHOLDER)
        val history = dao.messagesOnce(sessionId)
        val input = withContext(Dispatchers.Default) {
            buildSearchInput(
                config, currentPrefs, session, history, userText, sourcesContext,
            )
        }
        return try {
            val result = chatClient.responsesSearch(
                ProviderSettings(
                    baseUrl = normalizeBaseUrl(config.baseUrl),
                    model = model,
                    apiKey = key.plain,
                ),
                input,
                requestOptions(config),
            )
            recordKeyStats(config.id, key.entryId, "成功")
            val text = buildString {
                append(result.text.trim())
                if (result.citations.isNotEmpty()) {
                    append("\n\n**来源**\n")
                    result.citations.forEach { citation ->
                        append("- ").append(citation).append("\n")
                    }
                }
            }.trim()
            streamBatcher.setText(text)
            persistAssistantReply(
                sessionId,
                CompletionResult(
                    text = text,
                    usage = result.usage,
                    model = result.model.ifBlank { model },
                ),
                currentPrefs,
                null,
            )
            true
        } catch (e: ChatException) {
            recordKeyStats(
                config.id, key.entryId,
                if (e.httpCode > 0) "HTTP ${e.httpCode}" else "失败",
            )
            streamBatcher.setText("")
            insertSystemNotice(
                sessionId,
                "DeepSeek 网络搜索失败（${e.message}），本轮已降级为普通生成。",
            )
            false
        }
    }

    /** Flattened system + recent history + question for responsesSearch. */
    private fun buildSearchInput(
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        session: SessionEntity?,
        history: List<MessageEntity>,
        userText: String,
        sourcesContext: String,
    ): String {
        val ctx = config.context
        val parts = mutableListOf<String>()
        if (ctx.sendSystemPrompt) {
            val conceptList = if (currentPrefs.memoryEnabled && ctx.sendMemory) {
                concepts.value
            } else {
                emptyList()
            }
            parts += SystemPrompt.build(
                prefs = currentPrefs,
                modeId = _selectedMode.value,
                depth = _selectedDepth.value,
                concepts = conceptList,
                sourcesContext = if (ctx.sendSources) sourcesContext else "",
                toolCallMode = false,
            )
        }
        session?.summary?.takeIf { it.isNotBlank() }?.let { summary ->
            parts += "## 此前对话总结\n$summary"
        }
        val visible = historyAfterSummary(session, history)
            .filter { it.speakerName != "系统" }
            .takeLast(20)
        // The last user message is the question itself; don't repeat it.
        val contextMessages = if (visible.lastOrNull()?.role == "user") {
            visible.dropLast(1)
        } else {
            visible
        }
        if (contextMessages.isNotEmpty()) {
            val transcript = contextMessages.joinToString("\n\n") { msg ->
                val who = if (msg.role == "user") "学习者" else "导师"
                "$who：" + foldHistoryBlocks(
                    MemoryParser.stripForDisplay(msg.content),
                )
            }
            parts += "## 对话记录\n" + transcript.takeLast(8000)
        }
        parts += "## 我的问题\n$userText\n\n请联网搜索后回答，并标注信息来源。"
        return parts.joinToString("\n\n").take(16000)
    }

    // ---------- Conversation summary engine (v0.6) ----------

    /** Summarize the current session now, ignoring thresholds. */
    fun summarizeNow() = summarizeInternal(fromScratch = false)

    /** Re-summarize from scratch, ignoring the stored summary. */
    fun regenerateSummary() = summarizeInternal(fromScratch = true)

    private fun summarizeInternal(fromScratch: Boolean) {
        val sessionId = _currentSessionId.value
        if (sessionId == null) {
            _notice.value = "先打开一个会话再总结"
            return
        }
        if (isGenerationBusy() || _summarizing.value) return
        // Claim synchronously so rapid taps cannot double-summarize.
        _summarizing.value = true
        viewModelScope.launch {
          try {
            val currentPrefs = settingsStore.currentPrefs()
            val session = dao.sessionById(sessionId) ?: return@launch
            val config = resolveConfig(currentPrefs, session)
            if (!configIsConfigured(config) || config == null) {
                _error.value = "还没有配置模型。去「我的」里添加模型配置并填入 API Key。"
                return@launch
            }
            maybeSummarize(
                session, config, currentPrefs,
                force = true, fromScratch = fromScratch, notify = true,
            )
          } finally {
            _summarizing.value = false
          }
        }
    }

    /** Saves a hand-edited summary, keeping its coverage marker. */
    fun saveSummary(text: String) {
        val sessionId = _currentSessionId.value ?: return
        viewModelScope.launch {
            val session = dao.sessionById(sessionId) ?: return@launch
            dao.updateSessionSummary(
                sessionId, text.trim(), session.summaryUpToMessageId,
            )
            _notice.value = "总结已保存"
        }
    }

    /**
     * Folds older messages into the session summary when thresholds
     * are hit (or [force]d). The most recent keepRecent messages stay
     * verbatim. Failure leaves a notice and generation continues with
     * the full context. Returns true when a summary was stored.
     */
    private suspend fun maybeSummarize(
        session: SessionEntity,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
        force: Boolean,
        fromScratch: Boolean,
        notify: Boolean,
    ): Boolean = withContext(Dispatchers.Default) {
        val messages = dao.messagesOnce(session.id)
        val upTo = if (fromScratch) 0L else session.summaryUpToMessageId
        val unsummarized = messages.filter { it.id > upTo }
        if (!force) {
            val settings = config.summary
            val triggered = unsummarized.size > settings.thresholdMessages ||
                (settings.thresholdTokens > 0 &&
                    unsummarized.sumOf { estimateTokens(it.content) } >
                    settings.thresholdTokens)
            if (!triggered) return@withContext false
        }
        val chunk = unsummarized.dropLast(
            config.summary.keepRecent.coerceAtLeast(0),
        )
        if (chunk.isEmpty()) {
            if (notify) {
                _notice.value = "没有可总结的旧对话（最近 " +
                    "${config.summary.keepRecent} 条会保留原文）。"
            }
            return@withContext false
        }
        val summaryConfig = config.summary.summaryConfigId
            .takeIf { it.isNotBlank() }
            ?.let { id -> currentPrefs.profiles.firstOrNull { it.id == id } }
            ?: config
        if (!configIsConfigured(summaryConfig)) {
            insertSystemNotice(
                session.id,
                "自动总结跳过：总结用的模型配置还没有填 API Key。",
            )
            return@withContext false
        }
        val model = summaryConfig.modelList().firstOrNull()
            ?: summaryConfig.model.trim()
        val key = keyChoices(summaryConfig).firstOrNull() ?: return@withContext false
        val instruction = config.summary.summaryPrompt.trim()
            .ifBlank { DEFAULT_SUMMARY_PROMPT }
        // Segmented summarization: the chunk is folded in slices of
        // at most SUMMARY_SEGMENT_CHARS, merging into the running
        // summary one slice at a time. summaryUpToMessageId only
        // advances past a slice after that slice was actually
        // summarized and stored, so a failure mid-way keeps the
        // progress made and never drops the unsummarized middle
        // (the old head+tail cap silently lost it forever).
        // A single oversized message is split into pieces; only its
        // last piece carries the message id.
        data class SummaryUnit(val upToId: Long?, val line: String)
        val units = mutableListOf<SummaryUnit>()
        for (msg in chunk) {
            if (msg.speakerName == "系统") {
                units += SummaryUnit(msg.id, "")
                continue
            }
            val who = when {
                msg.role == "user" -> "学习者"
                msg.speakerName != null -> msg.speakerName
                else -> "导师"
            }
            val body = MemoryParser.stripForDisplay(msg.content)
            if (body.length <= SUMMARY_SEGMENT_CHARS) {
                units += SummaryUnit(msg.id, "$who：$body")
            } else {
                var offset = 0
                while (offset < body.length) {
                    val pieceEnd = minOf(
                        offset + SUMMARY_SEGMENT_CHARS, body.length,
                    )
                    val isLastPiece = pieceEnd == body.length
                    units += SummaryUnit(
                        if (isLastPiece) msg.id else null,
                        "$who（长消息片段）：" +
                            body.substring(offset, pieceEnd),
                    )
                    offset = pieceEnd
                }
            }
        }
        val segments = mutableListOf<List<SummaryUnit>>()
        var currentSegment = mutableListOf<SummaryUnit>()
        var currentChars = 0
        for (unit in units) {
            if (currentSegment.isNotEmpty() &&
                currentChars + unit.line.length > SUMMARY_SEGMENT_CHARS
            ) {
                segments += currentSegment
                currentSegment = mutableListOf()
                currentChars = 0
            }
            currentSegment += unit
            currentChars += unit.line.length + 2
        }
        if (currentSegment.isNotEmpty()) segments += currentSegment

        var runningSummary = if (fromScratch) {
            ""
        } else {
            session.summary.orEmpty()
        }
        var progressed = false
        _summarizing.value = true
        try {
            val params = buildParams(
                summaryConfig, currentPrefs, model,
                forcePro = false, toolsJson = null,
                thinkingOff = true, streaming = false,
            )
            for (segment in segments) {
                val transcript = segment
                    .map { it.line }
                    .filter { it.isNotBlank() }
                    .joinToString("\n\n")
                val segmentUpTo = segment.lastOrNull { it.upToId != null }
                    ?.upToId
                if (transcript.isBlank()) {
                    // Only system notices: safe to advance past them
                    // without a model call, keeping the summary text.
                    if (segmentUpTo != null && runningSummary.isNotBlank()) {
                        dao.updateSessionSummary(
                            session.id, runningSummary, segmentUpTo,
                        )
                        progressed = true
                    }
                    continue
                }
                val prompt = buildString {
                    append(instruction)
                    if (runningSummary.isNotBlank()) {
                        append(
                            "\n\n## 已有总结（合并更新，" +
                                "不要丢失重要信息）\n",
                        )
                        append(runningSummary)
                    }
                    append("\n\n## 对话记录\n")
                    append(transcript)
                }
                val result = chatClient.streamCompletion(
                    settings = ProviderSettings(
                        baseUrl = normalizeBaseUrl(summaryConfig.baseUrl),
                        model = model,
                        apiKey = key.plain,
                    ),
                    turns = listOf(ChatTurn("user", prompt)),
                    params = params,
                    options = requestOptions(summaryConfig),
                    requestId = "task:summary:${session.id}",
                    onReasoning = {},
                ) { }
                recordKeyStats(summaryConfig.id, key.entryId, "成功")
                val summary = result.text.trim()
                val truncated = result.finishReason == "length" ||
                    result.finishReason == "max_tokens"
                if (summary.isBlank() || truncated) {
                    // Do not advance past this segment: it stays in
                    // context and a later run retries from here.
                    insertSystemNotice(
                        session.id,
                        if (summary.isBlank()) {
                            "总结生成了空内容，本轮继续使用完整上下文。"
                        } else {
                            "总结输出被长度上限截断，未推进总结进度，" +
                                "本轮继续使用完整上下文。"
                        },
                    )
                    return@withContext progressed
                }
                runningSummary = summary
                if (segmentUpTo != null) {
                    dao.updateSessionSummary(
                        session.id, runningSummary, segmentUpTo,
                    )
                    progressed = true
                }
            }
            if (prefs.value.autoLongMemory &&
                runningSummary.isNotBlank() && progressed
            ) {
                val nowMs = System.currentTimeMillis()
                runCatching {
                    dao.insertLongMemory(
                        LongMemoryEntity(
                            text = runningSummary.take(400),
                            kind = "结论",
                            createdAt = nowMs,
                            updatedAt = nowMs,
                        ),
                    )
                }
            }
            if (notify && progressed) _notice.value = "对话总结已更新"
            return@withContext progressed
        } catch (e: ChatException) {
            recordKeyStats(
                summaryConfig.id, key.entryId,
                if (e.httpCode > 0) "HTTP ${e.httpCode}" else "失败",
            )
            insertSystemNotice(
                session.id,
                "自动总结失败（${e.message}），本轮继续使用完整上下文。",
            )
            return@withContext progressed
        } finally {
            _summarizing.value = false
        }
    }

    private suspend fun persistAssistantReply(
        sessionId: Long,
        result: CompletionResult,
        currentPrefs: AppPreferences,
        speaker: TutorProfile?,
    ) {
        val reply = result.text.ifBlank {
            "（模型这一轮只思考了、没有给出正文，可以点「重新生成」再试一次。）"
        }
        val now = System.currentTimeMillis()
        dao.insertMessage(
            MessageEntity(
                sessionId = sessionId,
                role = "assistant",
                content = reply,
                createdAt = now,
                speakerId = speaker?.id,
                speakerName = speaker?.name,
                speakerColor = speaker?.colorArgb ?: 0,
                reasoning = result.reasoning.takeIf { it.isNotBlank() },
                modelName = result.model.takeIf { it.isNotBlank() },
                promptTokens = result.usage.promptTokens,
                completionTokens = result.usage.completionTokens,
                reasoningTokens = result.usage.reasoningTokens,
                cacheHitTokens = result.usage.cacheHitTokens,
                cacheMissTokens = result.usage.cacheMissTokens,
                toolCallsJson = result.toolTimelineJson
                    ?: result.toolCalls
                    .takeIf { it.isNotEmpty() }
                    ?.let { calls ->
                        JSONArray().apply {
                            calls.forEach { call ->
                                put(
                                    JSONObject().apply {
                                        put("name", call.name)
                                        put(
                                            "label",
                                            LearningTools.label(call.name),
                                        )
                                    },
                                )
                            }
                        }.toString()
                    },
            ),
        )
        dao.touchSession(sessionId, now)

        // v0.7.0: regex block extraction + JSON block parsing off main;
        // the DAO writes below stay sequential and unchanged.
        val parsedCards = withContext(Dispatchers.Default) {
            extractBlocks(reply, "plenara-cards")
                .flatMap { body -> BlockParser.parseCards(body) }
        }
        val parsedTasks = withContext(Dispatchers.Default) {
            extractBlocks(reply, "plenara-tasks")
                .mapNotNull { body -> BlockParser.parseTasks(body) }
        }
        val memoryUpdates = if (currentPrefs.memoryEnabled) {
            withContext(Dispatchers.Default) { MemoryParser.parse(reply) }
        } else {
            emptyList()
        }

        // Flashcards the model generated become review cards.
        for (card in parsedCards) {
            if (dao.cardByFront(card.front) == null) {
                dao.insertCard(
                    FlashcardEntity(
                        front = card.front,
                        back = card.back,
                        concept = card.concept,
                        createdAt = now,
                        nextReviewAt = now,
                    ),
                )
            }
        }

        // Goal tasks the model scheduled become dated 今日 tasks.
        for (parsed in parsedTasks) {
            val goal = goals.value.firstOrNull {
                !it.archived && parsed.goal.isNotBlank() &&
                    (it.title.contains(parsed.goal) || parsed.goal.contains(it.title))
            } ?: goals.value.firstOrNull { !it.archived }
                ?: run {
                    val id = dao.insertGoal(
                        GoalEntity(
                            title = parsed.goal.ifBlank { "学习目标" },
                            createdAt = now,
                        ),
                    )
                    GoalEntity(id = id, title = parsed.goal, createdAt = now)
                }
            for (task in parsed.tasks) {
                dao.insertGoalTask(
                    GoalTaskEntity(
                        goalId = goal.id,
                        title = task.title,
                        dateKey = Growth.shiftDateKey(Growth.todayKey(), task.daysFromNow),
                        createdAt = now,
                    ),
                )
            }
            _notice.value = "已为目标「${goal.title}」排了 ${parsed.tasks.size} 个任务"
        }

        // v0.12: deck blocks become deck-library assets.
        val parsedDecks = withContext(Dispatchers.Default) {
            extractBlocks(reply, "plenara-deck")
                .mapNotNull { body -> BlockParser.parseDeck(body) }
        }
        for (deck in parsedDecks) {
            runCatching { saveDeckFromReply(sessionId, deck) }
        }

        if (!currentPrefs.memoryEnabled) return
        for (update in memoryUpdates) {
            val existing = dao.conceptByName(update.name)
            val mergedRelations = (
                parseStringList(existing?.relationsJson) + update.relations
                ).distinct().filter { it != update.name }
            dao.upsertConcept(
                ConceptEntity(
                    name = update.name,
                    mastery = update.mastery,
                    misconception = update.misconception ?: existing?.misconception,
                    lastReviewedAt = existing?.lastReviewedAt ?: 0,
                    nextReviewAt = now + update.reviewInDays * DAY_MS,
                    updatedAt = now,
                    relationsJson = JSONArray(mergedRelations).toString(),
                ),
            )
            // Ensure relation targets exist as nodes on the knowledge map.
            for (relation in update.relations) {
                if (dao.conceptByName(relation) == null) {
                    dao.upsertConcept(
                        ConceptEntity(
                            name = relation,
                            mastery = 0.1,
                            nextReviewAt = now + DAY_MS,
                            updatedAt = now,
                            relationsJson = JSONArray(listOf(update.name)).toString(),
                        ),
                    )
                }
            }
        }
    }

    private fun parseStringList(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            (0 until array.length()).map { array.optString(it) }
                .filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    private fun extractBlocks(text: String, label: String): List<String> =
        Regex("```$label\\s*\\n(.*?)```", setOf(RegexOption.DOT_MATCHES_ALL))
            .findAll(text).map { it.groupValues[1].trim() }.toList()

    // ---------- Quiz / wrong book / plan / cards / concepts ----------

    /**
     * Legacy attempt-only recording (no quiz content, so no
     * composite identity can be formed). Prefer
     * [recordQuizResult]; this stays for callers that only know
     * the pick. Guarded by the existing attempt row so wiring it
     * alongside onResult cannot double-count question 0.
     */
    fun recordQuiz(messageId: Long, selected: Int, correct: Boolean, concept: String?) {
        viewModelScope.launch {
            if (quizAttempts.value[messageId]?.questionIndex == 0) {
                return@launch
            }
            applyQuizResult(messageId, selected, correct, concept)
        }
    }

    /**
     * Full single-choice answer. Delegates to the unified
     * per-question recording (question 0) so dedupe, snapshot,
     * XP, evidence and wrong-book behave identically whichever
     * callback a caller wires — and wiring both records once.
     */
    fun recordQuizAnswer(messageId: Long, quiz: QuizData, selected: Int) {
        recordQuizResult(
            QuizIdentity.of(messageId, 0, quiz),
            com.plenara.app.agent.QuizGrader.gradeSingle(quiz, selected),
        )
    }

    private suspend fun applyQuizResult(
        messageId: Long,
        selected: Int,
        correct: Boolean,
        concept: String?,
    ) {
        val now = System.currentTimeMillis()
        dao.upsertQuizAttempt(
            QuizAttemptEntity(
                messageId, selected, correct, now,
                concept = concept, source = "quiz",
            ),
        )
        if (correct) {
            awardXp(10) { it.copy(totalQuizCorrect = it.totalQuizCorrect + 1) }
        } else {
            awardXp(2)
        }
        if (!concept.isNullOrBlank()) {
            applyEvidence(
                concept = concept,
                kind = com.plenara.app.agent.MasteryEvidenceKind.QUIZ,
                outcome = if (correct) 1.0 else 0.0,
                evidenceText = if (correct) "答题答对" else "答题答错",
            )
        }
    }

    fun redoWrongAnswer(item: WrongAnswerEntity, selected: Int) {
        viewModelScope.launch {
            val correct = selected == item.answerIndex
            val fresh = dao.wrongAnswerById(item.id) ?: item
            dao.updateWrongAnswer(
                com.plenara.app.agent.WrongConquest.onRedoAnswered(
                    fresh, correct, System.currentTimeMillis(),
                ),
            )
            if (correct) {
                awardXp(8) { it.copy(totalQuizCorrect = it.totalQuizCorrect + 1) }
                _notice.value = "原题答对，进入复测中——变式题答对才算攻克"
            } else {
                _notice.value = "还是不对，已更新错题记录"
            }
        }
    }

    fun markWrongMastered(item: WrongAnswerEntity) {
        viewModelScope.launch {
            val fresh = dao.wrongAnswerById(item.id) ?: item
            dao.updateWrongAnswer(
                com.plenara.app.agent.WrongConquest.markConquered(
                    fresh, System.currentTimeMillis(),
                ),
            )
            _notice.value = "已标记攻克，之后会间隔复测验证"
        }
    }

    fun deleteWrongAnswer(item: WrongAnswerEntity) {
        viewModelScope.launch {
            dao.softDeleteWrong(item.id, System.currentTimeMillis())
            _notice.value = "已移入回收站，可恢复"
        }
    }

    fun togglePlanStep(messageId: Long, index: Int, checked: Boolean) {
        viewModelScope.launch {
            val current = planStates.value[messageId].orEmpty().toMutableSet()
            if (checked) current += index else current -= index
            dao.upsertPlanState(
                PlanStateEntity(messageId, JSONArray(current.sorted()).toString()),
            )
            if (checked && index !in planStates.value[messageId].orEmpty()) {
                awardXp(3)
            }
        }
    }

    private val recentGrades = mutableMapOf<String, Long>()

    private fun claimGrade(key: String): Boolean {
        val now = System.currentTimeMillis()
        val last = recentGrades[key] ?: 0L
        if (now - last < 2_000L) return false
        recentGrades[key] = now
        return true
    }

    /** grade: 0 忘了 / 1 模糊 / 2 记得 / 3 熟练 (FSRS-style scheduling). */
    fun gradeCard(card: FlashcardEntity, grade: Int) {
        if (!claimGrade("card-${card.id}")) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            dao.updateCard(Fsrs.schedule(card, grade, now))
            awardXp(if (grade >= 3) 5 else 3) {
                it.copy(totalReviews = it.totalReviews + 1)
            }
            card.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                applyEvidence(
                    concept = concept,
                    kind = com.plenara.app.agent.MasteryEvidenceKind.REVIEW,
                    outcome = com.plenara.app.agent.MasteryCalibrator
                        .reviewOutcome(grade),
                    evidenceText = "闪卡复习评分 $grade",
                )
            }
        }
    }

    fun addCard(front: String, back: String, concept: String?) {
        if (front.isBlank() || back.isBlank()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            dao.insertCard(
                FlashcardEntity(
                    front = front.trim(),
                    back = back.trim(),
                    concept = concept?.trim()?.ifBlank { null },
                    createdAt = now,
                    nextReviewAt = now,
                ),
            )
            _notice.value = "闪卡已添加"
        }
    }

    fun deleteCard(card: FlashcardEntity) {
        viewModelScope.launch {
            dao.softDeleteCard(card.id, System.currentTimeMillis())
            _notice.value = "已移入回收站，可恢复"
        }
    }

    fun saveConcept(name: String, mastery: Double, misconception: String?) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val existing = dao.conceptByName(name.trim())
            dao.upsertConcept(
                ConceptEntity(
                    name = name.trim(),
                    mastery = mastery.coerceIn(0.0, 1.0),
                    misconception = misconception?.trim()?.ifBlank { null },
                    lastReviewedAt = existing?.lastReviewedAt ?: 0,
                    nextReviewAt = existing?.nextReviewAt ?: (now + DAY_MS),
                    updatedAt = now,
                    relationsJson = existing?.relationsJson ?: "[]",
                    createdAt = existing?.createdAt?.takeIf { it > 0 } ?: now,
                ),
            )
        }
    }

    fun reviewConcept(concept: ConceptEntity, remembered: Boolean) {
        if (!claimGrade("concept-${concept.name}")) return
        viewModelScope.launch {
            applyEvidence(
                concept = concept.name,
                kind = com.plenara.app.agent.MasteryEvidenceKind.REVIEW,
                outcome = if (remembered) 0.85 else 0.1,
                evidenceText = if (remembered) "概念复习记得" else "概念复习忘了",
            )
            awardXp(3) { it.copy(totalReviews = it.totalReviews + 1) }
        }
    }

    fun deleteConcept(concept: ConceptEntity) {
        viewModelScope.launch { dao.deleteConcept(concept.name) }
    }

    // ---------- Sources （资料库） ----------

    fun addSource(title: String, content: String, origin: String) {
        // v0.7.0: trimming/capping large pasted texts off the main thread.
        viewModelScope.launch(Dispatchers.Default) {
            val trimmedContent = content.trim()
            if (trimmedContent.isEmpty()) {
                _notice.value = "资料内容是空的"
                return@launch
            }
            val now = System.currentTimeMillis()
            val sourceId = dao.insertSource(
                SourceEntity(
                    title = title.trim().ifBlank { "未命名资料" }.take(80),
                    content = trimmedContent.take(200_000),
                    createdAt = now,
                    updatedAt = now,
                    origin = origin,
                ),
            )
            maybeEmbedSource(
                sourceId, title, trimmedContent.take(200_000),
            )
            awardXp(5)
            _notice.value = "资料已加入资料库，在学习页勾选后即可引用"
        }
    }

    /** Saves the current session transcript as a source document. */
    fun saveSessionAsSource() {
        viewModelScope.launch(Dispatchers.Default) {
            val markdown = currentSessionMarkdown()?.let { com.plenara.app.ui.renderPlenaraBlocksForExport(it) }
            if (markdown.isNullOrBlank()) {
                _notice.value = "当前会话还没有内容"
                return@launch
            }
            val title = sessions.value
                .firstOrNull { it.id == _currentSessionId.value }
                ?.title ?: "学习会话"
            addSource(title, markdown, "会话")
        }
    }

    fun deleteSource(source: SourceEntity) {
        viewModelScope.launch {
            // Soft delete only: embeddings stay so a restore keeps
            // hybrid retrieval (queries already exclude trash rows).
            dao.softDeleteSource(source.id, System.currentTimeMillis())
            _selectedSourceIds.value = _selectedSourceIds.value - source.id
            _notice.value = "已移入回收站，可恢复"
        }
    }

    // ---------- Goals & daily tasks ----------

    fun addGoal(title: String, deadlineAt: Long, dailyMinutes: Int) {
        if (title.isBlank()) return
        viewModelScope.launch {
            dao.insertGoal(
                GoalEntity(
                    title = title.trim().take(60),
                    deadlineAt = deadlineAt,
                    dailyMinutes = dailyMinutes.coerceIn(5, 600),
                    createdAt = System.currentTimeMillis(),
                ),
            )
            _notice.value = "目标已创建"
        }
    }

    fun archiveGoal(goal: GoalEntity) {
        viewModelScope.launch {
            dao.updateGoal(goal.copy(archived = true))
            _notice.value = "目标已归档"
        }
    }

    fun deleteGoal(goal: GoalEntity) {
        viewModelScope.launch {
            dao.deleteTasksOfGoal(goal.id)
            dao.deleteGoal(goal.id)
            _notice.value = "目标已删除"
        }
    }

    fun addGoalTask(goalId: Long, title: String, dateKey: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            dao.insertGoalTask(
                GoalTaskEntity(
                    goalId = goalId,
                    title = title.trim().take(120),
                    dateKey = dateKey,
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun toggleGoalTask(task: GoalTaskEntity) {
        viewModelScope.launch {
            val nowDone = !task.done
            val award = nowDone && !task.xpAwarded
            dao.updateGoalTask(
                task.copy(done = nowDone, xpAwarded = task.xpAwarded || award),
            )
            if (award) {
                awardXp(15) { it.copy(totalTasksDone = it.totalTasksDone + 1) }
            }
        }
    }

    fun deleteGoalTask(task: GoalTaskEntity) {
        viewModelScope.launch { dao.deleteGoalTask(task.id) }
    }

    // ---- v0.18 GOALS: 目标页（分类/子任务/关联概念/完成） ----

    /** 目标页创建：分类 + 可选期限 + 备注 + 初始子任务 + 关联概念。 */
    fun createGoalDetailed(
        title: String,
        category: String,
        deadlineAt: Long,
        notes: String,
        subtaskTitles: List<String>,
        linkedConcepts: List<String>,
    ) {
        val trimmed = title.trim().take(Goals.MAX_TITLE)
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            var subtasks = emptyList<Goals.Subtask>()
            subtaskTitles.forEachIndexed { index, raw ->
                subtasks = Goals.addSubtask(
                    subtasks, raw, "s$now-$index",
                )
            }
            dao.insertGoal(
                GoalEntity(
                    title = trimmed,
                    deadlineAt = deadlineAt.coerceAtLeast(0),
                    createdAt = now,
                    category = Goals.normalizeCategory(category),
                    notes = notes.trim().take(Goals.MAX_NOTES),
                    subtasksJson = Goals.subtasksToJson(subtasks),
                    linkedConceptsJson =
                        Goals.linkedConceptsToJson(linkedConcepts),
                    updatedAt = now,
                ),
            )
            _notice.value = "目标已创建，去追踪它吧"
        }
    }

    /** 编辑目标基本信息；子任务/完成状态/XP 标记保持不动。 */
    fun updateGoalDetailed(
        goalId: Long,
        title: String,
        category: String,
        deadlineAt: Long,
        notes: String,
        linkedConcepts: List<String>,
    ) {
        val trimmed = title.trim().take(Goals.MAX_TITLE)
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val fresh = dao.goalOnce(goalId) ?: return@launch
            dao.updateGoal(
                fresh.copy(
                    title = trimmed,
                    category = Goals.normalizeCategory(category),
                    deadlineAt = deadlineAt.coerceAtLeast(0),
                    notes = notes.trim().take(Goals.MAX_NOTES),
                    linkedConceptsJson =
                        Goals.linkedConceptsToJson(linkedConcepts),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            _notice.value = "目标已更新"
        }
    }

    fun addGoalSubtask(goalId: Long, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val fresh = dao.goalOnce(goalId) ?: return@launch
            val now = System.currentTimeMillis()
            val next = Goals.addSubtask(
                Goals.parseSubtasks(fresh.subtasksJson),
                title,
                "s$now",
            )
            dao.updateGoal(
                fresh.copy(
                    subtasksJson = Goals.subtasksToJson(next),
                    updatedAt = now,
                ),
            )
        }
    }

    /**
     * 勾选/取消子任务：首次完成 +[Goals.SUBTASK_XP] XP（计入任务
     * 计数，喂计划达人徽章）；全部勾完自动完成目标并 +[Goals.GOAL_XP]。
     * 每次都读最新行，避免学习舱与目标页同时操作互相覆盖。
     */
    fun toggleGoalSubtask(goalId: Long, subtaskId: String) {
        viewModelScope.launch {
            val fresh = dao.goalOnce(goalId) ?: return@launch
            val now = System.currentTimeMillis()
            val result = Goals.toggleSubtask(
                Goals.parseSubtasks(fresh.subtasksJson), subtaskId, now,
            )
            val autoComplete = result.allDone && fresh.completedAt == 0L
            dao.updateGoal(
                fresh.copy(
                    subtasksJson = Goals.subtasksToJson(result.subtasks),
                    completedAt = if (autoComplete) {
                        now
                    } else {
                        fresh.completedAt
                    },
                    xpAwarded = fresh.xpAwarded || autoComplete,
                    updatedAt = now,
                ),
            )
            if (result.awardXp) {
                awardXp(Goals.SUBTASK_XP) {
                    it.copy(totalTasksDone = it.totalTasksDone + 1)
                }
            }
            if (autoComplete && !fresh.xpAwarded) {
                awardXp(Goals.GOAL_XP)
                _notice.value =
                    "目标「${fresh.title}」完成，+${Goals.GOAL_XP} XP"
            }
        }
    }

    fun deleteGoalSubtask(goalId: Long, subtaskId: String) {
        viewModelScope.launch {
            val fresh = dao.goalOnce(goalId) ?: return@launch
            val next = Goals.removeSubtask(
                Goals.parseSubtasks(fresh.subtasksJson), subtaskId,
            )
            dao.updateGoal(
                fresh.copy(
                    subtasksJson = Goals.subtasksToJson(next),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    /** 手动标记完成（子任务未全勾也可）；XP 只发一次。 */
    fun completeGoal(goalId: Long) {
        viewModelScope.launch {
            val fresh = dao.goalOnce(goalId) ?: return@launch
            if (fresh.completedAt > 0) return@launch
            val now = System.currentTimeMillis()
            dao.updateGoal(
                fresh.copy(
                    completedAt = now,
                    xpAwarded = true,
                    updatedAt = now,
                ),
            )
            if (!fresh.xpAwarded) {
                awardXp(Goals.GOAL_XP)
                _notice.value =
                    "目标「${fresh.title}」完成，+${Goals.GOAL_XP} XP"
            } else {
                _notice.value = "目标已标记完成"
            }
        }
    }

    /** 重新打开已完成目标；xpAwarded 保留，再完成不重复发 XP。 */
    fun reopenGoal(goalId: Long) {
        viewModelScope.launch {
            val fresh = dao.goalOnce(goalId) ?: return@launch
            if (fresh.completedAt == 0L) return@launch
            dao.updateGoal(
                fresh.copy(
                    completedAt = 0,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            _notice.value = "目标已重新打开，继续追踪"
        }
    }
    // ---- end v0.18 GOALS ----

    /** Asks the model to schedule daily tasks for [goal] in a new session. */
    fun generateGoalPlan(goal: GoalEntity) {
        if (_isStreaming.value) return
        _currentSessionId.value = null
        _error.value = null
        val deadlineText = if (goal.deadlineAt > 0) {
            val days = ((goal.deadlineAt - System.currentTimeMillis()) / DAY_MS)
                .coerceAtLeast(1)
            "，截止日期在 $days 天后"
        } else {
            ""
        }
        send(
            "我的学习目标是「${goal.title}」$deadlineText，每天能投入约 ${goal.dailyMinutes} 分钟。" +
                "请先简要诊断并给出整体路线，然后用 plenara-tasks 块把接下来 7 天的每日任务排出来" +
                "（goal 字段填「${goal.title}」，任务具体可执行、每天总量与我的时间匹配）。",
        )
    }

    // ---------- Growth (XP / streak / badges) ----------

    /**
     * Awards XP, touches the streak, grants a freeze card on level-up,
     * and unlocks any newly-earned badges (with a notice).
     */
    private val awardXpMutex = kotlinx.coroutines.sync.Mutex()

    private suspend fun awardXp(
        amount: Int,
        counters: (GrowthEntity) -> GrowthEntity = { it },
    ) = awardXpMutex.withLock {
        val current = dao.growthOnce() ?: GrowthEntity()
        val (touched, freezeUsed) = Growth.touchStreak(current)
        var next = counters(touched).copy(xp = touched.xp + amount)
        val oldLevel = Growth.levelForXp(current.xp)
        val newLevel = Growth.levelForXp(next.xp)
        if (newLevel > oldLevel) {
            next = next.copy(freezeCount = next.freezeCount + (newLevel - oldLevel))
            _notice.value = "升级了！Lv.$newLevel ${Growth.levelTitle(newLevel)}，补签卡 +${newLevel - oldLevel}"
        } else if (freezeUsed) {
            _notice.value = "已用一张补签卡保住连续学习 ${next.streakDays} 天"
        }
        val stats = GrowthStats(
            xp = next.xp,
            streakDays = next.streakDays,
            conceptsMastered = concepts.value.count { it.mastery >= 0.8 },
            totalQuizCorrect = next.totalQuizCorrect,
            totalReviews = next.totalReviews,
            totalTasksDone = next.totalTasksDone,
            wrongCleared = wrongAnswers.value.isNotEmpty() &&
                wrongAnswers.value.all { it.mastered },
            sessionsCount = sessions.value.size,
            sourcesCount = sources.value.size,
        )
        val unlocked = Growth.parseBadges(next.badgesJson).toMutableMap()
        val newly = Growth.earnedBadges(stats) - unlocked.keys
        if (newly.isNotEmpty()) {
            val now = System.currentTimeMillis()
            newly.forEach { unlocked[it] = now }
            next = next.copy(badgesJson = Growth.badgesToJson(unlocked))
            val names = newly.mapNotNull { id ->
                Growth.BADGES.firstOrNull { it.id == id }?.name
            }
            if (names.isNotEmpty() && newLevel <= oldLevel) {
                _notice.value = "成就解锁：${names.joinToString("、")}"
            }
        }
        dao.upsertGrowth(next)
    }

    // ---------- Preferences, tutors, profiles ----------

    fun updatePrefs(transform: (AppPreferences) -> AppPreferences) {
        // v0.19: feed-periodic toggle/interval changes re-arm (or
        // cancel) the WorkManager job immediately, not next launch.
        val before = prefs.value
        val after = runCatching { transform(before) }.getOrNull()
        if (after != null &&
            (after.feedPeriodicEnabled != before.feedPeriodicEnabled ||
                after.feedPeriodicHours != before.feedPeriodicHours)
        ) {
            runCatching {
                FeedPeriodic.schedule(getApplication<Application>(), after)
            }
        }
        synchronized(pendingPrefTransforms) {
            pendingPrefTransforms += transform
        }
        // Same-frame UI update, folded over the latest stored value
        // (never over a stale/default base; see overlay comment).
        recomputeOptimisticPrefs()
        prefFlushJob?.cancel()
        prefFlushJob = viewModelScope.launch {
            delay(180)
            // Move the batch to the flushed list atomically so the
            // overlay never loses its effect while the store write
            // is in flight.
            val batch = synchronized(pendingPrefTransforms) {
                val copy = pendingPrefTransforms.toList()
                pendingPrefTransforms.clear()
                flushedPrefTransforms += copy
                copy
            }
            if (batch.isEmpty()) return@launch
            settingsStore.update { current ->
                batch.fold(current) { acc, t -> t(acc) }
            }
            // Hold the batch in the overlay until the stored flow
            // catches up, then drop it. Separate job: a newer tap
            // cancelling prefFlushJob must not strand this batch in
            // the overlay forever.
            recomputeOptimisticPrefs()
            viewModelScope.launch {
                delay(600)
                synchronized(pendingPrefTransforms) {
                    flushedPrefTransforms.removeAll(batch)
                }
                recomputeOptimisticPrefs()
            }
        }
    }

    fun completeOnboarding() {
        updatePrefs { it.copy(onboardingDone = true) }
    }

    fun saveTutor(tutor: TutorProfile) {
        updatePrefs { current ->
            val tutors = if (current.tutors.any { it.id == tutor.id }) {
                current.tutors.map { if (it.id == tutor.id) tutor else it }
            } else {
                current.tutors + tutor
            }
            current.copy(tutors = tutors)
        }
        _notice.value = "导师已保存"
    }

    fun deleteTutor(id: String) {
        if (prefs.value.tutors.size <= 1) {
            _notice.value = "至少保留一位导师"
            return
        }
        updatePrefs { current ->
            current.copy(tutors = current.tutors.filterNot { it.id == id })
        }
        _notice.value = "导师已删除"
    }

    /** Stores the web-search API key encrypted; blank keeps the old key. */
    fun saveSearchKey(apiKey: String) {
        if (apiKey.isBlank()) return
        updatePrefs {
            it.copy(searchEncryptedKey = KeystoreCrypto.encrypt(apiKey.trim()))
        }
        _notice.value = "搜索 Key 已加密保存"
    }

    fun clearSearchKey() {
        updatePrefs { it.copy(searchEncryptedKey = "") }
        _notice.value = "搜索 Key 已清除"
    }

    fun saveProfile(profile: ProviderProfile, apiKey: String) {
        viewModelScope.launch {
            settingsStore.saveProfile(profile, apiKey)
            _notice.value = "档案已保存"
        }
    }

    /** Saves a full model config incl. key pool (blank/null keys kept). */
    fun saveConfig(
        profile: ProviderProfile,
        apiKey: String,
        poolPlainKeys: List<String?>,
    ) {
        viewModelScope.launch {
            settingsStore.saveConfig(profile, apiKey, poolPlainKeys)
            _connectionState.value = null
            _notice.value = "配置已保存"
        }
    }

    fun deleteProfile(id: String) {
        viewModelScope.launch {
            settingsStore.deleteProfile(id)
            if (_selectedConfigId.value == id) _selectedConfigId.value = null
            _notice.value = "档案已删除"
        }
    }

    fun setActiveProfile(id: String) {
        viewModelScope.launch { settingsStore.setActiveProfile(id) }
    }

    /** Copies a config under a fresh id; encrypted keys copy as-is. */
    fun duplicateProfile(id: String) {
        viewModelScope.launch {
            val current = settingsStore.currentPrefs()
            val source = current.profiles.firstOrNull { it.id == id }
                ?: return@launch
            val copy = source.copy(
                id = "cfg_" + UUID.randomUUID().toString(),
                name = source.name + " 副本",
            )
            settingsStore.update { prefs ->
                prefs.copy(profiles = prefs.profiles + copy)
            }
            _notice.value = "已复制配置「${copy.name}」"
        }
    }

    /**
     * Exports configs as {"plenaraConfigsVersion":1,"configs":[...]}.
     * Keys are included (decrypted) only when [includeKeys] is true.
     */
    fun exportConfigs(
        includeKeys: Boolean,
        singleId: String?,
        onResult: (String) -> Unit,
    ) {
        viewModelScope.launch {
            val current = settingsStore.currentPrefs()
            val selected = if (singleId != null) {
                current.profiles.filter { it.id == singleId }
            } else {
                current.profiles
            }
            // v0.7.0: JSON assembly + key decryption off main; onResult
            // (Compose state / share intent) still runs on main.
            val exported = withContext(Dispatchers.Default) {
                JSONObject().apply {
                    put("app", "COGNARA")
                    put("cognaraConfigsVersion", 1)
                    // Legacy key kept so older builds still import.
                    put("plenaraConfigsVersion", 1)
                    put(
                        "configs",
                        JSONArray().apply {
                            selected.forEach { profile ->
                                put(
                                    profile.toConfigJson(includeKeys) { encrypted ->
                                        decryptKey(encrypted)
                                    },
                                )
                            }
                        },
                    )
                }.toString(2)
            }
            onResult(exported)
        }
    }

    /**
     * Imports configs tolerantly: a {"configs":[...]} wrapper, a bare
     * array, or a single config object. Id collisions get fresh ids;
     * plaintext keys are encrypted before storage.
     */
    fun importConfigs(json: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            // v0.7.0: JSON parsing + key encryption off main; the result
            // callback below still runs on main.
            val objects = withContext(Dispatchers.Default) {
                runCatching {
                val trimmed = json.trim()
                when {
                    trimmed.startsWith("[") -> {
                        val array = JSONArray(trimmed)
                        (0 until array.length())
                            .mapNotNull { array.optJSONObject(it) }
                    }
                    else -> {
                        val root = JSONObject(trimmed)
                        val array = root.optJSONArray("configs")
                        if (array != null) {
                            (0 until array.length())
                                .mapNotNull { array.optJSONObject(it) }
                        } else {
                            listOf(root)
                        }
                    }
                }
                }.getOrNull()
            }
            if (objects.isNullOrEmpty()) {
                onResult("导入失败：没有找到可导入的模型配置。")
                return@launch
            }
            val parsed = withContext(Dispatchers.Default) {
                objects.mapNotNull { obj ->
                    providerProfileFromConfigJson(obj) { plain ->
                        KeystoreCrypto.encrypt(plain)
                    }
                }
            }
            if (parsed.isEmpty()) {
                onResult("导入失败：配置内容无法解析。")
                return@launch
            }
            var imported = 0
            settingsStore.update { current ->
                val takenIds = current.profiles.map { it.id }.toMutableSet()
                val additions = parsed.map { profile ->
                    val fresh = if (profile.id.isBlank() ||
                        profile.id in takenIds
                    ) {
                        profile.copy(id = "cfg_" + UUID.randomUUID().toString())
                    } else {
                        profile
                    }
                    takenIds += fresh.id
                    fresh
                }
                imported = additions.size
                current.copy(
                    profiles = current.profiles + additions,
                    activeProfileId = current.activeProfileId.ifBlank {
                        additions.firstOrNull()?.id ?: ""
                    },
                )
            }
            val message = "已导入 $imported 个模型配置"
            _notice.value = message
            onResult(message)
        }
    }

    /** Draft profile as connection settings (first model, key resolved). */
    private fun profileSettings(
        profile: ProviderProfile,
        apiKey: String,
    ): ProviderSettings {
        val key = apiKey.trim().ifBlank { decryptKey(profile.encryptedKey) }
            .ifBlank {
                if (profile.advanced.keyPoolEnabled) {
                    profile.keyPool.firstOrNull()
                        ?.let { decryptKey(it.encryptedKey) } ?: ""
                } else {
                    ""
                }
            }
        return ProviderSettings(
            baseUrl = normalizeBaseUrl(profile.baseUrl),
            model = profile.modelList().firstOrNull() ?: profile.model.trim(),
            apiKey = key,
        )
    }

    private var modelProbeSeq = 0

    fun testConnection(profile: ProviderProfile, apiKey: String) {
        val seq = ++modelProbeSeq
        viewModelScope.launch {
            _connectionState.value = "正在测试连接…"
            val result = try {
                val result = chatClient.testConnection(
                    profileSettings(profile, apiKey),
                    requestOptions(profile),
                )
                "${result.message}（延迟 ${result.latencyMs}ms）"
            } catch (e: ChatException) {
                "连接失败：${e.message}"
            } catch (e: Exception) {
                "连接失败：${e.message ?: e.javaClass.simpleName}"
            }
            if (seq == modelProbeSeq) _connectionState.value = result
        }
    }

    fun fetchModels(profile: ProviderProfile, apiKey: String) {
        val seq = ++modelProbeSeq
        _modelList.value = emptyList()
        viewModelScope.launch {
            _connectionState.value = "正在拉取模型列表…"
            try {
                val models = chatClient.fetchModels(
                    profileSettings(profile, apiKey),
                    requestOptions(profile),
                )
                if (seq != modelProbeSeq) return@launch
                _modelList.value = models
                _connectionState.value = "拉取成功，共 ${models.size} 个模型，点选一个填入"
            } catch (e: ChatException) {
                _connectionState.value = "拉取失败：${e.message}"
            } catch (e: Exception) {
                _connectionState.value = "拉取失败：${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /**
     * Tests every key-pool entry in order. [poolPlainKeys] holds draft
     * plaintext keys; null/blank entries fall back to the stored
     * encrypted key at the same index.
     */
    fun testKeyPool(profile: ProviderProfile, poolPlainKeys: List<String?>) {
        viewModelScope.launch {
            val count = maxOf(poolPlainKeys.size, profile.keyPool.size)
            if (count == 0) {
                _connectionState.value = "密钥池是空的，先添加密钥再测试。"
                return@launch
            }
            _connectionState.value = "正在逐个测试密钥…"
            val lines = mutableListOf<String>()
            for (index in 0 until count) {
                val plain = poolPlainKeys.getOrNull(index)
                    ?.takeIf { it.isNotBlank() }
                    ?: profile.keyPool.getOrNull(index)
                        ?.let { decryptKey(it.encryptedKey) }
                        .orEmpty()
                val line = if (plain.isBlank()) {
                    "密钥${index + 1}：未填写"
                } else {
                    try {
                        val result = chatClient.testConnection(
                            profileSettings(profile, plain),
                            requestOptions(profile),
                        )
                        "密钥${index + 1}：成功 ${result.latencyMs}ms"
                    } catch (e: ChatException) {
                        "密钥${index + 1}：失败：${e.message}"
                    } catch (e: Exception) {
                        "密钥${index + 1}：失败：" +
                            (e.message ?: e.javaClass.simpleName)
                    }
                }
                lines += line
                _connectionState.value = lines.joinToString("\n")
            }
        }
    }

    /** Queries DeepSeek balance for the active profile （我的 → DeepSeek). */
    fun refreshBalance() {
        val active = settings.value
        if (!DeepSeek.isDeepSeek(active.baseUrl)) {
            _balanceState.value = BalanceState(
                error = "当前档案不是 DeepSeek，余额查询只支持 DeepSeek 官方接口。",
            )
            return
        }
        if (active.apiKey.isBlank()) {
            _balanceState.value = BalanceState(
                error = "还没有填 API Key，先在档案里保存密钥再查余额。",
            )
            return
        }
        val profile = prefs.value.activeProfile()
        if (profile == null) {
            _balanceState.value = BalanceState(
                error = "还没有模型配置，先添加一个 DeepSeek 配置。",
            )
            return
        }
        _balanceState.value = BalanceState(loading = true)
        viewModelScope.launch {
            _balanceState.value = try {
                BalanceState(
                    info = chatClient.fetchBalance(
                        active, requestOptions(profile),
                    ),
                    queriedAt = System.currentTimeMillis(),
                )
            } catch (e: ChatException) {
                BalanceState(error = e.message)
            } catch (e: Exception) {
                BalanceState(
                    error = "查询余额失败：${e.message ?: e.javaClass.simpleName}",
                )
            }
        }
    }

    /** One-tap switch from retired DeepSeek models to replacements. */
    fun switchRetiredModel(profileId: String) {
        viewModelScope.launch {
            val profile = prefs.value.profiles.firstOrNull { it.id == profileId }
                ?: return@launch
            val models = profile.modelList()
            if (models.none { DeepSeek.isRetiredModel(it) }) return@launch
            val replaced = models.map { model ->
                DeepSeek.replacementFor(model) ?: model
            }.distinct()
            settingsStore.saveProfile(
                profile.copy(model = replaced.joinToString(",")),
                "",
            )
            _notice.value = "已切换到 " + replaced.joinToString("、") { model ->
                "${DeepSeek.displayName(model)}（$model）"
            }
        }
    }

    fun currentSessionMarkdown(): String? {
        val sessionId = _currentSessionId.value ?: return null
        val session = sessions.value.firstOrNull { it.id == sessionId }
        val msgs = messages.value
        if (msgs.isEmpty()) return null
        return buildString {
            append("# ").append(session?.title ?: "COGNARA 学习会话").append("\n\n")
            for (msg in msgs) {
                val who = when {
                    msg.role == "user" -> "我"
                    msg.speakerName != null -> msg.speakerName
                    else -> "COGNARA"
                }
                append("## ").append(who).append("\n\n")
                append(MemoryParser.stripForDisplay(msg.content)).append("\n\n")
            }
        }
    }

    // ---------- Export / import / clear ----------

    fun exportJson(onResult: (String) -> Unit) {
        if (_dataBusy.value) {
            _notice.value = "正在处理数据，请稍候再导出"
            return
        }
        viewModelScope.launch {
            // v0.7.0: full-database JSON assembly + pretty-printing off
            // main; onResult (file write) still runs on main as before.
            onResult(buildExportJson())
        }
    }

    /**
     * Full export payload shared by exportJson and backups. Trash rows
     * (deletedAt > 0) and everything hanging off them are excluded, and
     * prefs are stripped of every key / password / PIN hash / backup
     * bookkeeping field.
     */
    private suspend fun buildExportJson(): String =
        withContext(Dispatchers.Default) {
            val liveSessions = dao.allSessionsOnce()
                .filter { it.deletedAt == 0L }
            val liveSessionIds = liveSessions.map { it.id }.toSet()
            val liveMessages = dao.allMessagesOnce()
                .filter { it.sessionId in liveSessionIds }
            val liveMessageIds = liveMessages.map { it.id }.toSet()
            val liveCards = dao.allCardsOnce().filter { it.deletedAt == 0L }
            val liveSources = dao.allSourcesOnce()
                .filter { it.deletedAt == 0L }
            val liveWrong = dao.allWrongOnce().filter { it.deletedAt == 0L }
            JSONObject().apply {
                put("app", "COGNARA")
                // Export v10: + goals v0.18 fields + feedCards;
                // brief rides along inside prefs (not sensitive).
                put("version", 10)
                put("exportedAt", System.currentTimeMillis())
                put("sessions", JSONArray().apply {
                    liveSessions.forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.id); put("title", s.title)
                            put("createdAt", s.createdAt); put("updatedAt", s.updatedAt)
                            put("pinned", s.pinned); put("mode", s.mode); put("depth", s.depth)
                            put("roundtable", s.roundtable)
                            put("sourceIdsJson", s.sourceIdsJson)
                            put("webSearch", s.webSearch)
                            put("summary", s.summary ?: JSONObject.NULL)
                            put("summaryUpToMessageId", s.summaryUpToMessageId)
                            put("configId", s.configId ?: JSONObject.NULL)
                            put("autoDeleteDays", s.autoDeleteDays)
                            put("draft", s.draft)
                        })
                    }
                })
                put("messages", JSONArray().apply {
                    liveMessages.forEach { m ->
                        put(JSONObject().apply {
                            put("id", m.id); put("sessionId", m.sessionId)
                            put("role", m.role); put("content", m.content)
                            put("createdAt", m.createdAt)
                            put("speakerId", m.speakerId ?: JSONObject.NULL)
                            put("speakerName", m.speakerName ?: JSONObject.NULL)
                            put("speakerColor", m.speakerColor)
                            put("reasoning", m.reasoning ?: JSONObject.NULL)
                            put("modelName", m.modelName ?: JSONObject.NULL)
                            put("promptTokens", m.promptTokens)
                            put("completionTokens", m.completionTokens)
                            put("reasoningTokens", m.reasoningTokens)
                            put("cacheHitTokens", m.cacheHitTokens)
                            put("cacheMissTokens", m.cacheMissTokens)
                            put("toolCallsJson", m.toolCallsJson ?: JSONObject.NULL)
                            put(
                                "attachmentPath",
                                m.attachmentPath ?: JSONObject.NULL,
                            )
                            put(
                                "attachmentKind",
                                m.attachmentKind ?: JSONObject.NULL,
                            )
                        })
                    }
                })
                put("concepts", JSONArray().apply {
                    dao.allConceptsOnce().forEach { c ->
                        put(JSONObject().apply {
                            put("name", c.name); put("mastery", c.mastery)
                            put("misconception", c.misconception ?: JSONObject.NULL)
                            put("lastReviewedAt", c.lastReviewedAt)
                            put("nextReviewAt", c.nextReviewAt); put("updatedAt", c.updatedAt)
                            put("relationsJson", c.relationsJson)
                            put("createdAt", c.createdAt)
                        })
                    }
                })
                put("flashcards", JSONArray().apply {
                    liveCards.forEach { c ->
                        put(JSONObject().apply {
                            put("id", c.id); put("front", c.front); put("back", c.back)
                            put("concept", c.concept ?: JSONObject.NULL)
                            put("createdAt", c.createdAt); put("nextReviewAt", c.nextReviewAt)
                            put("intervalDays", c.intervalDays); put("ease", c.ease)
                            put("repetitions", c.repetitions); put("lapses", c.lapses)
                            put("lastReviewedAt", c.lastReviewedAt)
                            put("stability", c.stability); put("difficulty", c.difficulty)
                            put("fsrsState", c.fsrsState)
                        })
                    }
                })
                put("sources", JSONArray().apply {
                    liveSources.forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.id); put("title", s.title)
                            put("content", s.content)
                            put("createdAt", s.createdAt); put("updatedAt", s.updatedAt)
                            put("origin", s.origin)
                        })
                    }
                })
                put("wrongAnswers", JSONArray().apply {
                    liveWrong.forEach { w ->
                        put(JSONObject().apply {
                            put("id", w.id); put("question", w.question)
                            put("optionsJson", w.optionsJson)
                            put("selectedIndex", w.selectedIndex)
                            put("answerIndex", w.answerIndex)
                            put("explanation", w.explanation)
                            put("concept", w.concept ?: JSONObject.NULL)
                            put("createdAt", w.createdAt)
                            put("mastered", w.mastered); put("redoCount", w.redoCount)
                            put("state", w.state)
                            put("variantCount", w.variantCount)
                            put("variantCorrectCount", w.variantCorrectCount)
                            put("lastVariantAt", w.lastVariantAt)
                            put("nextRetestAt", w.nextRetestAt)
                            put("conqueredAt", w.conqueredAt)
                            put("lastAttemptAt", w.lastAttemptAt)
                        })
                    }
                })
                put("goals", JSONArray().apply {
                    dao.allGoalsOnce().forEach { g ->
                        put(JSONObject().apply {
                            put("id", g.id); put("title", g.title)
                            put("deadlineAt", g.deadlineAt)
                            put("dailyMinutes", g.dailyMinutes)
                            put("createdAt", g.createdAt); put("archived", g.archived)
                            // v0.18 GOALS fields (old backups lack them;
                            // import defaults keep them compatible).
                            put("category", g.category); put("notes", g.notes)
                            put("subtasksJson", g.subtasksJson)
                            put("linkedConceptsJson", g.linkedConceptsJson)
                            put("completedAt", g.completedAt)
                            put("xpAwarded", g.xpAwarded)
                            put("updatedAt", g.updatedAt)
                        })
                    }
                })
                put("goalTasks", JSONArray().apply {
                    dao.allGoalTasksOnce().forEach { t ->
                        put(JSONObject().apply {
                            put("id", t.id); put("goalId", t.goalId)
                            put("title", t.title); put("dateKey", t.dateKey)
                            put("done", t.done); put("xpAwarded", t.xpAwarded)
                            put("createdAt", t.createdAt)
                        })
                    }
                })
                dao.growthOnce()?.let { g ->
                    put("growth", JSONObject().apply {
                        put("xp", g.xp); put("streakDays", g.streakDays)
                        put("freezeCount", g.freezeCount)
                        put("lastActiveDateKey", g.lastActiveDateKey)
                        put("badgesJson", g.badgesJson)
                        put("totalQuizCorrect", g.totalQuizCorrect)
                        put("totalReviews", g.totalReviews)
                        put("totalTasksDone", g.totalTasksDone)
                    })
                }
                put("evidence", JSONArray().apply {
                    dao.allEvidenceOnce().forEach { e ->
                        put(JSONObject().apply {
                            put("id", e.id); put("concept", e.concept)
                            put("evidence", e.evidence)
                            put("confidence", e.confidence)
                            put("masteryAfter", e.masteryAfter)
                            put("createdAt", e.createdAt)
                            put("kind", e.kind); put("weight", e.weight)
                        })
                    }
                })
                put("longMemory", JSONArray().apply {
                    dao.allLongMemoryOnce().forEach { e ->
                        put(JSONObject().apply {
                            put("id", e.id); put("text", e.text)
                            put("kind", e.kind)
                            put("createdAt", e.createdAt)
                            put("updatedAt", e.updatedAt)
                        })
                    }
                })
                put("reminders", JSONArray().apply {
                    dao.allRemindersOnce().forEach { e ->
                        put(JSONObject().apply {
                            put("id", e.id); put("title", e.title)
                            put("triggerAt", e.triggerAt)
                            put("done", e.done); put("createdAt", e.createdAt)
                        })
                    }
                })
                put("diagnosisRecords", JSONArray().apply {
                    dao.allDiagnosisOnce().forEach { e ->
                        put(JSONObject().apply {
                            put("id", e.id); put("topic", e.topic)
                            put("createdAt", e.createdAt)
                            put("questionCount", e.questionCount)
                            put("correctCount", e.correctCount)
                            put("masteredConceptsJson", e.masteredConceptsJson)
                            put("gapConceptsJson", e.gapConceptsJson)
                            put("pathJson", e.pathJson)
                            put("summary", e.summary)
                        })
                    }
                })
                put("weeklyReports", JSONArray().apply {
                    dao.allWeeklyReportsOnce().forEach { e ->
                        put(JSONObject().apply {
                            put("id", e.id)
                            put("weekStartKey", e.weekStartKey)
                            put("weekEndKey", e.weekEndKey)
                            put("createdAt", e.createdAt)
                            put("updatedAt", e.updatedAt)
                            put("statsJson", e.statsJson)
                            put("reportText", e.reportText)
                            put("modelComment", e.modelComment ?: JSONObject.NULL)
                        })
                    }
                })
                put("quizAttempts", JSONArray().apply {
                    dao.allQuizAttemptsOnce()
                        .filter { it.messageId in liveMessageIds }
                        .forEach { e ->
                        put(JSONObject().apply {
                            put("messageId", e.messageId)
                            put("selectedIndex", e.selectedIndex)
                            put("correct", e.correct)
                            put("createdAt", e.createdAt)
                            put("concept", e.concept ?: JSONObject.NULL)
                            put("source", e.source)
                            put("questionIndex", e.questionIndex)
                            put("contentHash", e.contentHash)
                        })
                    }
                })
                put("planStates", JSONArray().apply {
                    dao.allPlanStatesOnce()
                        .filter { it.messageId in liveMessageIds }
                        .forEach { e ->
                        put(JSONObject().apply {
                            put("messageId", e.messageId)
                            put("checkedJson", e.checkedJson)
                        })
                    }
                })
                // v0.12 (export v9): live decks; trashed decks excluded
                // like every other trash table.
                put("decks", JSONArray().apply {
                    dao.allDecksOnce()
                        .filter { it.deletedAt == 0L }
                        .forEach { d ->
                            put(JSONObject().apply {
                                put("id", d.id); put("title", d.title)
                                put(
                                    "sessionId",
                                    d.sessionId?.takeIf { it in liveSessionIds }
                                        ?: JSONObject.NULL,
                                )
                                put("status", d.status)
                                put("outlineJson", d.outlineJson)
                                put("pagesJson", d.pagesJson)
                                put("createdAt", d.createdAt)
                                put("updatedAt", d.updatedAt)
                            })
                        }
                })
                // FEED v0.18: live feed cards (soft-deleted excluded
                // like trash; love/discuss taste rides along).
                put("feedCards", JSONArray().apply {
                    dao.allFeedOnce()
                        .filter { it.deletedAt == 0L }
                        .forEach { c ->
                            put(JSONObject().apply {
                                put("id", c.id); put("type", c.type)
                                put("title", c.title); put("body", c.body)
                                put("topic", c.topic); put("why", c.why)
                                put("actionPrompt", c.actionPrompt)
                                put("source", c.source)
                                put("loved", c.loved)
                                put("discussed", c.discussed)
                                put("discussedAt", c.discussedAt)
                                put("seen", c.seen)
                                put("createdAt", c.createdAt)
                            })
                        }
                })
                // Preferences without any API keys: forExport()
                // blanks every key/password/PIN hash and drops the
                // classroom resume snapshot; custom-tool / MCP
                // header values are stripped on top of it.
                val safePrefs = prefs.value.forExport().copy(
                    customToolsJson = CustomTools.toJson(
                        CustomTools.parse(prefs.value.customToolsJson),
                        includeHeaderValues = false,
                    ),
                    mcpServersJson = com.plenara.app.agent.McpServers.toJson(
                        com.plenara.app.agent.McpServers
                            .parse(prefs.value.mcpServersJson),
                        includeHeaderValues = false,
                    ),
                )
                put("prefs", JSONObject(safePrefs.toJson()))
            }.toString(2)
        }

    fun importJson(json: String) {
        if (_isStreaming.value) {
            _notice.value = "正在生成中，先停止或等回复完成再导入"
            return
        }
        if (_dataBusy.value) {
            _notice.value = "正在处理数据，请稍候"
            return
        }
        _dataBusy.value = true
        _dataStatus.value = "正在导入…"
        viewModelScope.launch {
            try {
                importJsonInternal(json, announce = true)
            } finally {
                _dataBusy.value = false
            }
        }
    }

    /**
     * Replaces all local data with [json] (export / backup payload).
     * Sensitive prefs fields from the file are never trusted: backup /
     * WebDAV passwords, the app-lock PIN hash, backup history and the
     * SAF tree URI are forced empty, custom-tool / MCP header values
     * are stripped, and trash markers are reset to live. Existing
     * provider profiles and keys on this device are kept. Returns
     * false without importing when validation fails.
     */
    private suspend fun importJsonInternal(
        json: String,
        announce: Boolean,
    ): Boolean {
        return withContext(Dispatchers.Default) {
            try {
                val root = JSONObject(json)
                // v0.15.0: never wipe data for a foreign / malformed
                // JSON. A real COGNARA/PLENARA export always carries the app
                // marker plus sessions/messages arrays.
                validatePlenaraExport(root)
                // v0.11.0 bugfix: validate FK closure BEFORE deleting
                // anything, so a malformed backup cannot wipe live data.
                val sessionIds = mutableSetOf<Long>()
                root.optJSONArray("sessions")?.let { array ->
                    for (i in 0 until array.length()) {
                        array.optJSONObject(i)?.let { sessionIds += it.optLong("id") }
                    }
                }
                root.optJSONArray("messages")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        require(o.optLong("sessionId") in sessionIds) {
                            "消息引用了不存在的会话"
                        }
                    }
                }
                // Imported session ids may collide with local ones:
                // in-memory drafts must not seed-block (or bleed
                // into) the imported rows' drafts.
                resetComposerDrafts()
                recordedQuizIdentities.clear()
                dao.deleteAllQuizAttempts()
                dao.deleteAllPlanStates()
                dao.deleteAllMessages()
                dao.deleteAllSessions()
                dao.deleteAllConcepts()
                dao.deleteAllCards()
                dao.deleteAllSources()
                dao.deleteAllWrongAnswers()
                dao.deleteAllGoalTasks()
                dao.deleteAllGoals()
                dao.deleteAllGrowth()
                runCatching { dao.deleteAllEmbeddings() }
                runCatching { dao.deleteAllLongMemory() }
                runCatching { dao.deleteAllEvidence() }
                runCatching { dao.deleteAllReminders() }
                runCatching { dao.deleteAllDiagnosisRecords() }
                runCatching { dao.deleteAllWeeklyReports() }
                runCatching { dao.deleteAllDecks() }
                runCatching { dao.deleteAllFeedCards() }
                root.optJSONArray("sessions")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertSessionWithId(
                            SessionEntity(
                                id = o.optLong("id"),
                                title = o.optString("title", "导入的会话"),
                                createdAt = o.optLong("createdAt"),
                                updatedAt = o.optLong("updatedAt"),
                                pinned = o.optBoolean("pinned"),
                                mode = o.optString("mode", "free"),
                                depth = o.optInt("depth", 2),
                                roundtable = o.optBoolean("roundtable"),
                                sourceIdsJson = o.optString("sourceIdsJson", "[]"),
                                webSearch = o.optBoolean("webSearch"),
                                summary = o.optString("summary")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                summaryUpToMessageId =
                                    o.optLong("summaryUpToMessageId"),
                                configId = o.optString("configId")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                // deletedAt intentionally ignored:
                                // imported rows are always live.
                                autoDeleteDays = o.optInt("autoDeleteDays")
                                    .takeIf { it in setOf(0, 1, 7, 30) } ?: 0,
                                draft = o.optString("draft"),
                            ),
                        )
                    }
                }
                root.optJSONArray("messages")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertMessageWithId(
                            MessageEntity(
                                id = o.optLong("id"),
                                sessionId = o.optLong("sessionId"),
                                role = o.optString("role", "user"),
                                content = o.optString("content"),
                                createdAt = o.optLong("createdAt"),
                                speakerId = o.optString("speakerId")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                speakerName = o.optString("speakerName")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                speakerColor = o.optLong("speakerColor"),
                                reasoning = o.optString("reasoning")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                modelName = o.optString("modelName")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                promptTokens = o.optInt("promptTokens"),
                                completionTokens = o.optInt("completionTokens"),
                                reasoningTokens = o.optInt("reasoningTokens"),
                                cacheHitTokens = o.optInt("cacheHitTokens"),
                                cacheMissTokens = o.optInt("cacheMissTokens"),
                                toolCallsJson = o.optString("toolCallsJson")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                // Imported paths are never trusted:
                                // they could point at private files.
                                attachmentPath = null,
                                attachmentKind = o.optString("attachmentKind")
                                    .takeIf { it.isNotBlank() && it != "null" },
                            ),
                        )
                    }
                }
                root.optJSONArray("concepts")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.upsertConcept(
                            ConceptEntity(
                                name = o.optString("name"),
                                mastery = o.optDouble("mastery", 0.0)
                                    .takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.0,
                                misconception = o.optString("misconception")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                lastReviewedAt = o.optLong("lastReviewedAt"),
                                nextReviewAt = o.optLong("nextReviewAt"),
                                updatedAt = o.optLong("updatedAt"),
                                relationsJson = o.optString("relationsJson", "[]"),
                                createdAt = o.optLong("createdAt"),
                            ),
                        )
                    }
                }
                root.optJSONArray("flashcards")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertCardWithId(
                            FlashcardEntity(
                                id = o.optLong("id"),
                                front = o.optString("front"),
                                back = o.optString("back"),
                                concept = o.optString("concept")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                createdAt = o.optLong("createdAt"),
                                nextReviewAt = o.optLong("nextReviewAt"),
                                intervalDays = o.optDouble("intervalDays", 1.0)
                                    .takeIf { it.isFinite() }?.coerceIn(0.01, 3650.0) ?: 1.0,
                                ease = o.optDouble("ease", 2.5)
                                    .takeIf { it.isFinite() }?.coerceIn(1.0, 5.0) ?: 2.5,
                                repetitions = o.optInt("repetitions"),
                                lapses = o.optInt("lapses"),
                                lastReviewedAt = o.optLong("lastReviewedAt"),
                                stability = o.optDouble("stability", 0.0)
                                    .takeIf { it.isFinite() }?.coerceIn(0.0, 36500.0) ?: 0.0,
                                difficulty = o.optDouble("difficulty", 5.0)
                                    .takeIf { it.isFinite() }?.coerceIn(1.0, 10.0) ?: 5.0,
                                fsrsState = o.optInt("fsrsState"),
                            ),
                        )
                    }
                }
                root.optJSONArray("sources")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertSourceWithId(
                            SourceEntity(
                                id = o.optLong("id"),
                                title = o.optString("title", "未命名资料"),
                                content = o.optString("content"),
                                createdAt = o.optLong("createdAt"),
                                updatedAt = o.optLong("updatedAt"),
                                origin = o.optString("origin", "粘贴"),
                            ),
                        )
                    }
                }
                root.optJSONArray("wrongAnswers")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertWrongWithId(
                            WrongAnswerEntity(
                                id = o.optLong("id"),
                                question = o.optString("question"),
                                optionsJson = o.optString("optionsJson", "[]"),
                                selectedIndex = o.optInt("selectedIndex"),
                                answerIndex = o.optInt("answerIndex"),
                                explanation = o.optString("explanation"),
                                concept = o.optString("concept")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                createdAt = o.optLong("createdAt"),
                                mastered = o.optBoolean("mastered"),
                                redoCount = o.optInt("redoCount"),
                                state = o.optString("state", "pending"),
                                variantCount = o.optInt("variantCount"),
                                variantCorrectCount = o.optInt("variantCorrectCount"),
                                lastVariantAt = o.optLong("lastVariantAt"),
                                nextRetestAt = o.optLong("nextRetestAt"),
                                conqueredAt = o.optLong("conqueredAt"),
                                lastAttemptAt = o.optLong("lastAttemptAt"),
                            ),
                        )
                    }
                }
                root.optJSONArray("goals")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertGoalWithId(
                            GoalEntity(
                                id = o.optLong("id"),
                                title = o.optString("title", "学习目标"),
                                deadlineAt = o.optLong("deadlineAt"),
                                dailyMinutes = o.optInt("dailyMinutes", 20),
                                createdAt = o.optLong("createdAt"),
                                archived = o.optBoolean("archived"),
                                // v0.18 GOALS: sanitize on the way in
                                // (category whitelist, JSON re-encoded
                                // through the tolerant parsers).
                                category = Goals.normalizeCategory(
                                    o.optString("category"),
                                ),
                                notes = o.optString("notes")
                                    .take(Goals.MAX_NOTES),
                                subtasksJson = Goals.subtasksToJson(
                                    Goals.parseSubtasks(
                                        o.optString("subtasksJson", "[]"),
                                    ),
                                ),
                                linkedConceptsJson =
                                    Goals.linkedConceptsToJson(
                                        Goals.parseLinkedConcepts(
                                            o.optString(
                                                "linkedConceptsJson", "[]",
                                            ),
                                        ),
                                    ),
                                completedAt = o.optLong("completedAt")
                                    .coerceAtLeast(0),
                                xpAwarded = o.optBoolean("xpAwarded"),
                                updatedAt = o.optLong("updatedAt")
                                    .coerceAtLeast(0),
                            ),
                        )
                    }
                }
                root.optJSONArray("goalTasks")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertGoalTaskWithId(
                            GoalTaskEntity(
                                id = o.optLong("id"),
                                goalId = o.optLong("goalId"),
                                title = o.optString("title"),
                                dateKey = o.optString("dateKey"),
                                done = o.optBoolean("done"),
                                xpAwarded = o.optBoolean("xpAwarded"),
                                createdAt = o.optLong("createdAt"),
                            ),
                        )
                    }
                }
                root.optJSONObject("growth")?.let { o ->
                    dao.upsertGrowth(
                        GrowthEntity(
                            xp = o.optInt("xp").coerceIn(0, 10_000_000),
                            streakDays = o.optInt("streakDays"),
                            freezeCount = o.optInt("freezeCount", 1),
                            lastActiveDateKey = o.optString("lastActiveDateKey"),
                            badgesJson = o.optString("badgesJson", "{}"),
                            totalQuizCorrect = o.optInt("totalQuizCorrect"),
                            totalReviews = o.optInt("totalReviews"),
                            totalTasksDone = o.optInt("totalTasksDone"),
                        ),
                    )
                }
                root.optJSONArray("evidence")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertEvidenceWithId(
                            ConceptEvidenceEntity(
                                id = o.optLong("id"),
                                concept = o.optString("concept"),
                                evidence = o.optString("evidence"),
                                confidence = o.optDouble("confidence", 0.5)
                                    .takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.5,
                                masteryAfter = o.optDouble("masteryAfter", 0.0)
                                    .takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.0,
                                createdAt = o.optLong("createdAt"),
                                kind = o.optString("kind", "model"),
                                weight = o.optDouble("weight", 0.0)
                                    .takeIf { it.isFinite() } ?: 0.0,
                            ),
                        )
                    }
                }
                root.optJSONArray("longMemory")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertLongMemoryWithId(
                            LongMemoryEntity(
                                id = o.optLong("id"),
                                text = o.optString("text"),
                                kind = o.optString("kind", "fact"),
                                createdAt = o.optLong("createdAt"),
                                updatedAt = o.optLong("updatedAt"),
                            ),
                        )
                    }
                }
                root.optJSONArray("reminders")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertReminderWithId(
                            ReminderEntity(
                                id = o.optLong("id"),
                                title = o.optString("title"),
                                triggerAt = o.optLong("triggerAt"),
                                done = o.optBoolean("done"),
                                createdAt = o.optLong("createdAt"),
                            ),
                        )
                    }
                }
                root.optJSONArray("diagnosisRecords")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertDiagnosisWithId(
                            com.plenara.app.data.DiagnosisRecordEntity(
                                id = o.optLong("id"),
                                topic = o.optString("topic"),
                                createdAt = o.optLong("createdAt"),
                                questionCount = o.optInt("questionCount"),
                                correctCount = o.optInt("correctCount"),
                                masteredConceptsJson = o.optString("masteredConceptsJson", "[]"),
                                gapConceptsJson = o.optString("gapConceptsJson", "[]"),
                                pathJson = o.optString("pathJson", "[]"),
                                summary = o.optString("summary"),
                            ),
                        )
                    }
                }
                root.optJSONArray("weeklyReports")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.insertWeeklyReportWithId(
                            com.plenara.app.data.WeeklyReportEntity(
                                id = o.optLong("id"),
                                weekStartKey = o.optString("weekStartKey"),
                                weekEndKey = o.optString("weekEndKey"),
                                createdAt = o.optLong("createdAt"),
                                updatedAt = o.optLong("updatedAt"),
                                statsJson = o.optString("statsJson", "{}"),
                                reportText = o.optString("reportText"),
                                modelComment = o.optString("modelComment")
                                    .takeIf { it.isNotBlank() && it != "null" },
                            ),
                        )
                    }
                }
                root.optJSONArray("quizAttempts")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.upsertQuizAttempt(
                            QuizAttemptEntity(
                                messageId = o.optLong("messageId"),
                                selectedIndex = o.optInt("selectedIndex"),
                                correct = o.optBoolean("correct"),
                                createdAt = o.optLong("createdAt"),
                                concept = o.optString("concept")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                source = o.optString("source", "quiz"),
                                // Absent in pre-v11 exports: legacy
                                // question-0 row with empty hash.
                                questionIndex = o.optInt("questionIndex")
                                    .coerceAtLeast(0),
                                contentHash = o.optString("contentHash"),
                            ),
                        )
                    }
                }
                root.optJSONArray("planStates")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        dao.upsertPlanState(
                            PlanStateEntity(
                                o.optLong("messageId"),
                                o.optString("checkedJson", "[]"),
                            ),
                        )
                    }
                }
                // v0.12: decks (absent in v8 exports -> none). Trash
                // markers are never trusted; imported decks are live,
                // and a sessionId pointing at a missing session is
                // dropped (provenance only, no FK).
                root.optJSONArray("decks")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        val title = o.optString("title").trim()
                        if (title.isEmpty()) continue
                        dao.insertDeckWithId(
                            DeckEntity(
                                id = o.optLong("id"),
                                title = title.take(200),
                                sessionId = o.optLong("sessionId")
                                    .takeIf { it in sessionIds },
                                status = o.optString("status")
                                    .takeIf { it in DeckStatus.ALL }
                                    ?: DeckStatus.READY,
                                outlineJson = o.optString("outlineJson", "[]")
                                    .takeIf {
                                        runCatching { JSONArray(it) }.isSuccess
                                    } ?: "[]",
                                pagesJson = o.optString("pagesJson", "[]")
                                    .takeIf {
                                        runCatching { JSONArray(it) }.isSuccess
                                    } ?: "[]",
                                createdAt = o.optLong("createdAt"),
                                updatedAt = o.optLong("updatedAt"),
                                deletedAt = 0L,
                            ),
                        )
                    }
                }
                // FEED v0.18: feed cards (absent in older exports ->
                // none). Soft-delete markers are never exported, so
                // imported cards are always live; brief arrives via
                // prefs below.
                root.optJSONArray("feedCards")?.let { array ->
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        val title = o.optString("title").trim()
                        if (title.isEmpty()) continue
                        dao.insertFeedCardWithId(
                            FeedCardEntity(
                                id = o.optLong("id"),
                                type = com.plenara.app.agent.FeedCardTypes
                                    .normalize(o.optString("type")),
                                title = title.take(120),
                                body = o.optString("body").take(2000),
                                topic = o.optString("topic").take(80),
                                why = o.optString("why").take(500),
                                actionPrompt = o.optString("actionPrompt")
                                    .take(1200),
                                source = o.optString("source")
                                    .takeIf {
                                        it == FeedCards.SOURCE_LOCAL
                                    } ?: FeedCards.SOURCE_MODEL,
                                loved = o.optBoolean("loved"),
                                discussed = o.optBoolean("discussed"),
                                discussedAt = o.optLong("discussedAt"),
                                seen = o.optBoolean("seen"),
                                createdAt = o.optLong("createdAt"),
                                deletedAt = 0L,
                            ),
                        )
                    }
                }
                root.optJSONObject("prefs")?.let { prefsJson ->
                    val imported = appPreferencesFromJson(prefsJson.toString())
                    // Keep existing profiles/keys; import the rest.
                    // Sensitive fields are forced empty so a crafted
                    // backup cannot inject a PIN, passwords or a SAF
                    // tree grant; the app lock turns off with its hash.
                    settingsStore.update { current ->
                        imported.copy(
                            profiles = current.profiles,
                            activeProfileId = current.activeProfileId,
                            searchEncryptedKey = current.searchEncryptedKey,
                            customToolsJson = CustomTools.toJson(
                                CustomTools.parse(imported.customToolsJson),
                                includeHeaderValues = false,
                            ),
                            mcpServersJson =
                                com.plenara.app.agent.McpServers.toJson(
                                    com.plenara.app.agent.McpServers
                                        .parse(imported.mcpServersJson),
                                    includeHeaderValues = false,
                                ),
                            backupEncryptedPassword = "",
                            backupHistoryJson = "[]",
                            backupTreeUri = "",
                            webdavEncryptedPassword = "",
                            appLockPinHash = "",
                            appLockEnabled = false,
                            // A crafted backup must not inject an
                            // in-progress classroom (answers included).
                            classroomResumeJson = "",
                        )
                    }
                }
                _currentSessionId.value = null
                _appLocked.value = false
                _webdavConflictAt.value = 0L
                pendingWebdavRestoreName = null
                _dataStatus.value = "导入完成"
                if (announce) _notice.value = "导入完成"
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _dataStatus.value = "导入失败：文件格式不正确"
                if (announce) {
                    _error.value =
                        "导入失败：文件格式不正确（${e.message ?: e.javaClass.simpleName}）"
                }
                false
            }
        }
    }

    /**
     * Wipes everything: all tables, cache / generated / image and
     * other app files, local backup documents (best effort via SAF),
     * scheduled reminder alarms, and all prefs via resetAll (keys,
     * PIN, WebDAV and backup passwords go with them; onboardingDone
     * resets so the app returns to onboarding).
     */
    fun clearAllData() {
        if (_dataBusy.value) {
            _notice.value = "正在处理数据，请稍候"
            return
        }
        _dataBusy.value = true
        _dataStatus.value = "正在清空全部数据…"
        viewModelScope.launch {
            try {
                dataMutex.withLock {
                    if (_isStreaming.value) stopGeneration()
                    val p = settingsStore.currentPrefs()
                    val history = parseBackupHistory(p.backupHistoryJson)
                    // Drop queued optimistic pref writes first, or the
                    // coalesced flush would resurrect settings (and
                    // onboardingDone) right after the reset.
                    prefFlushJob?.cancel()
                    synchronized(pendingPrefTransforms) {
                        pendingPrefTransforms.clear()
                        flushedPrefTransforms.clear()
                    }
                    optimisticPrefs.value = null
                    runCatching {
                        dao.allRemindersOnce().forEach { reminder ->
                            ReminderScheduler.cancel(
                                getApplication(), reminder.id,
                            )
                        }
                        ReminderScheduler.cancelDailyReview(getApplication())
                    }
                    dao.deleteAllQuizAttempts()
                    dao.deleteAllPlanStates()
                    dao.deleteAllMessages()
                    dao.deleteAllSessions()
                    dao.deleteAllConcepts()
                    dao.deleteAllCards()
                    dao.deleteAllSources()
                    dao.deleteAllWrongAnswers()
                    dao.deleteAllGoalTasks()
                    dao.deleteAllGoals()
                    dao.deleteAllGrowth()
                    runCatching { dao.deleteAllEmbeddings() }
                    runCatching { dao.deleteAllLongMemory() }
                    runCatching { dao.deleteAllEvidence() }
                    runCatching { dao.deleteAllReminders() }
                    runCatching { dao.deleteAllDiagnosisRecords() }
                    runCatching { dao.deleteAllWeeklyReports() }
                    runCatching { dao.deleteAllDecks() }
                    runCatching { dao.deleteAllFeedCards() }
                    withContext(Dispatchers.IO) {
                        val app = getApplication<Application>()
                        StorageScanner.clearCache(app)
                        StorageScanner.clearGenerated(app)
                        StorageScanner.clearImageAttachments(app)
                        clearOtherAppFiles(app)
                        history.filterNot { it.remote }
                            .forEach { deleteDocumentQuiet(it.uri) }
                        releaseBackupTreePermission(p.backupTreeUri)
                    }
                    settingsStore.resetAll()
                    resetComposerDrafts()
                    recordedQuizIdentities.clear()
                    _currentSessionId.value = null
                    _selectedSourceIds.value = emptySet()
                    _selectedConfigId.value = null
                    _appLocked.value = false
                    _webdavConflictAt.value = 0L
                    pendingWebdavRestoreName = null
                    _webdavStatus.value = null
                    _storageState.value = StorageUiState()
                    _error.value = null
                    _dataStatus.value = "全部数据已清空"
                    _notice.value = "全部数据已清空"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message =
                    "清空失败：${e.message ?: e.javaClass.simpleName}"
                _dataStatus.value = message
                _notice.value = message
            } finally {
                _dataBusy.value = false
            }
        }
    }

    // ---------- v0.11.1 草稿 / 回收站 / 备份 / WebDAV / 存储 / 应用锁 ----------

    // ---- 草稿 ----

    /**
     * Draft the composer should show for [sessionId] (null = new
     * session), or null when it is not loaded yet — the caller
     * must wait instead of blanking the field. Falls back to the
     * stored session row and seeds the store with it.
     */
    fun composerDraft(sessionId: Long?): String? =
        composerDrafts.get(sessionId) ?: sessionId?.let { id ->
            sessions.value.firstOrNull { it.id == id }?.draft
                ?.also { composerDrafts.seed(id, it) }
        }

    /**
     * Composer draft autosave: the store updates synchronously
     * (switching away and back inside the debounce window reads
     * the newest text, never a stale DB row); persistence is
     * debounced per key — DB for real sessions, SharedPreferences
     * for the uncreated/new session.
     */
    fun onDraftChanged(sessionId: Long?, text: String) {
        val key = composerDrafts.key(sessionId)
        // Switching sessions inside the debounce window flushes
        // every other pending draft immediately, so the previous
        // session's last keystrokes reach the DB instead of
        // waiting out (or dying with) their debounce job.
        val pendingOthers = synchronized(draftPersistJobs) {
            val others = draftPersistJobs.keys.filter { it != key }
            others.forEach { draftPersistJobs.remove(it)?.cancel() }
            others
        }
        pendingOthers.forEach { persistDraft(it, commit = true) }
        if (!composerDrafts.update(sessionId, text)) return
        scheduleDraftPersist(key)
    }

    /** Writes the draft immediately (leaving the session / background). */
    fun flushDraft(sessionId: Long?, text: String) {
        composerDrafts.update(sessionId, text)
        val key = composerDrafts.key(sessionId)
        synchronized(draftPersistJobs) { draftPersistJobs.remove(key) }
            ?.cancel()
        persistDraft(key, commit = true)
    }

    /**
     * The new session just became real session [sessionId]: claim
     * text typed after tapping send for it (see
     * [ComposerDraftStore.claimNewSession]) and persist both keys.
     * Returns the draft the composer should now show.
     */
    fun claimNewSessionDraft(sessionId: Long): String {
        val shown = composerDrafts.claimNewSession(sessionId)
        persistDraft(ComposerDraftStore.NEW_SESSION_KEY, commit = true)
        scheduleDraftPersist(sessionId)
        return shown
    }

    private fun scheduleDraftPersist(key: Long) {
        synchronized(draftPersistJobs) {
            draftPersistJobs.remove(key)?.cancel()
            draftPersistJobs[key] = viewModelScope.launch {
                delay(DRAFT_PERSIST_DEBOUNCE_MS)
                // Persist the store's latest value, not the text
                // captured at schedule time: a flush/clear landing
                // inside the window must never be overwritten by
                // this older job.
                persistDraft(key, commit = false)
                synchronized(draftPersistJobs) {
                    draftPersistJobs.remove(key)
                }
            }
        }
    }

    private fun persistDraft(key: Long, commit: Boolean) {
        val text = composerDrafts.get(
            if (key == ComposerDraftStore.NEW_SESSION_KEY) null else key,
        ) ?: return
        if (key == ComposerDraftStore.NEW_SESSION_KEY) {
            runCatching {
                val editor = getApplication<Application>()
                    .getSharedPreferences(
                        COMPOSER_DRAFT_PREFS, Context.MODE_PRIVATE,
                    )
                    .edit()
                if (text.isEmpty()) {
                    editor.remove(NEW_SESSION_DRAFT_KEY)
                } else {
                    editor.putString(NEW_SESSION_DRAFT_KEY, text)
                }
                // commit on flush (background/switch): a tiny string,
                // and process death right after must not lose it.
                if (commit) editor.commit() else editor.apply()
            }
        } else {
            viewModelScope.launch {
                // Read latest at write time: an older queued write
                // must never land after a newer draft; absent key
                // (import/clear reset) writes nothing.
                val latest = composerDrafts.get(key) ?: return@launch
                dao.updateSessionDraft(key, latest)
            }
        }
    }

    /** Cancels any pending autosave and clears the stored draft. */
    private fun clearDraft(sessionId: Long?) {
        composerDrafts.clear(sessionId)
        val key = composerDrafts.key(sessionId)
        synchronized(draftPersistJobs) { draftPersistJobs.remove(key) }
            ?.cancel()
        persistDraft(key, commit = true)
    }

    /**
     * Clears the draft only if it still holds [expected] — used by
     * send(), so a programmatic send never erases an unrelated
     * composer draft and post-send typing survives.
     */
    private fun clearDraftIfMatches(sessionId: Long?, expected: String) {
        if (!composerDrafts.clearIfMatches(sessionId, expected)) return
        val key = composerDrafts.key(sessionId)
        synchronized(draftPersistJobs) { draftPersistJobs.remove(key) }
            ?.cancel()
        persistDraft(key, commit = true)
    }

    /** Drops all composer drafts (import / clear-all). */
    private fun resetComposerDrafts() {
        synchronized(draftPersistJobs) {
            draftPersistJobs.values.forEach { it.cancel() }
            draftPersistJobs.clear()
        }
        composerDrafts.reset()
        runCatching {
            getApplication<Application>()
                .getSharedPreferences(
                    COMPOSER_DRAFT_PREFS, Context.MODE_PRIVATE,
                )
                .edit().remove(NEW_SESSION_DRAFT_KEY).apply()
        }
    }

    fun setSessionAutoDeleteDays(id: Long, days: Int) {
        viewModelScope.launch {
            dao.setSessionAutoDelete(id, days.coerceIn(0, 3650))
        }
    }

    // ---- 回收站 ----

    fun restoreTrashSession(id: Long) {
        viewModelScope.launch {
            dao.restoreSession(id)
            _notice.value = "会话已恢复"
        }
    }

    fun restoreTrashSource(id: Long) {
        viewModelScope.launch {
            dao.restoreSource(id)
            _notice.value = "资料已恢复"
        }
    }

    fun restoreTrashWrong(id: Long) {
        viewModelScope.launch {
            dao.restoreWrong(id)
            _notice.value = "错题已恢复"
        }
    }

    fun restoreTrashCard(id: Long) {
        viewModelScope.launch {
            dao.restoreCard(id)
            _notice.value = "闪卡已恢复"
        }
    }

    fun purgeTrashSession(id: Long) {
        viewModelScope.launch {
            // Messages / plan states / quiz attempts cascade or are
            // keyed by message id and filtered out of every export.
            dao.deleteSession(id)
            clearDraft(id)
            if (_currentSessionId.value == id) _currentSessionId.value = null
            _notice.value = "已彻底删除"
        }
    }

    fun purgeTrashSource(id: Long) {
        viewModelScope.launch {
            dao.deleteSource(id)
            runCatching { dao.deleteEmbeddingsForSource(id) }
            _selectedSourceIds.value = _selectedSourceIds.value - id
            _notice.value = "已彻底删除"
        }
    }

    fun purgeTrashWrong(id: Long) {
        viewModelScope.launch {
            dao.deleteWrongAnswer(id)
            _notice.value = "已彻底删除"
        }
    }

    fun purgeTrashCard(id: Long) {
        viewModelScope.launch {
            dao.deleteCard(id)
            _notice.value = "已彻底删除"
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            val trashedSourceIds =
                dao.observeTrashSources().first().map { it.id }
            val removed = dao.purgeExpiredTrashSessions(Long.MAX_VALUE) +
                dao.purgeExpiredTrashSources(Long.MAX_VALUE) +
                dao.purgeExpiredTrashWrong(Long.MAX_VALUE) +
                dao.purgeExpiredTrashCards(Long.MAX_VALUE) +
                dao.purgeExpiredTrashDecks(Long.MAX_VALUE)
            trashedSourceIds.forEach { sourceId ->
                runCatching { dao.deleteEmbeddingsForSource(sourceId) }
            }
            _notice.value = if (removed > 0) {
                "回收站已清空（$removed 项）"
            } else {
                "回收站已经是空的"
            }
        }
    }

    // ---- 本地备份 (SAF) ----

    fun setBackupTreeUri(uri: String) {
        updatePrefs { it.copy(backupTreeUri = uri) }
        _notice.value = if (uri.isBlank()) {
            "备份文件夹已清除"
        } else {
            "备份文件夹已设置"
        }
    }

    /**
     * Stores the backup password Keystore-encrypted in prefs (it is
     * stripped from every export). An empty password clears it.
     */
    fun setBackupPassword(password: String) {
        if (password.isEmpty()) {
            updatePrefs { it.copy(backupEncryptedPassword = "") }
            _notice.value = "备份密码已清除"
            return
        }
        viewModelScope.launch {
            val encrypted = withContext(Dispatchers.Default) {
                runCatching { KeystoreCrypto.encrypt(password) }.getOrNull()
            }
            if (encrypted == null) {
                _notice.value = "备份密码保存失败，请重试"
            } else {
                updatePrefs { it.copy(backupEncryptedPassword = encrypted) }
                _notice.value = "备份密码已加密保存"
            }
        }
    }

    fun backupNow() {
        if (_dataBusy.value) {
            _notice.value = "正在处理数据，请稍候"
            return
        }
        _dataBusy.value = true
        _dataStatus.value = "正在备份…"
        viewModelScope.launch {
            try {
                val message = performBackup(auto = false)
                _dataStatus.value = message
                _notice.value = message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = "备份失败：${e.message ?: e.javaClass.simpleName}"
                _dataStatus.value = message
                _notice.value = message
            } finally {
                _dataBusy.value = false
            }
        }
    }

    fun restoreBackup(record: BackupRecord, password: String) {
        if (_isStreaming.value) {
            _notice.value = "正在生成中，先停止或等回复完成再恢复"
            return
        }
        if (_dataBusy.value) {
            _notice.value = "正在处理数据，请稍候"
            return
        }
        _dataBusy.value = true
        _dataStatus.value = "正在恢复备份…"
        viewModelScope.launch {
            try {
                val message = dataMutex.withLock {
                    val text = withContext(Dispatchers.IO) {
                        readDocumentText(record.uri)
                    }
                    if (text == null) {
                        "读取备份文件失败，文件可能已被移动或删除"
                    } else {
                        decryptAndImport(text, password, record.name)
                    }
                }
                _dataStatus.value = message
                _notice.value = message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = "恢复失败：${e.message ?: e.javaClass.simpleName}"
                _dataStatus.value = message
                _notice.value = message
            } finally {
                _dataBusy.value = false
            }
        }
    }

    fun deleteBackup(record: BackupRecord) {
        viewModelScope.launch {
            val removedFile = if (record.remote) {
                false
            } else {
                withContext(Dispatchers.IO) {
                    deleteDocumentQuiet(record.uri)
                }
            }
            updatePrefs { current ->
                current.copy(
                    backupHistoryJson = backupHistoryToJson(
                        parseBackupHistory(current.backupHistoryJson)
                            .filterNot { it.uri == record.uri },
                    ),
                )
            }
            val message = when {
                record.remote -> "远端备份记录已移除（服务器上的文件未删除）"
                removedFile -> "备份文件已删除"
                else -> "备份记录已移除（文件可能已不存在）"
            }
            _dataStatus.value = message
            _notice.value = message
        }
    }

    /**
     * Startup auto-backup check; returns a user-facing message when a
     * backup was due (done or blocked), null when not due / disabled.
     */
    private suspend fun maybeAutoBackup(): String? {
        val p = settingsStore.currentPrefs()
        val intervalMs = when (p.autoBackupMode) {
            "daily" -> DAY_MS
            "weekly" -> 7 * DAY_MS
            else -> return null
        }
        if (System.currentTimeMillis() - p.lastAutoBackupAt < intervalMs) {
            return null
        }
        if (p.backupTreeUri.isBlank()) {
            return "自动备份已到期，但还没有选择备份文件夹，请在设置中选择"
        }
        if (p.backupEncryptEnabled && p.backupEncryptedPassword.isBlank()) {
            return "自动备份已到期，但加密备份还没有设置密码，请在设置中设置"
        }
        _dataBusy.value = true
        _dataStatus.value = "正在自动备份…"
        return try {
            val message = performBackup(auto = true)
            _dataStatus.value = message
            message
        } finally {
            _dataBusy.value = false
        }
    }

    /**
     * Writes one backup document into the SAF tree, records it in
     * prefs history, stamps lastAutoBackupAt and rotates local
     * backups to the newest 7 (older documents are deleted).
     * Returns a user-facing result message; never throws except
     * cancellation.
     */
    private suspend fun performBackup(auto: Boolean): String =
        dataMutex.withLock {
            val p = settingsStore.currentPrefs()
            if (p.backupTreeUri.isBlank()) {
                return@withLock "还没有选择备份文件夹，请先选择备份位置"
            }
            val (content, encrypted) = buildBackupContent(p)
                ?: return@withLock "加密备份还没有设置密码，请先设置备份密码"
            val now = System.currentTimeMillis()
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(Date(now))
            val fileName = "cognara-backup-$stamp" +
                if (encrypted) ".enc.json" else ".json"
            val bytes = content.toByteArray(Charsets.UTF_8)
            val documentUri = withContext(Dispatchers.IO) {
                writeBackupDocument(p.backupTreeUri, fileName, bytes)
            } ?: return@withLock "写入备份文件夹失败，请检查文件夹权限后重试"
            val actualName = withContext(Dispatchers.IO) {
                queryDocumentName(documentUri)
            } ?: fileName
            val record = BackupRecord(
                uri = documentUri.toString(),
                name = actualName,
                createdAt = now,
                sizeBytes = bytes.size.toLong(),
                encrypted = encrypted,
                remote = false,
            )
            val existing = parseBackupHistory(p.backupHistoryJson)
            val local = listOf(record) + existing.filterNot { it.remote }
            val keep = local.take(7)
            val drop = local.drop(7)
            if (drop.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    drop.forEach { deleteDocumentQuiet(it.uri) }
                }
            }
            val history = (keep + existing.filter { it.remote })
                .sortedByDescending { it.createdAt }
            updatePrefs { current ->
                current.copy(
                    backupHistoryJson = backupHistoryToJson(history),
                    lastAutoBackupAt = now,
                )
            }
            if (auto) "已自动备份：$actualName" else "备份完成：$actualName"
        }

    /**
     * Current backup payload as (content, encrypted); null only when
     * encryption is on but no usable backup password is stored, so a
     * backup never silently falls back to plaintext.
     */
    private suspend fun buildBackupContent(
        p: AppPreferences,
    ): Pair<String, Boolean>? {
        val plain = buildExportJson()
        if (!p.backupEncryptEnabled) return plain to false
        val password = decryptStoredSecret(p.backupEncryptedPassword)
        if (password.isNullOrEmpty()) return null
        val encrypted = withContext(Dispatchers.Default) {
            BackupCrypto.encrypt(plain, password)
        }
        return encrypted to true
    }

    /** Decrypts a Keystore-stored secret off the main thread. */
    private suspend fun decryptStoredSecret(stored: String): String? =
        if (stored.isBlank()) {
            null
        } else {
            withContext(Dispatchers.Default) {
                KeystoreCrypto.decrypt(stored)
            }
        }

    /**
     * Decrypts [text] when it is an encrypted envelope, then imports
     * it. A wrong / missing password imports nothing.
     */
    private suspend fun decryptAndImport(
        text: String,
        password: String,
        sourceName: String,
    ): String {
        val plain = withContext(Dispatchers.Default) {
            when {
                !BackupCrypto.isEncrypted(text) -> text
                password.isEmpty() -> null
                else -> BackupCrypto.decrypt(text, password)
            }
        } ?: return if (password.isEmpty()) {
            "这是加密备份，请输入备份密码后恢复"
        } else {
            "备份密码不正确或文件已损坏，未恢复任何数据"
        }
        val ok = importJsonInternal(plain, announce = false)
        return if (ok) {
            "已从 $sourceName 恢复"
        } else {
            "恢复失败：备份内容格式不正确，未导入"
        }
    }

    private fun parseBackupHistory(json: String): List<BackupRecord> =
        runCatching {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val uri = o.optString("uri")
                    if (uri.isBlank()) continue
                    add(
                        BackupRecord(
                            uri = uri,
                            name = o.optString("name"),
                            createdAt = o.optLong("createdAt"),
                            sizeBytes = o.optLong("sizeBytes"),
                            encrypted = o.optBoolean("encrypted"),
                            remote = o.optBoolean("remote"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
            .sortedByDescending { it.createdAt }

    private fun backupHistoryToJson(list: List<BackupRecord>): String =
        JSONArray().apply {
            list.forEach { record ->
                put(
                    JSONObject().apply {
                        put("uri", record.uri)
                        put("name", record.name)
                        put("createdAt", record.createdAt)
                        put("sizeBytes", record.sizeBytes)
                        put("encrypted", record.encrypted)
                        put("remote", record.remote)
                    },
                )
            }
        }.toString()

    private fun contentResolver() =
        getApplication<Application>().contentResolver

    /** Creates and writes one document in the SAF tree; IO thread only. */
    private fun writeBackupDocument(
        treeUri: String,
        fileName: String,
        bytes: ByteArray,
    ): Uri? {
        return try {
            val tree = Uri.parse(treeUri)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(
                tree, DocumentsContract.getTreeDocumentId(tree),
            )
            val documentUri = DocumentsContract.createDocument(
                contentResolver(), parentUri, "application/json", fileName,
            ) ?: return null
            val written = runCatching {
                contentResolver().openOutputStream(documentUri)?.use { output ->
                    output.write(bytes)
                    output.flush()
                } != null
            }.getOrDefault(false)
            if (!written) {
                deleteDocumentQuiet(documentUri.toString())
                return null
            }
            documentUri
        } catch (e: Exception) {
            null
        }
    }

    /** Reads a SAF document as UTF-8 text; IO thread only. */
    private fun readDocumentText(uri: String): String? = try {
        contentResolver().openInputStream(Uri.parse(uri))?.use { input ->
            input.bufferedReader(Charsets.UTF_8).readText()
        }
    } catch (e: Exception) {
        null
    }

    /** Best-effort SAF document delete; IO thread only. */
    private fun deleteDocumentQuiet(uri: String): Boolean = try {
        DocumentsContract.deleteDocument(contentResolver(), Uri.parse(uri))
    } catch (e: Exception) {
        false
    }

    private fun queryDocumentName(uri: Uri): String? = runCatching {
        contentResolver().query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Deletes filesDir content except the DataStore directory. IO only. */
    private fun clearOtherAppFiles(app: Application) {
        runCatching {
            app.filesDir.listFiles()?.forEach { child ->
                if (child.name != "datastore") {
                    runCatching { child.deleteRecursively() }
                }
            }
        }
    }

    private fun releaseBackupTreePermission(treeUri: String) {
        if (treeUri.isBlank()) return
        runCatching {
            contentResolver().releasePersistableUriPermission(
                Uri.parse(treeUri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    // ---- WebDAV ----

    /**
     * Saves WebDAV settings. A null [password] keeps the stored one,
     * an empty password clears it, otherwise it is Keystore-encrypted.
     */
    fun saveWebDav(
        url: String,
        user: String,
        password: String?,
        allowHttp: Boolean,
        enabled: Boolean,
    ) {
        viewModelScope.launch {
            val encryptedPassword: String? = when {
                password == null -> null
                password.isEmpty() -> ""
                else -> withContext(Dispatchers.Default) {
                    runCatching { KeystoreCrypto.encrypt(password) }
                        .getOrNull()
                }
            }
            if (password != null && password.isNotEmpty() &&
                encryptedPassword == null
            ) {
                _webdavStatus.value = "WebDAV 密码保存失败，请重试"
                return@launch
            }
            updatePrefs { current ->
                current.copy(
                    webdavUrl = url.trim(),
                    webdavUser = user.trim(),
                    webdavAllowHttp = allowHttp,
                    webdavEnabled = enabled,
                    webdavEncryptedPassword = encryptedPassword
                        ?: current.webdavEncryptedPassword,
                )
            }
            _webdavStatus.value = "WebDAV 设置已保存"
            _notice.value = "WebDAV 设置已保存"
        }
    }

    fun testWebDav() {
        if (_webdavBusy.value) return
        _webdavBusy.value = true
        _webdavStatus.value = "正在测试连接…"
        viewModelScope.launch {
            try {
                val p = settingsStore.currentPrefs()
                _webdavStatus.value = webDavClient(p).test().message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _webdavStatus.value =
                    "连接测试失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                _webdavBusy.value = false
            }
        }
    }

    fun uploadWebDavBackup() {
        if (_webdavBusy.value) return
        _webdavBusy.value = true
        _webdavStatus.value = "正在上传备份…"
        viewModelScope.launch {
            try {
                val p = settingsStore.currentPrefs()
                val (content, encrypted) = buildBackupContent(p)
                    ?: run {
                        _webdavStatus.value =
                            "加密备份还没有设置密码，请先设置备份密码"
                        return@launch
                    }
                val fileName = if (encrypted) {
                    "cognara-latest.enc.json"
                } else {
                    "cognara-latest.json"
                }
                val result = webDavClient(p).upload(
                    fileName, content.toByteArray(Charsets.UTF_8),
                )
                if (result.ok) {
                    val now = System.currentTimeMillis()
                    updatePrefs { it.copy(lastWebdavSyncAt = now) }
                }
                _webdavStatus.value = result.message
                _notice.value = result.message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _webdavStatus.value =
                    "上传失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                _webdavBusy.value = false
            }
        }
    }

    /**
     * Downloads the newest remote backup and restores it. When the
     * remote copy is not newer than the local baseline (last sync /
     * last local backup) and local sessions were touched after the
     * remote mtime, nothing is restored: [webdavConflictAt] is set to
     * the remote mtime for UI confirmation, and a second call with
     * [force] = true overwrites. Encrypted remote backups decrypt
     * with the stored backup password.
     */
    fun downloadWebDavRestore(force: Boolean = false) {
        if (_isStreaming.value) {
            _notice.value = "正在生成中，先停止或等回复完成再恢复"
            return
        }
        if (_webdavBusy.value || _dataBusy.value) {
            _notice.value = "正在处理数据，请稍候"
            return
        }
        _webdavBusy.value = true
        _dataBusy.value = true
        _webdavStatus.value = "正在查找远端备份…"
        viewModelScope.launch {
            try {
                val p = settingsStore.currentPrefs()
                val client = webDavClient(p)
                val backups = client.listBackups().filter { (name, _) ->
                    (name.startsWith("cognara-") || name.startsWith("plenara-")) &&
                        name.endsWith(".json")
                }
                if (backups.isEmpty()) {
                    _webdavStatus.value = "远端没有找到备份，请先上传一次"
                    return@launch
                }
                val pendingName = pendingWebdavRestoreName
                val (fileName, remoteMtime) = if (force &&
                    pendingName != null
                ) {
                    backups.firstOrNull { it.first == pendingName }
                        ?: backups.first()
                } else {
                    backups.first()
                }
                if (!force && remoteMtime > 0L) {
                    val localBaseline =
                        maxOf(p.lastWebdavSyncAt, p.lastAutoBackupAt)
                    val localDataAt = dao.allSessionsOnce()
                        .fold(0L) { acc, session ->
                            maxOf(acc, session.updatedAt)
                        }
                    if (remoteMtime <= localBaseline &&
                        localDataAt > remoteMtime
                    ) {
                        pendingWebdavRestoreName = fileName
                        _webdavConflictAt.value = remoteMtime
                        val stamp = SimpleDateFormat(
                            "yyyy-MM-dd HH:mm", Locale.US,
                        ).format(Date(remoteMtime))
                        _webdavStatus.value =
                            "远端备份（$stamp）不比本地新，本地有更新的数据。" +
                                "确认要用远端备份覆盖恢复吗？"
                        return@launch
                    }
                }
                _webdavStatus.value = "正在下载远端备份…"
                val bytes = client.download(fileName)
                if (bytes == null) {
                    _webdavStatus.value = "下载远端备份失败，请检查网络后重试"
                    return@launch
                }
                val text = withContext(Dispatchers.Default) {
                    String(bytes, Charsets.UTF_8)
                }
                val password =
                    decryptStoredSecret(p.backupEncryptedPassword) ?: ""
                val message = dataMutex.withLock {
                    decryptAndImport(text, password, fileName)
                }
                val restored = message.startsWith("已从")
                if (restored) {
                    val now = System.currentTimeMillis()
                    updatePrefs { it.copy(lastWebdavSyncAt = now) }
                    _webdavConflictAt.value = 0L
                    pendingWebdavRestoreName = null
                } else if (message.startsWith("这是加密备份")) {
                    _webdavStatus.value =
                        "远端备份已加密，请先把备份密码设为与该备份相同的密码后重试"
                    _notice.value = _webdavStatus.value
                    return@launch
                }
                _webdavStatus.value = message
                _notice.value = message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _webdavStatus.value =
                    "恢复失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                _webdavBusy.value = false
                _dataBusy.value = false
            }
        }
    }

    fun dismissWebDavConflict() {
        _webdavConflictAt.value = 0L
        pendingWebdavRestoreName = null
        _webdavStatus.value = null
    }

    private suspend fun webDavClient(p: AppPreferences): WebDavClient =
        WebDavClient(
            baseUrl = p.webdavUrl,
            user = p.webdavUser,
            password = decryptStoredSecret(p.webdavEncryptedPassword) ?: "",
            allowHttp = p.webdavAllowHttp,
        )

    // ---- 存储 ----

    fun refreshStorage() {
        if (_storageState.value.loading) return
        _storageState.value = _storageState.value.copy(loading = true)
        viewModelScope.launch {
            val state = runCatching {
                withContext(Dispatchers.IO) {
                    StorageUiState(
                        categories = StorageScanner.scan(getApplication()),
                        liveSessions = dao.countLiveSessions(),
                        messages = dao.countMessages(),
                        liveSources = dao.countLiveSources(),
                        liveCards = dao.countLiveCards(),
                        liveWrong = dao.countLiveWrong(),
                        concepts = dao.countConcepts(),
                        trashCount = dao.countTrash(),
                        loading = false,
                    )
                }
            }.getOrElse { _storageState.value.copy(loading = false) }
            _storageState.value = state
        }
    }

    fun clearStorageCategory(key: String) {
        when (key) {
            "cache", "generated", "images" -> {
                viewModelScope.launch {
                    val freed = withContext(Dispatchers.IO) {
                        val app = getApplication<Application>()
                        when (key) {
                            "cache" -> StorageScanner.clearCache(app)
                            "generated" -> StorageScanner.clearGenerated(app)
                            else -> StorageScanner.clearImageAttachments(app)
                        }
                    }
                    val label = when (key) {
                        "cache" -> "缓存"
                        "generated" -> "生成文件"
                        else -> "图片附件"
                    }
                    val message = "已清理$label，释放 ${formatBytes(freed)}"
                    _dataStatus.value = message
                    _notice.value = message
                    refreshStorage()
                }
            }
            "database" -> {
                val message = "数据库不能直接清理；删除会话、资料或清空全部数据后空间会回收"
                _dataStatus.value = message
                _notice.value = message
            }
            "other" -> {
                val message = "其他文件包含资料库副本等内容，不能一键清理；清空全部数据时会一并删除"
                _dataStatus.value = message
                _notice.value = message
            }
            else -> {
                _notice.value = "未知的存储类别"
            }
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L ->
            "%.1f MB".format(Locale.US, bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "%.1f KB".format(Locale.US, bytes / 1024.0)
        else -> "$bytes B"
    }

    // ---- 应用锁 ----

    /** Sets (or replaces) the app-lock PIN and enables the lock. */
    fun setAppLockPin(pin: String, onDone: (Boolean) -> Unit) {
        if (pin.length < 4) {
            _notice.value = "PIN 至少需要 4 位"
            onDone(false)
            return
        }
        viewModelScope.launch {
            val hash = withContext(Dispatchers.Default) {
                runCatching { PinLock.hash(pin) }.getOrNull()
            }
            if (hash == null) {
                _notice.value = "PIN 设置失败，请重试"
                onDone(false)
                return@launch
            }
            updatePrefs {
                it.copy(appLockPinHash = hash, appLockEnabled = true)
            }
            _appLocked.value = false
            _notice.value = "应用锁 PIN 已设置"
            onDone(true)
        }
    }

    /** Disables the app lock after verifying the current PIN. */
    fun disableAppLock(pin: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val stored = settingsStore.currentPrefs().appLockPinHash
            val ok = stored.isNotBlank() &&
                withContext(Dispatchers.Default) {
                    PinLock.verify(pin, stored)
                }
            if (!ok) {
                _notice.value = "PIN 不正确"
                onDone(false)
                return@launch
            }
            updatePrefs {
                it.copy(appLockEnabled = false, appLockPinHash = "")
            }
            _appLocked.value = false
            _notice.value = "应用锁已关闭"
            onDone(true)
        }
    }

    private var pinFailCount = 0
    private var pinCooldownUntil = 0L

    fun unlockWithPin(pin: String, onDone: (Boolean) -> Unit) {
        val nowMs = System.currentTimeMillis()
        if (nowMs < pinCooldownUntil) {
            val waitSec = ((pinCooldownUntil - nowMs) / 1000L) + 1
            _notice.value = "PIN 错误次数过多，${waitSec} 秒后再试"
            onDone(false)
            return
        }
        viewModelScope.launch {
            val stored = settingsStore.currentPrefs().appLockPinHash
            val ok = stored.isNotBlank() &&
                withContext(Dispatchers.Default) {
                    PinLock.verify(pin, stored)
                }
            if (ok) {
                pinFailCount = 0
                _appLocked.value = false
            } else {
                pinFailCount++
                if (pinFailCount >= 5) {
                    pinCooldownUntil =
                        System.currentTimeMillis() + 30_000L
                    pinFailCount = 0
                    _notice.value = "PIN 错误次数过多，30 秒后再试"
                } else {
                    _notice.value = "PIN 不正确"
                }
            }
            onDone(ok)
        }
    }

    /**
     * Unlocks after the UI completed a successful device-credential /
     * biometric prompt. The UI must only call this on system-auth
     * success; the ViewModel cannot verify it again.
     */
    fun unlockByDeviceCredential() {
        _appLocked.value = false
    }

    fun onAppBackgrounded() {
        backgroundedAt = System.currentTimeMillis()
    }

    /**
     * Re-locks when the background stay exceeded
     * appLockTimeoutMinutes (0 = lock on every return).
     */
    fun onAppForegrounded() {
        val since = backgroundedAt
        backgroundedAt = 0L
        val p = prefs.value
        if (AppLockGate.shouldRelock(
                lockEnabled = p.appLockEnabled,
                pinHashBlank = p.appLockPinHash.isBlank(),
                backgroundedAtMs = since,
                nowMs = System.currentTimeMillis(),
                timeoutMinutes = p.appLockTimeoutMinutes,
            )
        ) {
            _appLocked.value = true
        }
    }

    // ---------- v0.11.0 学习闭环 / MCP / 更新 ----------

    val evidenceCounts: StateFlow<Map<String, com.plenara.app.data.ConceptEvidenceCount>> =
        dao.observeEvidenceCounts()
            .map { rows -> rows.associateBy { it.concept } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _diagnosisPlan = MutableStateFlow<com.plenara.app.agent.DiagnosisPlan?>(null)
    val diagnosisPlan: StateFlow<com.plenara.app.agent.DiagnosisPlan?> = _diagnosisPlan.asStateFlow()
    private val _diagnosisAnswers = MutableStateFlow<List<Int?>>(emptyList())
    val diagnosisAnswers: StateFlow<List<Int?>> = _diagnosisAnswers.asStateFlow()
    private val _diagnosisResult = MutableStateFlow<com.plenara.app.agent.DiagnosisResult?>(null)
    val diagnosisResult: StateFlow<com.plenara.app.agent.DiagnosisResult?> = _diagnosisResult.asStateFlow()
    private var diagnosisJob: Job? = null
    private val _diagnosisLoadingTopic = MutableStateFlow<String?>(null)
    val diagnosisLoadingTopic: StateFlow<String?> = _diagnosisLoadingTopic.asStateFlow()
    val diagnosisRecords: StateFlow<List<com.plenara.app.data.DiagnosisRecordEntity>> =
        dao.observeDiagnosisRecords()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _variantQuizFor = MutableStateFlow<Pair<Long, QuizData>?>(null)
    val variantQuizFor: StateFlow<Pair<Long, QuizData>?> = _variantQuizFor.asStateFlow()
    private val _variantGeneratingId = MutableStateFlow<Long?>(null)
    val variantGeneratingId: StateFlow<Long?> = _variantGeneratingId.asStateFlow()
    private val variantAnsweredIds = mutableSetOf<Long>()

    private val _weeklyReport = MutableStateFlow<com.plenara.app.agent.WeeklyReportData?>(null)
    val weeklyReport: StateFlow<com.plenara.app.agent.WeeklyReportData?> = _weeklyReport.asStateFlow()
    private val _weeklyGenerating = MutableStateFlow(false)
    val weeklyGenerating: StateFlow<Boolean> = _weeklyGenerating.asStateFlow()

    val weeklyMondayHint: StateFlow<Boolean> = combine(
        prefs, dao.observeWeeklyReports(),
    ) { p, reports ->
        if (!p.weeklyReportMondayHint) {
            false
        } else {
            val now = System.currentTimeMillis()
            val lastWeekStart = com.plenara.app.agent.WeeklyReports.addDays(
                com.plenara.app.agent.WeeklyReports.weekStartMillis(now), -7,
            )
            val lastKey = com.plenara.app.agent.WeeklyReports.dateKey(lastWeekStart)
            com.plenara.app.agent.WeeklyReports.shouldHintMonday(
                now, true,
                if (reports.any { it.weekStartKey == lastKey }) lastKey else null,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** One-shot non-streaming completion with the active config. */
    private suspend fun oneShotCompletion(
        prompt: String,
        requestId: String = "task:oneshot",
    ): String {
        val currentPrefs = settingsStore.currentPrefs()
        val config = currentPrefs.activeProfile()
            ?: throw ChatException("还没有配置模型")
        if (!configIsConfigured(config)) throw ChatException("还没有配置模型或 API Key")
        val model = primaryModel(config, currentPrefs, forcePro = false)
        if (model.isBlank()) throw ChatException("没有可用模型")
        val key = keyChoices(config).firstOrNull()
            ?: throw ChatException("没有可用 API Key")
        val result = chatClient.streamCompletion(
            settings = ProviderSettings(
                baseUrl = normalizeBaseUrl(config.baseUrl),
                model = model,
                apiKey = key.plain,
            ),
            turns = listOf(ChatTurn(role = "user", content = prompt)),
            params = buildParams(
                config, currentPrefs, model, forcePro = false,
                toolsJson = null, thinkingOff = true, streaming = false,
            ),
            options = requestOptions(config),
            requestId = requestId,
        ) { }
        return result.text.trim()
    }

    private suspend fun applyEvidence(
        concept: String,
        kind: com.plenara.app.agent.MasteryEvidenceKind,
        outcome: Double,
        evidenceText: String,
        modelConfidence: Double? = null,
        weightScale: Double = 1.0,
    ) {
        val name = concept.trim()
        if (name.isEmpty() || !prefs.value.memoryEnabled) return
        val now = System.currentTimeMillis()
        val existing = dao.conceptByName(name)
        val priorCount = dao.evidenceCountFor(name)
        val update = com.plenara.app.agent.MasteryCalibrator.apply(
            currentMastery = existing?.mastery,
            priorEvidenceCount = priorCount,
            kind = kind,
            outcome = outcome,
            modelConfidence = modelConfidence,
            weightScale = weightScale,
            now = now,
        )
        dao.upsertConcept(
            ConceptEntity(
                name = name,
                mastery = update.mastery,
                misconception = existing?.misconception,
                lastReviewedAt = now,
                nextReviewAt = now +
                    com.plenara.app.agent.MasteryCalibrator
                        .nextReviewDays(update.mastery, outcome) * DAY_MS,
                updatedAt = now,
                relationsJson = existing?.relationsJson ?: "[]",
                createdAt = existing?.createdAt?.takeIf { it > 0 } ?: now,
            ),
        )
        dao.insertEvidence(
            ConceptEvidenceEntity(
                concept = name,
                evidence = evidenceText.take(300),
                confidence = update.confidence,
                masteryAfter = update.mastery,
                createdAt = now,
                kind = kind.id,
                weight = update.weight,
            ),
        )
    }

    fun startDiagnosis(topic: String) {
        val trimmed = topic.trim()
        if (trimmed.isEmpty() || _diagnosisLoadingTopic.value != null) return
        _diagnosisLoadingTopic.value = trimmed
        _diagnosisResult.value = null
        diagnosisJob = viewModelScope.launch {
            try {
                val known = concepts.value.map { it.name }
                val raw = oneShotCompletion(
                    com.plenara.app.agent.DiagnosisEngine.buildPrompt(trimmed, known),
                    requestId = "task:diagnosis",
                )
                val plan = com.plenara.app.agent.DiagnosisEngine
                    .parsePlan(raw, trimmed)
                if (plan == null) {
                    _notice.value = "诊断题生成失败，换个说法再试，或直接开始学习。"
                } else {
                    _diagnosisPlan.value = plan
                    _diagnosisAnswers.value = List(plan.questions.size) { null }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "诊断失败：${e.message ?: "请检查模型配置"}"
            } finally {
                _diagnosisLoadingTopic.value = null
            }
        }
    }

    fun answerDiagnosis(index: Int, selected: Int) {
        val answers = _diagnosisAnswers.value.toMutableList()
        if (index in answers.indices) {
            answers[index] = selected
            _diagnosisAnswers.value = answers
        }
    }

    fun submitDiagnosis() {
        val plan = _diagnosisPlan.value ?: return
        val answers = _diagnosisAnswers.value
        if (answers.any { it == null }) return
        // Synchronous claim: rapid taps cannot double-record/XP.
        _diagnosisPlan.value = null
        viewModelScope.launch {
            val result = com.plenara.app.agent.DiagnosisEngine.evaluate(plan, answers)
            com.plenara.app.agent.DiagnosisEngine.evidenceSignals(plan, answers)
                .forEach { signal ->
                    applyEvidence(
                        concept = signal.concept,
                        kind = com.plenara.app.agent.MasteryEvidenceKind.DIAGNOSIS,
                        outcome = if (signal.correct) 1.0 else 0.0,
                        evidenceText = signal.evidenceText,
                        weightScale = com.plenara.app.agent.MasteryCalibrator
                            .difficultyFactor(signal.difficulty),
                    )
                }
            dao.insertDiagnosisRecord(result.toRecordEntity(System.currentTimeMillis()))
            awardXp(15)
            _diagnosisResult.value = result
            _diagnosisPlan.value = null
        }
    }

    fun cancelDiagnosis() {
        diagnosisJob?.cancel()
        diagnosisJob = null
        _diagnosisLoadingTopic.value = null
        _diagnosisPlan.value = null
        _diagnosisResult.value = null
        _diagnosisAnswers.value = emptyList()
    }

    fun startLearningFromDiagnosis(result: com.plenara.app.agent.DiagnosisResult) {
        cancelDiagnosis()
        newSession()
        send(com.plenara.app.agent.DiagnosisEngine.learningPrompt(result))
    }

    fun requestVariant(item: WrongAnswerEntity) {
        if (_variantGeneratingId.value != null) return
        _variantGeneratingId.value = item.id
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val started = com.plenara.app.agent.WrongConquest.startVariant(item, now)
            dao.updateWrongAnswer(started)
            try {
                val raw = oneShotCompletion(
                    com.plenara.app.agent.DiagnosisEngine.buildVariantPrompt(item),
                    requestId = "task:variant",
                )
                val quiz = com.plenara.app.agent.DiagnosisEngine
                    .parseVariant(raw, item.concept)
                if (quiz == null) {
                    dao.updateWrongAnswer(
                        com.plenara.app.agent.WrongConquest.reopen(started),
                    )
                    _notice.value = "变式题生成失败，已恢复待攻克状态，请重试。"
                } else {
                    variantAnsweredIds.remove(item.id)
                    _variantQuizFor.value = item.id to quiz
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dao.updateWrongAnswer(
                    com.plenara.app.agent.WrongConquest.reopen(started),
                )
                _notice.value = "变式题生成失败：${e.message ?: "请检查模型配置"}"
            } finally {
                _variantGeneratingId.value = null
            }
        }
    }

    fun answerVariant(item: WrongAnswerEntity, quiz: QuizData, selected: Int) {
        if (!variantAnsweredIds.add(item.id)) return
        viewModelScope.launch {
            val correct = selected == quiz.answerIndex
            val now = System.currentTimeMillis()
            val fresh = dao.wrongAnswerById(item.id) ?: item
            dao.updateWrongAnswer(
                com.plenara.app.agent.WrongConquest.onVariantAnswered(
                    fresh, correct, now,
                ),
            )
            quiz.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                applyEvidence(
                    concept = concept,
                    kind = com.plenara.app.agent.MasteryEvidenceKind.VARIANT,
                    outcome = if (correct) 1.0 else 0.0,
                    evidenceText = if (correct) "错题变式答对，已攻克" else "错题变式答错",
                )
            }
            if (correct) {
                awardXp(12) { it.copy(totalQuizCorrect = it.totalQuizCorrect + 1) }
                _notice.value = "变式答对，这道错题已攻克，之后会间隔复测"
            } else {
                _notice.value = "变式答错，已保留在待攻克"
            }
        }
    }

    fun startVariantQueue(items: List<WrongAnswerEntity>) {
        val first = items.firstOrNull() ?: return
        _notice.value = "今日变式队列共 ${items.size} 题，先从第一道开始"
        requestVariant(first)
    }

    fun generateWeeklyReport(withModelComment: Boolean) {
        if (_weeklyGenerating.value) return
        _weeklyGenerating.value = true
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val range = com.plenara.app.agent.WeeklyReports.reportRange(now)
                val input = com.plenara.app.agent.WeeklyInput(
                    messageTimestamps = dao.messageTimestampsOnce(),
                    quizAttempts = dao.allQuizAttemptsOnce(),
                    flashcards = flashcards.value,
                    concepts = concepts.value,
                    wrongAnswers = wrongAnswers.value,
                    evidence = dao.evidenceSince(range.first),
                    streakDays = growth.value.streakDays,
                )
                val stats = withContext(Dispatchers.Default) {
                    com.plenara.app.agent.WeeklyReports.aggregate(input, now)
                }
                var comment: String? = null
                if (withModelComment) {
                    comment = runCatching {
                        oneShotCompletion(
                            com.plenara.app.agent.WeeklyReports
                                .modelCommentPrompt(stats),
                            requestId = "task:weekly-report",
                        )
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                }
                val report = com.plenara.app.agent.WeeklyReports
                    .buildReport(stats, comment)
                dao.upsertWeeklyReport(report.toEntity(now))
                _weeklyReport.value = report
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "周报生成失败：${e.message ?: "未知错误"}"
            } finally {
                _weeklyGenerating.value = false
            }
        }
    }

    fun loadCachedWeeklyReport() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val range = com.plenara.app.agent.WeeklyReports.reportRange(now)
            val key = com.plenara.app.agent.WeeklyReports.dateKey(range.first)
            val entity = dao.weeklyReportForWeek(key)
                ?: dao.allWeeklyReportsOnce().maxByOrNull { it.createdAt }
            _weeklyReport.value = entity?.let {
                com.plenara.app.agent.WeeklyReports.reportFromEntity(it)
            }
        }
    }

    fun saveWeeklyReportToNotes(text: String) {
        addSource("学习周报", text, "周报")
        _notice.value = "周报已存入资料库"
    }

    // ==== FEED v0.18 BEGIN （动态页；合并时保留整块） ====
    // 卡片由模型按 brief + 本地学习数据现写（oneShotCompletion，
    // 与诊断/周报点评同一条模型通道）；无模型或生成失败且无卡时
    // 用到期复习/错题本本地拼卡并明示。生成挂 BackgroundTasks
    // 前台服务保活（切后台不被杀、通知栏可取消），但不做周期性
    // 后台生成：触发只有手动刷新与打开动态页时的过期检查。

    /** Live feed cards, newest first. */
    val feedCards: StateFlow<List<FeedCardEntity>> =
        dao.observeFeedCards().stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000),
            emptyList(),
        )

    /** Unseen live cards = 学习舱动态入口的新卡角标。 */
    val feedNewCount: StateFlow<Int> = feedCards
        .map { cards -> cards.count { !it.seen } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _feedGenerating = MutableStateFlow(false)
    val feedGenerating: StateFlow<Boolean> = _feedGenerating.asStateFlow()

    /** Explicit generation failure shown in the feed; null = fine. */
    private val _feedError = MutableStateFlow<String?>(null)
    val feedError: StateFlow<String?> = _feedError.asStateFlow()

    fun dismissFeedError() {
        _feedError.value = null
    }

    /** Brief is edited with local UI state; saved once on confirm. */
    fun saveFeedBrief(text: String) {
        val cleaned = text.trim().take(500)
        updatePrefs { it.copy(feedBrief = cleaned) }
        _notice.value = "动态方针已保存，下次生成生效"
    }

    fun setFeedAutoGenerate(enabled: Boolean) {
        updatePrefs { it.copy(feedAutoGenerate = enabled) }
    }

    /** Opening (and leaving) the feed clears the new-card badge. */
    fun markFeedSeen() {
        viewModelScope.launch { dao.markAllFeedCardsSeen() }
    }

    fun toggleFeedLove(card: FeedCardEntity) {
        viewModelScope.launch {
            dao.setFeedCardLoved(card.id, !card.loved)
        }
    }

    /** Soft delete: card disappears, title/type keep feeding dedupe/taste. */
    fun deleteFeedCard(card: FeedCardEntity) {
        viewModelScope.launch {
            dao.softDeleteFeedCard(card.id, System.currentTimeMillis())
        }
    }

    /**
     * 「立即开始」: fresh 问老师 session, card action auto-sent
     * (quiz/sim format ensured by FeedCards.startPrompt).
     * Returns false (with a notice) while a reply is generating.
     */
    fun startFeedCard(card: FeedCardEntity): Boolean {
        if (isGenerationBusy()) {
            _notice.value = "正在生成中，先停止或等回复完成再开始"
            return false
        }
        viewModelScope.launch {
            dao.markFeedCardDiscussed(card.id, System.currentTimeMillis())
        }
        newSession()
        send(FeedCards.startPrompt(card.toFeedDraft()))
        return true
    }

    /**
     * 「讨论」: fresh session prefilled with the card; the learner
     * writes their own question. Returns the prefill text, or null
     * (with a notice) while generating.
     */
    fun discussFeedCard(card: FeedCardEntity): String? {
        if (isGenerationBusy()) {
            _notice.value = "正在生成中，先停止或等回复完成再讨论"
            return null
        }
        viewModelScope.launch {
            dao.markFeedCardDiscussed(card.id, System.currentTimeMillis())
        }
        newSession()
        return FeedCards.discussPrompt(card.toFeedDraft())
    }

    private fun FeedCardEntity.toFeedDraft(): FeedCardDraft = FeedCardDraft(
        type = type,
        title = title,
        body = body,
        topic = topic,
        why = why,
        actionPrompt = actionPrompt,
        source = source,
    )

    /** Manual 刷新生成 (always attempts, model or local fallback). */
    fun refreshFeed() = generateFeed(manual = true)

    fun cancelFeedGeneration() {
        backgroundJobs["feed-generate"]?.cancel()
    }

    /**
     * On-open stale check: auto-generate only when the toggle is on
     * and the last model generation is stale (or no cards yet).
     * The authoritative re-check happens inside generateFeed against
     * the database, so a not-yet-loaded card flow cannot double-fire.
     */
    fun maybeRefreshFeedOnOpen() {
        if (_feedGenerating.value) return
        val current = prefs.value
        if (!current.feedAutoGenerate) return
        if (FeedCards.isStale(
                current.feedLastGeneratedAt,
                System.currentTimeMillis(),
                feedCards.value.isNotEmpty(),
            )
        ) {
            generateFeed(manual = false)
        }
    }

    private fun generateFeed(manual: Boolean) {
        if (_feedGenerating.value) return
        _feedGenerating.value = true
        val app = getApplication<Application>()
        val job = viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val currentPrefs = settingsStore.currentPrefs()
                val allFeed = dao.allFeedOnce()
                val liveCount = allFeed.count { it.deletedAt == 0L }
                if (!manual && !FeedCards.isStale(
                        currentPrefs.feedLastGeneratedAt, now, liveCount > 0,
                    )
                ) {
                    return@launch
                }
                BackgroundTasks.start(
                    app, "feed-generate", "生成动态", "正在为你写新卡片",
                )
                val pastTitles = allFeed.map { it.title }
                val pastTopicTypes = allFeed.map { it.topic to it.type }
                val fallback = buildFeedFallback(now)
                if (!configIsConfigured(currentPrefs.activeProfile())) {
                    // No model: real local data only, labeled local.
                    val inserted = insertFeedDrafts(
                        FeedCards.fallbackCards(fallback, pastTitles), now,
                    )
                    if (manual) {
                        if (inserted > 0) {
                            _feedError.value = null
                            _notice.value =
                                "还没有配置模型，已按到期复习/错题本地生成 $inserted 张"
                        } else {
                            _feedError.value = "还没有配置模型，本地也没有新的" +
                                "到期复习或错题可生成。去「我的」配置模型后，" +
                                "动态会按你的方针现写。"
                        }
                    }
                    BackgroundTasks.complete(
                        app, "feed-generate", "本地生成 $inserted 张",
                    )
                    return@launch
                }
                val taste = FeedCards.tasteSummary(
                    allFeed.map { card ->
                        FeedTasteSignal(
                            type = card.type,
                            topic = card.topic,
                            title = card.title,
                            loved = card.loved,
                            discussed = card.discussed,
                            deleted = card.deletedAt > 0L,
                        )
                    },
                )
                val prompt = FeedCards.buildGenerationPrompt(
                    buildFeedContext(currentPrefs, now, taste, pastTitles),
                )
                val raw = oneShotCompletion(prompt, requestId = "task:feed")
                val deduped = FeedCards.dedupe(
                    FeedCards.parseCards(raw), pastTitles, pastTopicTypes,
                )
                if (deduped.isEmpty()) {
                    // Never fake cards from unparsable output. Keep the
                    // existing feed; seed local cards only if empty.
                    var seeded = 0
                    if (liveCount == 0) {
                        seeded = insertFeedDrafts(
                            FeedCards.fallbackCards(fallback, pastTitles),
                            now,
                        )
                    }
                    _feedError.value = "模型没有返回可解析的新卡片" +
                        if (seeded > 0) {
                            "，已先用本地数据生成 $seeded 张，可稍后再刷新。"
                        } else {
                            "，已保留现有动态，可稍后再刷新。"
                        }
                    BackgroundTasks.fail(
                        app, "feed-generate", "模型输出无法解析为卡片",
                    )
                    return@launch
                }
                val inserted = insertFeedDrafts(deduped, now)
                updatePrefs { it.copy(feedLastGeneratedAt = now) }
                _feedError.value = null
                if (manual) _notice.value = "动态已更新，新增 $inserted 张"
                BackgroundTasks.complete(
                    app, "feed-generate", "新增 $inserted 张卡片",
                )
            } catch (e: CancellationException) {
                BackgroundTasks.cancel(app, "feed-generate")
                throw e
            } catch (e: Exception) {
                // Explicit failure; local seed only when feed is empty
                // so the page never dead-ends on an error.
                val seeded = runCatching {
                    val now = System.currentTimeMillis()
                    if (dao.allFeedOnce().any { it.deletedAt == 0L }) {
                        0
                    } else {
                        insertFeedDrafts(
                            FeedCards.fallbackCards(
                                buildFeedFallback(now),
                                dao.allFeedOnce().map { it.title },
                            ),
                            now,
                        )
                    }
                }.getOrDefault(0)
                _feedError.value = "动态生成失败：${e.message ?: "请检查模型配置"}" +
                    if (seeded > 0) "。已先用本地数据生成 $seeded 张。" else ""
                BackgroundTasks.fail(
                    app, "feed-generate", e.message ?: "生成失败",
                )
            } finally {
                _feedGenerating.value = false
                backgroundJobs.remove("feed-generate")
            }
        }
        backgroundJobs["feed-generate"] = job
    }

    /** Inserts drafts preserving order (first draft newest). */
    private suspend fun insertFeedDrafts(
        drafts: List<FeedCardDraft>,
        now: Long,
    ): Int {
        drafts.forEachIndexed { index, draft ->
            dao.insertFeedCard(
                FeedCardEntity(
                    type = draft.type,
                    title = draft.title,
                    body = draft.body,
                    topic = draft.topic,
                    why = draft.why,
                    actionPrompt = draft.actionPrompt,
                    source = draft.source,
                    createdAt = now + (drafts.size - index),
                ),
            )
        }
        return drafts.size
    }

    // Context/fallback read the DAO directly (not StateFlows):
    // generation may run while no screen subscribes to e.g.
    // flashcards (WhileSubscribed), and trash rows must not leak in.
    private suspend fun buildFeedFallback(now: Long): FeedFallbackInput {
        val dueCards = dao.allCardsOnce()
            .filter { it.deletedAt == 0L && it.nextReviewAt <= now }
            .sortedBy { it.nextReviewAt }
        val allConcepts = dao.allConceptsOnce()
        val dueConcepts = allConcepts.filter { it.nextReviewAt in 1..now }
        return FeedFallbackInput(
            dueCards = dueCards.take(8).map { it.front to it.concept },
            dueConcepts = dueConcepts.map { it.name },
            openWrong = dao.allWrongOnce()
                .filter { it.deletedAt == 0L && !it.mastered }
                .take(6)
                .map { it.question to it.concept },
            weakestConcepts = allConcepts
                .sortedBy { it.mastery }
                .take(5)
                .map { it.name to it.mastery },
            dueTotal = dueCards.size + dueConcepts.size,
        )
    }

    private suspend fun buildFeedContext(
        currentPrefs: AppPreferences,
        now: Long,
        taste: String,
        pastTitles: List<String>,
    ): FeedContext {
        val dateFormat = SimpleDateFormat("M月d日", Locale.CHINA)
        val allConcepts = dao.allConceptsOnce()
        val dueCards = dao.allCardsOnce()
            .filter { it.deletedAt == 0L && it.nextReviewAt <= now }
            .sortedBy { it.nextReviewAt }
        val dueConcepts = allConcepts.filter { it.nextReviewAt in 1..now }
        return FeedContext(
            brief = currentPrefs.feedBrief,
            profileLines = listOf(
                "回复语言：${currentPrefs.replyLanguage}",
                "篇幅偏好：${currentPrefs.replyLength}",
            ),
            memoryLines = dao.allLongMemoryOnce().take(8).map { it.text },
            goalLines = dao.allGoalsOnce()
                .filter { !it.archived }
                .take(5)
                .map { goal ->
                    buildString {
                        append(goal.title)
                        if (goal.deadlineAt > 0L) {
                            append("（截止 ${dateFormat.format(Date(goal.deadlineAt))}）")
                        }
                        append("，每天 ${goal.dailyMinutes} 分钟")
                    }
                },
            conceptLines = allConcepts
                .sortedBy { it.mastery }
                .take(10)
                .map { concept ->
                    buildString {
                        append(concept.name)
                        append(" 掌握度 ${(concept.mastery * 100).toInt()}%")
                        concept.misconception?.takeIf { it.isNotBlank() }
                            ?.let { append("，误解：${it.take(60)}") }
                    }
                },
            wrongLines = dao.allWrongOnce()
                .filter { it.deletedAt == 0L && !it.mastered }
                .take(6)
                .map { wrong ->
                    buildString {
                        wrong.concept?.takeIf { it.isNotBlank() }
                            ?.let { append("[$it] ") }
                        append(wrong.question.take(100))
                    }
                },
            dueLines = buildList {
                dueCards.take(6).forEach { add("闪卡：${it.front.take(80)}") }
                dueConcepts.take(6).forEach { add("概念：${it.name}") }
            },
            recentLines = dao.allSessionsOnce()
                .filter { it.deletedAt == 0L }
                .sortedByDescending { it.updatedAt }
                .take(6)
                .map { it.title },
            taste = taste,
            pastTitles = pastTitles,
        )
    }
    // ==== FEED v0.18 END ====

    // ---------- MCP ----------

    private val _mcpTestStates = MutableStateFlow<Map<String, com.plenara.app.ui.McpTestState>>(emptyMap())
    val mcpTestStates: StateFlow<Map<String, com.plenara.app.ui.McpTestState>> = _mcpTestStates.asStateFlow()
    private val _mcpToolsByServer = MutableStateFlow<Map<String, List<com.plenara.app.agent.McpToolInfo>>>(emptyMap())
    val mcpToolsByServer: StateFlow<Map<String, List<com.plenara.app.agent.McpToolInfo>>> = _mcpToolsByServer.asStateFlow()
    private val _mcpEditingDraft = MutableStateFlow<com.plenara.app.ui.McpServerDraft?>(null)
    val mcpEditingDraft: StateFlow<com.plenara.app.ui.McpServerDraft?> = _mcpEditingDraft.asStateFlow()
    private val mcpClients = mutableMapOf<String, com.plenara.app.agent.McpClient>()
    /** Servers whose browser authorization is being prepared (IO). */
    private val _mcpOAuthStartingIds = MutableStateFlow<Set<String>>(emptySet())
    val mcpOAuthStartingIds: StateFlow<Set<String>> =
        _mcpOAuthStartingIds.asStateFlow()
    /** Serializes OAuth token refresh so rotation never double-spends. */
    private val mcpOAuthRefreshMutex = Mutex()

    fun mcpServers(): List<com.plenara.app.agent.McpServerConfig> =
        com.plenara.app.agent.McpServers.parse(prefs.value.mcpServersJson)

    private fun saveMcpServers(list: List<com.plenara.app.agent.McpServerConfig>) {
        updatePrefs { it.copy(mcpServersJson = com.plenara.app.agent.McpServers.toJson(list)) }
    }

    private fun dropMcpClient(id: String) {
        val client = mcpClients.remove(id) ?: return
        viewModelScope.launch { runCatching { client.close() } }
    }

    fun setMcpMasterEnabled(enabled: Boolean) {
        updatePrefs { it.copy(mcpEnabled = enabled) }
        if (enabled) prewarmMcp()
    }

    fun prewarmMcp() {
        if (!prefs.value.mcpEnabled) return
        mcpServers().filter { it.enabled }.forEach { testMcpServer(it.id, quiet = true) }
    }

    fun testMcpServer(id: String, quiet: Boolean = false) {
        val config = mcpServers().firstOrNull { it.id == id } ?: return
        if (!quiet) {
            _mcpTestStates.value = _mcpTestStates.value +
                (id to com.plenara.app.ui.McpTestState.Running)
        }
        viewModelScope.launch {
            val effective = refreshMcpOAuthIfNeeded(config).getOrElse { e ->
                // Prewarm (quiet) failures stay silent; a manual test
                // says plainly that re-authorization is needed.
                if (!quiet) {
                    _mcpTestStates.value = _mcpTestStates.value +
                        (id to com.plenara.app.ui.McpTestState.Failure(
                            "授权已过期或刷新失败，请重新浏览器授权：" +
                                (e.message ?: "令牌刷新失败"),
                        ))
                }
                return@launch
            }
            val client = com.plenara.app.agent.McpClient(effective)
            val result = client.probe()
            result.onSuccess { probe ->
                mcpClients[id] = client
                _mcpToolsByServer.value = _mcpToolsByServer.value + (id to probe.tools)
                _mcpTestStates.value = _mcpTestStates.value + (id to
                    com.plenara.app.ui.McpTestState.Success(
                        "已连接 · ${probe.serverInfo.name} ${probe.serverInfo.version} · ${probe.tools.size} 个工具",
                    ))
            }.onFailure { e ->
                runCatching { client.close() }
                if (!quiet) {
                    _mcpTestStates.value = _mcpTestStates.value +
                        (id to com.plenara.app.ui.McpTestState.Failure(
                            e.message ?: "连接失败",
                        ))
                }
            }
        }
    }

    /**
     * 浏览器授权登录：IO 做发现/动态注册并生成授权 URL，先把 pending
     * config 持久化（进程在浏览器期间被杀，冷启动回调也能按
     * pendingState 对上），再用系统浏览器打开授权页。失败文案由
     * 核心层给出（含降级改手动令牌提示）；同时走 _error 与 notice，
     * 因为 _error 只在学习页显示，设置页发起时靠 notice 才看得见。
     */
    fun startMcpOAuth(serverId: String) {
        val config = mcpServers().firstOrNull { it.id == serverId }
        if (config == null) {
            _notice.value = "找不到这个 MCP 服务器，请刷新后重试"
            return
        }
        if (serverId in _mcpOAuthStartingIds.value) return
        _mcpOAuthStartingIds.value = _mcpOAuthStartingIds.value + serverId
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    com.plenara.app.agent.McpOAuth.startAuthorization(config)
                }
                result.onSuccess { (pending, authorizeUrl) ->
                    val current = mcpServers()
                        .firstOrNull { it.id == serverId }
                    if (current == null) {
                        _notice.value = "服务器已被删除，授权已取消"
                        return@onSuccess
                    }
                    if (current.url.trim().trimEnd('/') !=
                        config.url.trim().trimEnd('/')
                    ) {
                        _notice.value = "服务器地址已变更，请重新点" +
                            "「浏览器授权登录」"
                        return@onSuccess
                    }
                    saveMcpServers(mcpServers().map {
                        if (it.id == serverId) pending else it
                    })
                    // 旧令牌的缓存 client 不再可信，授权后重建。
                    dropMcpClient(serverId)
                    val intent = Intent(
                        Intent.ACTION_VIEW, Uri.parse(authorizeUrl),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching {
                        getApplication<Application>().startActivity(intent)
                    }.onFailure {
                        val message = "无法打开浏览器完成授权，可改在" +
                            "编辑页手动填 Authorization 令牌。"
                        _error.value = message
                        _notice.value = message
                    }
                }.onFailure { e ->
                    val message = e.message
                        ?: "浏览器授权启动失败，可改在编辑页手动填 " +
                        "Authorization 令牌。"
                    _error.value = message
                    _notice.value = message
                }
            } finally {
                _mcpOAuthStartingIds.value =
                    _mcpOAuthStartingIds.value - serverId
            }
        }
    }

    /**
     * plenara://mcp-oauth 回调（冷/热启动同一路径，PlenaraApp 只
     * 消费一次）：按 pendingState 找等待授权的服务器，换令牌成功后
     * 保存、丢弃旧 client、提示并自动测试连接。
     */
    fun handleMcpOAuthCallback(code: String?, state: String?, error: String?) {
        viewModelScope.launch {
            if (!error.isNullOrBlank()) {
                _notice.value = "浏览器授权未完成（$error），可重新点" +
                    "「浏览器授权登录」，或改用手动令牌。"
                return@launch
            }
            if (code.isNullOrBlank() || state.isNullOrBlank()) {
                _notice.value = "授权回调缺少授权码，请回到 MCP 服务器" +
                    "卡片重新点「浏览器授权登录」。"
                return@launch
            }
            // 冷启动回调时 prefs 可能还没加载完：等 DataStore 首帧。
            // 乐观层非空时以它为准（pending 可能只在乐观层里）；
            // 为空说明还没加载，用刚读到的存储值。
            val stored = runCatching { settingsStore.currentPrefs() }
                .getOrNull()
            val storedServers = stored?.let {
                com.plenara.app.agent.McpServers.parse(it.mcpServersJson)
            }.orEmpty()
            val optimistic = mcpServers()
            val servers = if (optimistic.isNotEmpty()) {
                optimistic
            } else {
                storedServers
            }
            val config = servers.firstOrNull {
                it.oauth?.pendingState == state
            }
            if (config == null) {
                _notice.value = "找不到等待授权的 MCP 服务器（授权可能" +
                    "已过期或已完成），请重新发起浏览器授权。"
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                com.plenara.app.agent.McpOAuth
                    .completeAuthorization(config, code, state)
            }
            result.onSuccess { authorized ->
                val current = mcpServers()
                    .firstOrNull { it.id == authorized.id }
                if (current != null &&
                    current.url.trim().trimEnd('/') !=
                    config.url.trim().trimEnd('/')
                ) {
                    _notice.value = "服务器地址已变更，授权未保存，" +
                        "请重新浏览器授权"
                    return@onSuccess
                }
                saveMcpServers(servers.map {
                    if (it.id == authorized.id) authorized else it
                })
                dropMcpClient(authorized.id)
                _notice.value = "「${authorized.name}」已通过浏览器授权，" +
                    "正在测试连接"
                testMcpServer(authorized.id)
            }.onFailure { e ->
                _notice.value = "浏览器授权失败：" +
                    "${e.message ?: "换取令牌失败"}。可重试，或改用手动令牌。"
            }
        }
    }

    /** 解除浏览器授权：清令牌、保存、丢弃缓存 client。 */
    fun clearMcpOAuth(serverId: String) {
        val config = mcpServers().firstOrNull { it.id == serverId } ?: return
        saveMcpServers(mcpServers().map {
            if (it.id == serverId) {
                com.plenara.app.agent.McpOAuth.clearAuthorization(it)
            } else {
                it
            }
        })
        dropMcpClient(serverId)
        _notice.value = "已解除「${config.name}」的浏览器授权"
    }

    /**
     * 测试连接 / 工具调用前刷新 OAuth 令牌：无授权（手动令牌）直接
     * 放行；刷新成功且 config 变化则保存并丢弃缓存 client（旧
     * client 捕获的是旧令牌），调用方用返回的 config 建新 client。
     * Mutex 串行化，避免并发调用重复刷新、轮换令牌被二次使用；
     * 刷新期间授权被解除/重做则不回写旧结果。
     */
    private suspend fun refreshMcpOAuthIfNeeded(
        config: com.plenara.app.agent.McpServerConfig,
    ): Result<com.plenara.app.agent.McpServerConfig> {
        if (config.oauth == null) return Result.success(config)
        return mcpOAuthRefreshMutex.withLock {
            val latest = mcpServers().firstOrNull { it.id == config.id }
                ?: config
            if (latest.oauth == null) return@withLock Result.success(latest)
            val result = withContext(Dispatchers.IO) {
                com.plenara.app.agent.McpOAuth.refreshIfNeeded(latest)
            }
            result.onSuccess { refreshed ->
                if (refreshed != latest) {
                    val current = mcpServers()
                        .firstOrNull { it.id == refreshed.id }
                    if (current != null && current.oauth == latest.oauth) {
                        saveMcpServers(mcpServers().map {
                            if (it.id == refreshed.id) refreshed else it
                        })
                        dropMcpClient(refreshed.id)
                    } else if (current != null) {
                        // 授权已在刷新期间被解除/重做：以现值为准。
                        dropMcpClient(refreshed.id)
                        return@withLock Result.success(current)
                    }
                }
            }
            result
        }
    }

    fun addMcpServer(
        draft: com.plenara.app.ui.McpServerDraft =
            com.plenara.app.ui.McpServerDraft(id = null),
    ) {
        _mcpEditingDraft.value = draft
    }

    fun editMcpServer(id: String) {
        val config = mcpServers().firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val plain = withContext(Dispatchers.IO) {
                com.plenara.app.agent.McpServers.decryptHeaders(config)
            }
            _mcpEditingDraft.value = com.plenara.app.ui.McpServerDraft(
                id = config.id,
                name = config.name,
                url = config.url,
                headersText = com.plenara.app.agent.McpServers.formatHeaderLines(plain),
                enabled = config.enabled,
                allowIntranet = config.allowIntranet,
            )
        }
    }

    fun dismissMcpEditor() {
        _mcpEditingDraft.value = null
    }

    fun saveMcpServer(draft: com.plenara.app.ui.McpServerDraft) {
        viewModelScope.launch {
            val parsed = com.plenara.app.agent.McpServers
                .parseHeaderLines(draft.headersText)
            val plain = parsed.getOrElse {
                _error.value = "请求头格式有误：${it.message}"
                return@launch
            }
            val headers = withContext(Dispatchers.IO) {
                com.plenara.app.agent.McpServers.encryptHeaders(plain)
            }
            val existing = mcpServers()
            val id = draft.id ?: com.plenara.app.agent.McpServers.newId()
            val old = existing.firstOrNull { it.id == id }
            // 编辑不丢浏览器授权；但授权绑定旧地址，url 变更即解除。
            val urlChanged = old != null &&
                draft.url.trim().trimEnd('/') != old.url.trim().trimEnd('/')
            val config = com.plenara.app.agent.McpServerConfig(
                id = id,
                name = draft.name.trim().ifBlank { "MCP 服务器" },
                url = draft.url.trim(),
                headers = headers,
                enabled = draft.enabled,
                allowIntranet = draft.allowIntranet,
                disabledTools = old?.disabledTools ?: emptySet(),
                oauth = if (urlChanged) null else old?.oauth,
            )
            saveMcpServers(
                if (old == null) existing + config
                else existing.map { if (it.id == id) config else it },
            )
            dropMcpClient(id)
            _mcpEditingDraft.value = null
            _notice.value = if (urlChanged && old?.oauth != null) {
                "MCP 服务器已保存；地址已变更，原浏览器授权已解除，" +
                    "请重新授权"
            } else {
                "MCP 服务器已保存"
            }
            if (config.enabled && prefs.value.mcpEnabled) {
                testMcpServer(id, quiet = true)
            }
        }
    }

    fun deleteMcpServer(id: String) {
        saveMcpServers(mcpServers().filterNot { it.id == id })
        dropMcpClient(id)
        _mcpToolsByServer.value = _mcpToolsByServer.value - id
        _mcpTestStates.value = _mcpTestStates.value - id
    }

    fun setMcpServerEnabled(id: String, enabled: Boolean) {
        saveMcpServers(mcpServers().map {
            if (it.id == id) it.copy(enabled = enabled) else it
        })
        if (!enabled) dropMcpClient(id)
        else if (prefs.value.mcpEnabled) testMcpServer(id, quiet = true)
    }

    fun setMcpToolEnabled(serverId: String, toolName: String, enabled: Boolean) {
        saveMcpServers(mcpServers().map { config ->
            if (config.id != serverId) {
                config
            } else {
                config.copy(
                    disabledTools = if (enabled) {
                        config.disabledTools - toolName
                    } else {
                        config.disabledTools + toolName
                    },
                )
            }
        })
    }

    private fun mcpToolSchemas(currentPrefs: AppPreferences): List<JSONObject> =
        if (!currentPrefs.mcpEnabled) {
            emptyList()
        } else {
            com.plenara.app.agent.McpServers.parse(currentPrefs.mcpServersJson)
                .filter { it.enabled }
                .flatMap { config ->
                    com.plenara.app.agent.McpServers.schemasFor(
                        config, _mcpToolsByServer.value[config.id].orEmpty(),
                    )
                }
        }

    private suspend fun toolMcp(
        call: ToolCallData,
        currentPrefs: AppPreferences,
    ): String {
        if (!currentPrefs.mcpEnabled) return "工具执行失败：用户未开启 MCP。"
        val servers = com.plenara.app.agent.McpServers
            .parse(currentPrefs.mcpServersJson).filter { it.enabled }
        for (config in servers) {
            val tools = _mcpToolsByServer.value[config.id].orEmpty()
            val tool = tools.firstOrNull {
                com.plenara.app.agent.McpServers.toolName(config, it.name) == call.name &&
                    com.plenara.app.agent.McpServers.isToolEnabled(config, it.name)
            } ?: continue
            val effective = refreshMcpOAuthIfNeeded(config).getOrElse { e ->
                return "工具执行失败：MCP 服务器「${config.name}」授权" +
                    "已过期或刷新失败，请到「我的 → MCP 服务器」重新" +
                    "浏览器授权后重试。" +
                    (e.message?.let { "（$it）" } ?: "")
            }
            val client = mcpClients[effective.id]
                ?: com.plenara.app.agent.McpClient(effective)
                    .also { mcpClients[effective.id] = it }
            return client.callTool(tool.name, toolArgs(call))
                .getOrElse { "工具执行失败：${it.message ?: "MCP 调用失败"}" }
        }
        return "工具执行失败：MCP 工具不存在或服务器未连接（先在设置里测试连接）。"
    }

    // ---------- 应用内更新 ----------

    private val _updateState = MutableStateFlow<com.plenara.app.ui.UpdateUiState>(
        com.plenara.app.ui.UpdateUiState.Idle,
    )
    val updateState: StateFlow<com.plenara.app.ui.UpdateUiState> = _updateState.asStateFlow()
    private var downloadedApkFile: File? = null
    private var updateDownloadJob: Job? = null

    fun checkUpdate(manual: Boolean) {
        if (_updateState.value is com.plenara.app.ui.UpdateUiState.Checking ||
            _updateState.value is com.plenara.app.ui.UpdateUiState.Downloading
        ) {
            return
        }
        _updateState.value = com.plenara.app.ui.UpdateUiState.Checking
        viewModelScope.launch {
            val context = getApplication<Application>()
            val current = com.plenara.app.net.UpdateChecker.currentVersionName(context)
            val result = com.plenara.app.net.UpdateChecker.check(current)
            updatePrefs {
                it.copy(lastUpdateCheckAt = System.currentTimeMillis())
            }
            result.onSuccess { info ->
                _updateState.value = if (info.hasUpdate) {
                    com.plenara.app.ui.UpdateUiState.Available(info)
                } else {
                    com.plenara.app.ui.UpdateUiState.UpToDate(info.versionName)
                }
            }.onFailure { e ->
                _updateState.value = if (manual) {
                    com.plenara.app.ui.UpdateUiState.Failed(
                        e.message ?: "检查更新失败",
                    )
                } else {
                    com.plenara.app.ui.UpdateUiState.Idle
                }
            }
        }
    }

    fun maybeAutoCheckUpdate() {
        val p = prefs.value
        if (!p.updateCheckEnabled) return
        val now = System.currentTimeMillis()
        if (now - p.lastUpdateCheckAt < 24L * 60 * 60 * 1000) return
        checkUpdate(manual = false)
    }

    fun downloadAndInstallUpdate() {
        val info = when (val state = _updateState.value) {
            is com.plenara.app.ui.UpdateUiState.Available -> state.info
            is com.plenara.app.ui.UpdateUiState.Failed -> state.info
            else -> null
        } ?: return
        if (updateDownloadJob?.isActive == true) return
        _updateState.value = com.plenara.app.ui.UpdateUiState.Downloading(
            info, 0L, info.apkSizeBytes,
        )
        updateDownloadJob = viewModelScope.launch {
            val context = getApplication<Application>()
            val result = com.plenara.app.net.UpdateChecker.downloadApk(
                context, info,
            ) { downloaded, total ->
                _updateState.value = com.plenara.app.ui.UpdateUiState.Downloading(
                    info, downloaded, total,
                )
            }
            result.onSuccess { file ->
                downloadedApkFile = file
                _updateState.value = com.plenara.app.ui.UpdateUiState.Downloaded(info)
                installDownloadedUpdate()
            }.onFailure { e ->
                if (e is CancellationException) throw e
                _updateState.value = com.plenara.app.ui.UpdateUiState.Failed(
                    e.message ?: "下载失败", info,
                )
            }
        }
    }

    fun installDownloadedUpdate() {
        val file = downloadedApkFile ?: return
        val context = getApplication<Application>()
        com.plenara.app.net.UpdateChecker.installApk(context, file)
            .onFailure {
                _notice.value = "无法调起安装器，可用浏览器直链下载"
            }
    }

    fun dismissUpdate() {
        val state = _updateState.value
        if (state is com.plenara.app.ui.UpdateUiState.Available) {
            _updateState.value = com.plenara.app.ui.UpdateUiState.Idle
        }
    }


    // ---------- v0.12 integration: quiz / decks / lesson / PBL / bg ----------

    /**
     * One-shot completion on the profile configured for [slot]
     * (大纲/内容/出题/语音； blank slot follows the active profile).
     * Returns null on any failure or timeout so callers degrade
     * (self-grade, local outline, keep old page) instead of crashing.
     */
    private suspend fun slotOneShot(
        slot: ModelSlot,
        prompt: String,
        timeoutMs: Long = 90_000,
    ): String? {
        val currentPrefs = settingsStore.currentPrefs()
        val config = currentPrefs.profileForSlot(slot) ?: return null
        if (!configIsConfigured(config)) return null
        val model = primaryModel(
            config, currentPrefs, forcePro = false, useRoutingSignal = false,
        )
        if (model.isBlank()) return null
        val key = keyChoices(config).firstOrNull() ?: return null
        return try {
            withTimeoutOrNull(timeoutMs) {
                chatClient.streamCompletion(
                    settings = ProviderSettings(
                        baseUrl = normalizeBaseUrl(config.baseUrl),
                        model = model,
                        apiKey = key.plain,
                    ),
                    turns = listOf(ChatTurn(role = "user", content = prompt)),
                    params = buildParams(
                        config, currentPrefs, model, forcePro = false,
                        toolsJson = null, thinkingOff = true,
                        streaming = false, useRoutingSignal = false,
                    ),
                    options = requestOptions(config),
                    requestId = "task:slot:${slot.name.lowercase()}",
                ) { }.text.trim().takeIf { it.isNotBlank() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** AI short-answer grading (出题槽位）; null degrades to self-grade. */
    suspend fun gradeShortAnswer(
        quiz: QuizData,
        answer: String,
    ): ShortAnswerGrade? {
        val prompt = buildString {
            appendLine("你是简答题批改老师。只输出一个 JSON 对象，不要解释、不要代码块。")
            appendLine(
                "{\"score\":0.0到1.0的得分率,\"correct\":true或false," +
                    "\"feedback\":\"评语：答对了什么、错/缺在哪\"," +
                    "\"missingPoints\":[\"缺失要点\"]}",
            )
            appendLine("题目：${quiz.question}")
            if (quiz.referenceAnswer.isNotBlank()) {
                appendLine("参考答案：${quiz.referenceAnswer}")
            }
            if (quiz.rubric.isNotBlank()) {
                appendLine("评分要点：${quiz.rubric}")
            }
            appendLine("学习者作答：$answer")
            append("按评分要点给部分分；意思对但措辞不同也算对；空白或答非所问给 0。")
        }
        val raw = slotOneShot(ModelSlot.QUIZ, prompt, timeoutMs = 45_000)
            ?: return null
        return BlockParser.parseShortGrade(raw)
    }

    /**
     * Composite identities already recorded this process (v0.19).
     * Dedupe is per QUESTION, not per message: several questions
     * in one message each record XP/evidence/wrong-book once.
     */
    private val recordedQuizIdentities =
        java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /**
     * Legacy single-question entry (classroom synthetic ids):
     * questionIndex 0 of [messageId].
     */
    fun recordQuizResult(messageId: Long, result: QuizResult) {
        recordQuizResult(
            QuizIdentity.of(messageId, 0, result.quiz),
            result,
        )
    }

    /**
     * Unified quiz-result recording (v0.12 all four types; v0.19
     * per-question identity): XP, concept evidence with outcome =
     * scoreRatio, wrong-book collection when not correct, and a
     * persisted result snapshot keyed by the composite identity
     * so every question in a multi-question message restores
     * independently after process death.
     *
     * Attempt row: DB v11 widened quiz_attempts to the composite
     * PK (messageId, questionIndex, contentHash), so EVERY
     * question writes its own attempt row and weekly stats count
     * them all. Legacy v10 rows carry questionIndex 0 /
     * contentHash "" and still match question 0 below.
     */
    fun recordQuizResult(identity: QuizIdentity, result: QuizResult) {
        if (!recordedQuizIdentities.add(identity.key)) return
        viewModelScope.launch {
            // Already answered in a previous process: the snapshot
            // (or, for question 0, the legacy attempt row) is the
            // record; never double-count XP/evidence. The card is
            // locked by the restored result, so this is a guard
            // against stale compositions, not a normal path.
            val alreadyRestored = restoredQuizResult(
                identity, result.quiz, prefs.value.quizResultsJson,
            )
            // Exact composite row, or the legacy v10 row (index 0,
            // empty hash) for question 0.
            val existingAttempt = dao.quizAttemptByIdentity(
                identity.messageId,
                identity.questionIndex,
                identity.contentHash,
            ) ?: if (identity.questionIndex == 0) {
                dao.quizAttemptByIdentity(identity.messageId, 0, "")
            } else {
                null
            }
            if (alreadyRestored != null) {
                // Heal a snapshot whose attempt row never landed
                // (process death between the two writes).
                if (existingAttempt == null) {
                    dao.upsertQuizAttempt(
                        QuizAttemptEntity(
                            messageId = identity.messageId,
                            selectedIndex = alreadyRestored
                                .selectedIndices.firstOrNull() ?: -1,
                            correct = alreadyRestored.correct,
                            createdAt = System.currentTimeMillis(),
                            concept = result.quiz.concept,
                            source = if (
                                result.quiz.type == QuizType.SINGLE
                            ) {
                                "quiz"
                            } else {
                                "quiz-" + result.quiz.type.id
                            },
                            questionIndex = identity.questionIndex,
                            contentHash = identity.contentHash,
                        ),
                    )
                }
                return@launch
            }
            if (existingAttempt != null) {
                // Attempt landed but the snapshot flush did not:
                // backfill the snapshot so the card restores, but
                // do not count XP/evidence a second time.
                persistQuizResultSnapshot(identity, result)
                return@launch
            }
            val quiz = result.quiz
            dao.upsertQuizAttempt(
                QuizAttemptEntity(
                    messageId = identity.messageId,
                    selectedIndex = result.selectedIndices
                        .firstOrNull() ?: -1,
                    correct = result.correct,
                    createdAt = System.currentTimeMillis(),
                    concept = quiz.concept,
                    source = if (quiz.type == QuizType.SINGLE) {
                        "quiz"
                    } else {
                        "quiz-" + quiz.type.id
                    },
                    questionIndex = identity.questionIndex,
                    contentHash = identity.contentHash,
                ),
            )
            // Same numbers as the legacy paths: single correct 10 /
            // wrong 2; other types correct 10 / partial 5 / wrong 2.
            val xp = when {
                result.correct -> 10
                quiz.type != QuizType.SINGLE && result.scoreRatio > 0.0 -> 5
                else -> 2
            }
            if (result.correct) {
                awardXp(xp) {
                    it.copy(totalQuizCorrect = it.totalQuizCorrect + 1)
                }
            } else {
                awardXp(xp)
            }
            quiz.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                applyEvidence(
                    concept = concept,
                    kind = com.plenara.app.agent.MasteryEvidenceKind.QUIZ,
                    outcome = result.scoreRatio,
                    evidenceText = if (quiz.type == QuizType.SINGLE) {
                        if (result.correct) "答题答对" else "答题答错"
                    } else {
                        "${quiz.type.label}得分率 " +
                            "${(result.scoreRatio * 100).toInt()}%"
                    },
                    weightScale = when (result.source) {
                        com.plenara.app.agent.QuizGradeSource.AI -> 0.9
                        com.plenara.app.agent.QuizGradeSource.SELF -> 0.5
                        com.plenara.app.agent.QuizGradeSource.LOCAL -> 1.0
                    },
                )
            }
            persistQuizResultSnapshot(identity, result)
            if (!result.correct) {
                collectWrongAnswer(identity, result)
            }
        }
    }

    private fun persistQuizResultSnapshot(
        identity: QuizIdentity,
        result: QuizResult,
    ) {
        updatePrefs { current ->
            val root = runCatching { JSONObject(current.quizResultsJson) }
                .getOrDefault(JSONObject())
            root.put(
                identity.key,
                JSONObject().apply {
                    put("messageId", identity.messageId)
                    put("questionIndex", identity.questionIndex)
                    put("hash", identity.contentHash)
                    put("type", result.quiz.type.id)
                    put("correct", result.correct)
                    put("score", result.score)
                    put("maxScore", result.maxScore)
                    put("selectedIndices", JSONArray(result.selectedIndices))
                    put("textAnswer", result.textAnswer ?: JSONObject.NULL)
                    put("feedback", result.feedback ?: JSONObject.NULL)
                    put("missingPoints", JSONArray(result.missingPoints))
                    put("source", result.source.id)
                    put("at", System.currentTimeMillis())
                },
            )
            // Keep the snapshot map bounded (newest 400 by time;
            // multi-question messages produce several entries).
            if (root.length() > 400) {
                val entries = mutableListOf<Pair<String, Long>>()
                val keys = root.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    entries += key to (root.optJSONObject(key)?.optLong("at") ?: 0L)
                }
                entries.sortedByDescending { it.second }
                    .drop(400)
                    .forEach { root.remove(it.first) }
            }
            current.copy(quizResultsJson = root.toString())
        }
    }

    /**
     * Restored result for one question, or null. Looks up the
     * composite key first; a legacy snapshot keyed by bare
     * messageId (pre-v0.19, non-single only) still restores
     * question 0. An entry whose stored hash differs from the
     * question's current content hash never restores — the
     * message was edited/regenerated and this is a new question.
     */
    fun restoredQuizResult(
        identity: QuizIdentity,
        quiz: QuizData,
        quizResultsJson: String,
    ): QuizResult? {
        val root = runCatching { JSONObject(quizResultsJson) }
            .getOrNull() ?: return null
        val entry = root.optJSONObject(identity.key)
            ?: if (identity.questionIndex == 0) {
                root.optJSONObject(identity.messageId.toString())
            } else {
                null
            }
            ?: return null
        if (entry.optString("type") != quiz.type.id) return null
        val storedHash = entry.optString("hash")
        if (storedHash.isNotEmpty() && storedHash != identity.contentHash) {
            return null
        }
        val selected = entry.optJSONArray("selectedIndices")?.let { array ->
            (0 until array.length()).map { array.optInt(it) }
        } ?: emptyList()
        val missing = entry.optJSONArray("missingPoints")?.let { array ->
            (0 until array.length()).map { array.optString(it) }
                .filter { it.isNotBlank() }
        } ?: emptyList()
        return QuizResult(
            quiz = quiz,
            correct = entry.optBoolean("correct"),
            score = entry.optDouble("score", 0.0),
            maxScore = entry.optDouble("maxScore", quiz.maxScore)
                .takeIf { it > 0.0 } ?: quiz.maxScore,
            selectedIndices = selected,
            textAnswer = entry.optString("textAnswer")
                .takeIf { it.isNotBlank() && it != "null" },
            feedback = entry.optString("feedback")
                .takeIf { it.isNotBlank() && it != "null" },
            missingPoints = missing,
            source = com.plenara.app.agent.QuizGradeSource.entries
                .firstOrNull { it.id == entry.optString("source") }
                ?: com.plenara.app.agent.QuizGradeSource.LOCAL,
        )
    }

    /** Legacy lookup: question 0 of [messageId]. */
    fun restoredQuizResult(
        messageId: Long,
        quiz: QuizData,
        quizResultsJson: String,
    ): QuizResult? = restoredQuizResult(
        QuizIdentity.of(messageId, 0, quiz), quiz, quizResultsJson,
    )

    private suspend fun collectWrongAnswer(
        identity: QuizIdentity,
        result: QuizResult,
    ) {
        val quiz = result.quiz
        val now = System.currentTimeMillis()
        // Wrong-book dedupe is by question text; suffix later
        // questions of a multi-question message so two identical
        // questions collect as separate entries instead of one
        // silently absorbing the other's redo count.
        val baseQuestion = if (quiz.type == QuizType.SINGLE) {
            quiz.question
        } else {
            "[${quiz.type.label}] ${quiz.question}"
        }
        val question = if (identity.questionIndex > 0) {
            "$baseQuestion（第 ${identity.questionIndex + 1} 题）"
        } else {
            baseQuestion
        }
        val explanation = buildString {
            when (quiz.type) {
                QuizType.MULTIPLE -> {
                    append(
                        "正确答案：" + quiz.effectiveAnswerIndices
                            .joinToString("") { ('A' + it).toString() } +
                            "；你选了：" + result.selectedIndices
                            .joinToString("") { ('A' + it).toString() }
                            .ifBlank { "（未选）" } + "。\n",
                    )
                }
                QuizType.FILL, QuizType.SHORT -> {
                    append("你的作答：${result.textAnswer.orEmpty()}\n")
                    append("参考答案：${quiz.canonicalAnswer}\n")
                    result.feedback?.takeIf { it.isNotBlank() }?.let {
                        append("批改评语：$it\n")
                    }
                    if (result.missingPoints.isNotEmpty()) {
                        append(
                            "缺失要点：" +
                                result.missingPoints.joinToString("；") + "\n",
                        )
                    }
                }
                QuizType.SINGLE -> Unit
            }
            append(quiz.explanation)
        }.trim()
        val existing = dao.openWrongByQuestion(question)
        if (existing != null) {
            dao.updateWrongAnswer(
                existing.copy(
                    selectedIndex = result.selectedIndices.firstOrNull() ?: -1,
                    explanation = explanation,
                    redoCount = existing.redoCount + 1,
                    createdAt = now,
                ),
            )
        } else {
            dao.insertWrongAnswer(
                WrongAnswerEntity(
                    question = question,
                    optionsJson = JSONArray(quiz.options).toString(),
                    selectedIndex = result.selectedIndices.firstOrNull() ?: -1,
                    answerIndex = quiz.effectiveAnswerIndices.firstOrNull() ?: -1,
                    explanation = explanation,
                    concept = quiz.concept,
                    createdAt = now,
                ),
            )
        }
        _notice.value = "已收入错题本"
    }

    // ---- Decks （讲义库） ----

    // ---- v0.17: deck edit undo/redo ----
    //
    // Persistence: SharedPreferences "plenara_deck_undo", one entry
    // per deck ("deck_<id>") holding DeckUndoCodec text. No DB
    // schema change and no migration; the deck row stays the source
    // of truth and a lost/corrupt history only loses undo depth.
    // Export/backup do not carry undo history (content still does).

    init {
        // Preload histories off the main thread so undo buttons have
        // correct enabled state when the library first shows.
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val prefs = deckUndoPrefs()
                    val loaded = prefs.all.entries.mapNotNull { (key, value) ->
                        val deckId = key.removePrefix("deck_")
                            .toLongOrNull() ?: return@mapNotNull null
                        val text = value as? String
                            ?: return@mapNotNull null
                        deckId to DeckUndoCodec.decode(text)
                    }
                    deckEditMutex.withLock {
                        loaded.forEach { (deckId, stack) ->
                            if (deckId !in deckUndoLoaded) {
                                deckUndoStacks[deckId] = stack
                                deckUndoLoaded += deckId
                            }
                        }
                        publishAllDeckUndoStates()
                    }
                }
            }
        }
    }

    private fun deckUndoPrefs() = getApplication<Application>()
        .getSharedPreferences("plenara_deck_undo", Context.MODE_PRIVATE)

    /** Caller must hold [deckEditMutex]. */
    private suspend fun ensureDeckUndoLoaded(deckId: Long) {
        if (deckId in deckUndoLoaded) return
        val text = withContext(Dispatchers.IO) {
            runCatching {
                deckUndoPrefs().getString("deck_$deckId", null)
            }.getOrNull()
        }
        deckUndoStacks[deckId] = DeckUndoCodec.decode(text)
        deckUndoLoaded += deckId
        publishDeckUndoState(deckId)
    }

    private fun publishDeckUndoState(deckId: Long) {
        val stack = deckUndoStacks[deckId]
        _deckUndoStates.value = _deckUndoStates.value + (deckId to
            DeckUndoUiState(
                canUndo = stack?.canUndo == true,
                canRedo = stack?.canRedo == true,
                undoLabel = stack?.peekUndo()?.label,
                redoLabel = stack?.peekRedo()?.label,
            ))
    }

    private fun publishAllDeckUndoStates() {
        _deckUndoStates.value = deckUndoStacks.mapValues { (_, stack) ->
            DeckUndoUiState(
                canUndo = stack.canUndo,
                canRedo = stack.canRedo,
                undoLabel = stack.peekUndo()?.label,
                redoLabel = stack.peekRedo()?.label,
            )
        }
    }

    /** Caller must hold [deckEditMutex]; writes are apply() (async). */
    private fun persistDeckUndo(deckId: Long) {
        val stack = deckUndoStacks[deckId] ?: return
        DeckUndoCodec.trimToChars(stack)
        val encoded = DeckUndoCodec.encode(stack)
        runCatching {
            deckUndoPrefs().edit().apply {
                if (stack.undoDepth == 0 && stack.redoDepth == 0) {
                    remove("deck_$deckId")
                } else {
                    putString("deck_$deckId", encoded)
                }
            }.apply()
        }
        publishDeckUndoState(deckId)
    }

    private fun snapshotOf(deck: DeckEntity, label: String) = DeckSnapshot(
        title = deck.title,
        status = deck.status,
        outlineJson = deck.outlineJson,
        pagesJson = deck.pagesJson,
        label = label,
        atEpochMs = System.currentTimeMillis(),
    )

    /**
     * Records the pre-edit state of [deck]. Must be called inside
     * [deckEditMutex] immediately before the mutation lands, so the
     * snapshot is exactly what undo returns to.
     */
    private suspend fun pushDeckUndoSnapshot(
        deck: DeckEntity,
        label: String,
    ) {
        ensureDeckUndoLoaded(deck.id)
        val stack = deckUndoStacks.getOrPut(deck.id) { UndoStack() }
        stack.push(snapshotOf(deck, label))
        persistDeckUndo(deck.id)
    }

    fun undoDeckEdit(deckId: Long) = applyDeckUndoRedo(deckId, undo = true)

    fun redoDeckEdit(deckId: Long) = applyDeckUndoRedo(deckId, undo = false)

    private fun applyDeckUndoRedo(deckId: Long, undo: Boolean) {
        viewModelScope.launch {
            deckEditMutex.withLock {
                ensureDeckUndoLoaded(deckId)
                val stack = deckUndoStacks[deckId]
                val target = if (undo) stack?.peekUndo()
                    else stack?.peekRedo()
                if (stack == null || target == null) {
                    _notice.value = if (undo) "没有可撤销的编辑"
                        else "没有可重做的编辑"
                    return@withLock
                }
                val deck = dao.deckById(deckId)
                if (deck == null || deck.deletedAt > 0L) {
                    _notice.value = "讲义不在讲义库里，无法撤销/重做"
                    return@withLock
                }
                if (deck.status == DeckStatus.GENERATING) {
                    _notice.value = "讲义正在生成中，生成完再撤销/重做"
                    return@withLock
                }
                // The current state goes to the opposite stack under
                // the same edit label, so redo/undo buttons name the
                // edit they will re-apply / revert.
                val restored = if (undo) {
                    stack.undo(snapshotOf(deck, target.label))
                } else {
                    stack.redo(snapshotOf(deck, target.label))
                } ?: return@withLock
                // Content rolls back; status must not regress a
                // deck that finished generating after the edit.
                val restoredStatus = when {
                    deck.status == DeckStatus.READY &&
                        restored.status != DeckStatus.READY ->
                        DeckStatus.READY
                    restored.status == DeckStatus.GENERATING &&
                        deck.status != DeckStatus.GENERATING ->
                        deck.status
                    else -> restored.status
                }
                dao.updateDeck(
                    deck.copy(
                        title = restored.title,
                        status = restoredStatus,
                        outlineJson = restored.outlineJson,
                        pagesJson = restored.pagesJson,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                persistDeckUndo(deckId)
                _notice.value = if (undo) {
                    "已撤销：${target.label}"
                } else {
                    "已重做：${target.label}"
                }
            }
        }
    }

    /** Drops a deck's undo history (hard delete from trash). */
    private fun clearDeckUndoHistory(deckId: Long) {
        viewModelScope.launch {
            deckEditMutex.withLock {
                deckUndoStacks.remove(deckId)
                deckUndoLoaded += deckId
                runCatching {
                    deckUndoPrefs().edit().remove("deck_$deckId").apply()
                }
                publishDeckUndoState(deckId)
            }
        }
    }

    /**
     * Edits one generated page's text. The slide script (classroom
     * spotlight lines) is preserved; a title change also syncs the
     * matching outline entry so library and outline stay aligned.
     */
    fun editDeckPage(
        deckId: Long,
        pageIndex: Int,
        title: String,
        body: String,
        note: String,
    ) {
        viewModelScope.launch {
            deckEditMutex.withLock {
                val deck = dao.deckById(deckId) ?: return@withLock
                if (deck.deletedAt > 0L) return@withLock
                if (deck.status == DeckStatus.GENERATING) {
                    _notice.value = "讲义正在生成中，生成完再编辑"
                    return@withLock
                }
                val pages = parseDeckPages(deck.pagesJson).toMutableList()
                val old = pages.getOrNull(pageIndex) ?: return@withLock
                val edited = old.copy(
                    title = title.trim(),
                    body = body.trim(),
                    note = note.trim(),
                )
                if (edited == old) return@withLock
                pushDeckUndoSnapshot(deck, "编辑第 ${pageIndex + 1} 页")
                pages[pageIndex] = edited
                var outlineJson = deck.outlineJson
                val outline = parseDeckOutline(deck.outlineJson)
                    .toMutableList()
                if (outline.size == pages.size &&
                    outline[pageIndex].title != edited.title
                ) {
                    outline[pageIndex] = outline[pageIndex]
                        .copy(title = edited.title)
                    outlineJson = deckOutlineJson(outline)
                }
                dao.updateDeck(
                    deck.copy(
                        outlineJson = outlineJson,
                        pagesJson = deckPagesJson(pages),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                _notice.value = "第 ${pageIndex + 1} 页已保存，可撤销"
            }
        }
    }

    /**
     * Deletes one page (or one outline section while pages are not
     * generated yet). Undo restores it; deleting the last page
     * returns the deck to outline-only instead of a broken state.
     */
    fun deleteDeckPage(deckId: Long, pageIndex: Int) {
        viewModelScope.launch {
            deckEditMutex.withLock {
                val deck = dao.deckById(deckId) ?: return@withLock
                if (deck.deletedAt > 0L) return@withLock
                if (deck.status == DeckStatus.GENERATING) {
                    _notice.value = "讲义正在生成中，生成完再编辑"
                    return@withLock
                }
                val pages = parseDeckPages(deck.pagesJson).toMutableList()
                val outline = parseDeckOutline(deck.outlineJson)
                    .toMutableList()
                if (pages.isNotEmpty()) {
                    if (pageIndex !in pages.indices) return@withLock
                    pushDeckUndoSnapshot(
                        deck, "删除第 ${pageIndex + 1} 页",
                    )
                    pages.removeAt(pageIndex)
                    if (outline.size == pages.size + 1) {
                        outline.removeAt(pageIndex)
                    }
                    dao.updateDeck(
                        deck.copy(
                            status = if (pages.isEmpty() &&
                                outline.isNotEmpty()
                            ) {
                                DeckStatus.OUTLINE
                            } else {
                                deck.status
                            },
                            outlineJson = deckOutlineJson(outline),
                            pagesJson = deckPagesJson(pages),
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                    _notice.value = "第 ${pageIndex + 1} 页已删除，可撤销"
                } else {
                    if (pageIndex !in outline.indices) return@withLock
                    pushDeckUndoSnapshot(
                        deck, "删除大纲第 ${pageIndex + 1} 节",
                    )
                    outline.removeAt(pageIndex)
                    dao.updateDeck(
                        deck.copy(
                            outlineJson = deckOutlineJson(outline),
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                    _notice.value = "大纲第 ${pageIndex + 1} 节已删除，可撤销"
                }
            }
        }
    }

    /**
     * Edits one outline section of a saved deck (title/goal). When
     * pages already exist and line up 1:1, the page title follows.
     */
    fun editDeckOutlineSection(
        deckId: Long,
        sectionIndex: Int,
        title: String,
        goal: String,
    ) {
        viewModelScope.launch {
            deckEditMutex.withLock {
                val deck = dao.deckById(deckId) ?: return@withLock
                if (deck.deletedAt > 0L) return@withLock
                if (deck.status == DeckStatus.GENERATING) {
                    _notice.value = "讲义正在生成中，生成完再编辑"
                    return@withLock
                }
                val outline = parseDeckOutline(deck.outlineJson)
                    .toMutableList()
                val old = outline.getOrNull(sectionIndex)
                    ?: return@withLock
                val edited = LessonOutlineSection(
                    title = title.trim(),
                    goal = goal.trim(),
                )
                if (edited.title.isEmpty() || edited == old) {
                    return@withLock
                }
                pushDeckUndoSnapshot(
                    deck, "编辑大纲第 ${sectionIndex + 1} 节",
                )
                outline[sectionIndex] = edited
                var pagesJson = deck.pagesJson
                val pages = parseDeckPages(deck.pagesJson).toMutableList()
                if (pages.size == outline.size &&
                    pages[sectionIndex].title != edited.title
                ) {
                    pages[sectionIndex] = pages[sectionIndex]
                        .copy(title = edited.title)
                    pagesJson = deckPagesJson(pages)
                }
                dao.updateDeck(
                    deck.copy(
                        outlineJson = deckOutlineJson(outline),
                        pagesJson = pagesJson,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                _notice.value = "大纲第 ${sectionIndex + 1} 节已保存，可撤销"
            }
        }
    }

    /** Bulk outline edit for a saved deck (whole outline replaced). */
    fun updateDeckOutlineSections(
        deckId: Long,
        sections: List<LessonOutlineSection>,
    ) {
        val cleaned = sections
            .map { it.copy(title = it.title.trim(), goal = it.goal.trim()) }
            .filter { it.title.isNotEmpty() }
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            deckEditMutex.withLock {
                val deck = dao.deckById(deckId) ?: return@withLock
                if (deck.deletedAt > 0L) return@withLock
                if (deck.status == DeckStatus.GENERATING) {
                    _notice.value = "讲义正在生成中，生成完再编辑"
                    return@withLock
                }
                val newJson = deckOutlineJson(cleaned)
                if (newJson == deck.outlineJson) return@withLock
                pushDeckUndoSnapshot(deck, "编辑大纲")
                dao.updateDeckOutline(
                    deckId, newJson, deck.status,
                    System.currentTimeMillis(),
                )
                _notice.value = "大纲已保存，可撤销"
            }
        }
    }

    fun deckDataOf(deck: DeckEntity): DeckData = DeckData(
        title = deck.title,
        slides = parseDeckPages(deck.pagesJson),
    )

    private fun parseDeckPages(pagesJson: String): List<SlideData> =
        runCatching {
            val array = JSONArray(pagesJson)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    val body = obj.optString("body").trim()
                    if (title.isEmpty() && body.isEmpty()) continue
                    add(
                        SlideData(
                            title = title,
                            body = body,
                            note = obj.optString("note").trim(),
                            script = BlockParser.parseSlideScript(
                                obj.optJSONArray("script"),
                            ),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())

    private fun deckPagesJson(slides: List<SlideData>): String =
        JSONArray().apply {
            slides.forEach { slide ->
                put(
                    JSONObject().apply {
                        put("title", slide.title)
                        put("body", slide.body)
                        put("note", slide.note)
                        if (slide.script.isNotEmpty()) {
                            put(
                                "script",
                                JSONArray().apply {
                                    slide.script.forEach { step ->
                                        put(
                                            JSONObject().apply {
                                                put("focus", step.focus)
                                                put("say", step.say)
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    },
                )
            }
        }.toString()

    private fun deckOutlineJson(sections: List<LessonOutlineSection>): String =
        JSONArray().apply {
            sections.forEach { section ->
                put(
                    JSONObject().apply {
                        put("title", section.title)
                        put("goal", section.goal)
                    },
                )
            }
        }.toString()

    private fun parseDeckOutline(outlineJson: String): List<LessonOutlineSection> =
        runCatching {
            val array = JSONArray(outlineJson)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    if (title.isEmpty()) continue
                    add(
                        LessonOutlineSection(
                            title = title,
                            goal = obj.optString("goal").trim(),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())

    /**
     * Persists a deck block from a reply into the deck library
     * (deduplicated per session by title + pages, so regenerating a
     * reply or the whole-lesson flow never duplicates the asset).
     */
    private suspend fun saveDeckFromReply(sessionId: Long, deck: DeckData) {
        if (deck.slides.isEmpty()) return
        val pagesJson = deckPagesJson(deck.slides)
        val title = deck.title.trim().ifBlank { "未命名讲义" }
        val existing = runCatching {
            dao.observeDecksForSession(sessionId).first()
        }.getOrDefault(emptyList())
        if (existing.any { it.title == title && it.pagesJson == pagesJson }) {
            return
        }
        val now = System.currentTimeMillis()
        dao.insertDeck(
            DeckEntity(
                title = title,
                sessionId = sessionId,
                status = DeckStatus.READY,
                outlineJson = deckOutlineJson(
                    deck.slides.map { LessonOutlineSection(it.title, "") },
                ),
                pagesJson = pagesJson,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    fun deleteDeck(deckId: Long) {
        viewModelScope.launch {
            dao.softDeleteDeck(deckId, System.currentTimeMillis())
            _notice.value = "讲义已移入回收站，可恢复"
        }
    }

    fun restoreTrashDeck(id: Long) {
        viewModelScope.launch {
            dao.restoreDeck(id)
            _notice.value = "讲义已恢复"
        }
    }

    fun purgeTrashDeck(id: Long) {
        viewModelScope.launch {
            dao.deleteDeck(id)
            clearDeckUndoHistory(id)
            _notice.value = "已彻底删除"
        }
    }

    /** Reorders pages (or the outline while pages are not generated). */
    fun reorderDeckPages(deckId: Long, fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        viewModelScope.launch {
            deckEditMutex.withLock {
            val deck = dao.deckById(deckId) ?: return@withLock
            if (deck.deletedAt > 0L) return@withLock
            if (deck.status == DeckStatus.GENERATING) {
                _notice.value = "讲义正在生成中，生成完再编辑"
                return@withLock
            }
            val now = System.currentTimeMillis()
            val pages = parseDeckPages(deck.pagesJson).toMutableList()
            if (pages.isNotEmpty()) {
                if (fromIndex !in pages.indices || toIndex !in pages.indices) {
                    return@withLock
                }
                pushDeckUndoSnapshot(deck, "重排页面")
                pages.add(toIndex, pages.removeAt(fromIndex))
                val outline = parseDeckOutline(deck.outlineJson).toMutableList()
                if (outline.size == pages.size &&
                    fromIndex in outline.indices && toIndex in outline.indices
                ) {
                    outline.add(toIndex, outline.removeAt(fromIndex))
                    dao.updateDeckOutline(
                        deckId, deckOutlineJson(outline), deck.status, now,
                    )
                }
                dao.updateDeckPages(
                    deckId, deckPagesJson(pages), deck.status, now,
                )
            } else {
                val outline = parseDeckOutline(deck.outlineJson).toMutableList()
                if (fromIndex !in outline.indices ||
                    toIndex !in outline.indices
                ) {
                    return@withLock
                }
                pushDeckUndoSnapshot(deck, "重排大纲")
                outline.add(toIndex, outline.removeAt(fromIndex))
                dao.updateDeckOutline(
                    deckId, deckOutlineJson(outline), deck.status, now,
                )
            }
            }
        }
    }

    /** Single-page regeneration on the 内容 slot, as a background task. */
    fun regenerateDeckPage(deckId: Long, pageIndex: Int) {
        if (_deckBusyPage.value != null) {
            _notice.value = "已有讲义页正在重生成，等它完成再试"
            return
        }
        if (!modelConfigured()) {
            _notice.value = "还没有配置模型，先去「我的」填 API Key"
            return
        }
        _deckBusyPage.value = deckId to pageIndex
        val taskId = "deck-page-$deckId-$pageIndex"
        val job = viewModelScope.launch {
            val app = getApplication<Application>()
            BackgroundTasks.start(app, taskId, "重生成讲义页", "第 ${pageIndex + 1} 页")
            try {
                val deck = dao.deckById(deckId)
                    ?: throw IllegalStateException("讲义不存在")
                val pages = parseDeckPages(deck.pagesJson).toMutableList()
                val outline = parseDeckOutline(deck.outlineJson)
                val section = outline.getOrNull(pageIndex)
                val old = pages.getOrNull(pageIndex)
                val prompt = buildString {
                    appendLine("重写讲义《${deck.title}》的第 ${pageIndex + 1} 页。")
                    appendLine(
                        "本页标题：${section?.title ?: old?.title.orEmpty()}",
                    )
                    if (!section?.goal.isNullOrBlank()) {
                        appendLine("本页目标：${section?.goal}")
                    }
                    if (!old?.body.isNullOrBlank()) {
                        appendLine("旧内容（参考，可推翻）：\n${old?.body}")
                    }
                    appendLine(
                        "只输出一个 JSON 对象：{\"title\":\"页标题\"," +
                            "\"body\":\"Markdown 正文（段落间空行），每页一个核心要点\"," +
                            "\"note\":\"整页讲授词\"," +
                            "\"script\":[{\"focus\":0,\"say\":\"聚光标题时讲的话\"}," +
                            "{\"focus\":1,\"say\":\"聚光第一段时讲的话\"}]}" +
                            "。script 按元素顺序写满，say 为聚光该元素时的讲解词",
                    )
                }
                BackgroundTasks.updateProgress(app, taskId, 40, "模型生成中")
                val raw = slotOneShot(ModelSlot.CONTENT, prompt)
                val slide = raw?.let { parseSlideJson(it) }
                if (slide == null) {
                    BackgroundTasks.fail(app, taskId, "生成失败")
                    _notice.value = "这一页重生成失败，已保留原页，请重试"
                    return@launch
                }
                // Re-read before write-back: concurrent reorder/other
                // page edits during generation must not be clobbered,
                // and a deleted deck must not be resurrected. The
                // undo snapshot is taken here (of the fresh state),
                // so undoing a regeneration keeps edits made while
                // the model was working.
                val saved = deckEditMutex.withLock {
                    val fresh = dao.deckById(deckId)
                    if (fresh == null || fresh.deletedAt > 0L) {
                        false
                    } else {
                        val freshPages = parseDeckPages(fresh.pagesJson)
                            .toMutableList()
                        val freshOutline = parseDeckOutline(
                            fresh.outlineJson,
                        )
                        val existed = pageIndex in freshPages.indices
                        pushDeckUndoSnapshot(
                            fresh,
                            if (existed) {
                                "重生成第 ${pageIndex + 1} 页"
                            } else {
                                "生成第 ${pageIndex + 1} 页"
                            },
                        )
                        if (existed) {
                            freshPages[pageIndex] = slide
                        } else {
                            while (freshPages.size < pageIndex) {
                                val i = freshPages.size
                                freshPages += SlideData(
                                    title = freshOutline.getOrNull(i)
                                        ?.title ?: "第 ${i + 1} 节",
                                    body = "（这一节还没生成，" +
                                        "可单页重生成。）",
                                    note = "",
                                )
                            }
                            freshPages += slide
                        }
                        dao.updateDeckPages(
                            deckId, deckPagesJson(freshPages),
                            DeckStatus.READY, System.currentTimeMillis(),
                        )
                        true
                    }
                }
                if (!saved) {
                    _notice.value = "讲义已被删除，重生成结果未保存"
                    return@launch
                }
                BackgroundTasks.complete(app, taskId, "第 ${pageIndex + 1} 页已更新")
                _notice.value = "第 ${pageIndex + 1} 页已重生成"
            } catch (e: CancellationException) {
                BackgroundTasks.cancel(
                    getApplication<Application>(), taskId,
                )
                throw e
            } catch (e: Exception) {
                BackgroundTasks.fail(
                    getApplication<Application>(), taskId,
                    e.message ?: "生成失败",
                )
                _notice.value = "这一页重生成失败，已保留原页"
            } finally {
                _deckBusyPage.value = null
                backgroundJobs.remove(taskId)
            }
        }
        backgroundJobs[taskId] = job
    }

    private fun parseSlideJson(raw: String): SlideData? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = runCatching {
            JSONObject(raw.substring(start, end + 1))
        }.getOrNull() ?: return null
        val title = obj.optString("title").trim()
        val body = obj.optString("body").trim()
        if (title.isEmpty() && body.isEmpty()) return null
        return SlideData(
            title = title,
            body = body,
            note = obj.optString("note").trim(),
            script = BlockParser.parseSlideScript(obj.optJSONArray("script")),
        )
    }

    // ---- v0.17: mid-generation steering （中途引导） ----
    //
    // Applies to the whole-lesson section loop (confirmLessonOutline
    // and resumeLessonGeneration). Classroom beats are generated
    // on demand per slide, not by this loop, so steering does not
    // reach them; after a lesson finishes, late steering becomes a
    // follow-up suggestion instead of being dropped.

    private fun steeringLabels(totalSections: Int): List<String> =
        lessonSteeringState.instructions.map { instruction ->
            val applied = instruction.appliedFromSection
            when {
                applied == null ->
                    "${instruction.displayText}（待生效）"
                applied >= totalSections ->
                    "${instruction.displayText}（测验/闪卡起生效）"
                else ->
                    "${instruction.displayText}（第 ${applied + 1} 节起生效）"
            }
        }

    private fun publishLessonSteering(
        topic: String,
        active: Boolean,
        sectionIndex: Int,
        totalSections: Int,
        deckId: Long,
        resumableDeckId: Long? = null,
        remainingSections: Int = 0,
    ) {
        _lessonSteering.value = LessonSteeringUiState(
            topic = topic,
            active = active,
            sectionIndex = sectionIndex,
            totalSections = totalSections,
            instructionLabels = steeringLabels(totalSections),
            skipPending = lessonSteeringState.skipPending,
            followUp = lessonSteeringState.followUp,
            deckId = deckId,
            resumableDeckId = resumableDeckId,
            remainingSections = remainingSections,
        )
    }

    /**
     * Submits one steering instruction from the progress UI.
     * While generating (or stopped with sections remaining) it
     * applies to every not-yet-started section; after the lesson
     * finished it becomes a follow-up suggestion card.
     */
    fun submitLessonSteering(kind: SteeringKind, text: String = "") {
        val ui = _lessonSteering.value
        if (ui == null) {
            _notice.value = "当前没有正在生成的整课"
            return
        }
        if (ui.active || ui.resumableDeckId != null) {
            lessonSteeringState = LessonSteering.add(
                lessonSteeringState, kind, text,
                currentSection = ui.sectionIndex,
            )
            publishLessonSteering(
                topic = ui.topic,
                active = ui.active,
                sectionIndex = ui.sectionIndex,
                totalSections = ui.totalSections,
                deckId = ui.deckId,
                resumableDeckId = ui.resumableDeckId,
                remainingSections = ui.remainingSections,
            )
        } else {
            // Generation already finished: keep the intent as a
            // follow-up suggestion the learner can send as a message.
            lessonSteeringState = lessonSteeringState.copy(
                followUp = LessonSteering.followUpText(kind, text),
            )
            publishLessonSteering(
                topic = ui.topic,
                active = false,
                sectionIndex = ui.sectionIndex,
                totalSections = ui.totalSections,
                deckId = ui.deckId,
            )
        }
    }

    fun dismissLessonFollowUp() {
        val ui = _lessonSteering.value ?: return
        lessonSteeringState = lessonSteeringState.copy(followUp = null)
        if (!ui.active && ui.resumableDeckId == null) {
            _lessonSteering.value = null
            lessonSteeringState = LessonSteeringState()
        } else {
            publishLessonSteering(
                topic = ui.topic,
                active = ui.active,
                sectionIndex = ui.sectionIndex,
                totalSections = ui.totalSections,
                deckId = ui.deckId,
                resumableDeckId = ui.resumableDeckId,
                remainingSections = ui.remainingSections,
            )
        }
    }

    /** Section prompt shared by fresh generation and resume. */
    private fun lessonSectionPrompt(
        topic: String,
        index: Int,
        sections: List<LessonOutlineSection>,
        depthLabel: String?,
    ): String {
        val section = sections[index]
        val steeringBlock = LessonSteering.promptBlock(
            lessonSteeringState,
        )
        return buildString {
            appendLine(
                "为整课《$topic》写第 ${index + 1}/${sections.size} 节讲义页。",
            )
            appendLine("本节标题：${section.title}")
            if (section.goal.isNotBlank()) {
                appendLine("本节目标：${section.goal}")
            }
            appendLine(
                "全课大纲：" + sections.joinToString("、") { it.title },
            )
            if (!depthLabel.isNullOrBlank()) {
                appendLine("深度：$depthLabel。只讲本节，不要重复其他节。")
            } else {
                appendLine("只讲本节，不要重复其他节。")
            }
            if (steeringBlock.isNotBlank()) {
                appendLine(steeringBlock)
            }
            append(
                "只输出一个 JSON 对象：{\"title\":\"页标题\"," +
                    "\"body\":\"Markdown 正文（段落间空行），适合对比用表格，" +
                    "公式用 LaTeX\",\"note\":\"整页讲授词\"," +
                    "\"script\":[{\"focus\":0,\"say\":\"聚光标题时讲的话\"}," +
                    "{\"focus\":1,\"say\":\"聚光第一段时讲的话\"}]}" +
                    "。script 按元素顺序写满：focus 0=标题，1 起为 body 段落，" +
                    "say 是聚光该元素时朗读的讲解词",
            )
            appendLine()
            appendLine(Classroom.actionsProtocolPrompt())
            appendLine(
                "本节若涉及斜抛/单摆/弹簧/电路/透镜/波等可动手调的物理场景，" +
                    "在 body 里嵌入一个 plenara-sim 互动实验块（kind 与 params " +
                    "格式见系统提示），让学习者拖滑杆看读数变化。",
            )
        }
    }

    /**
     * Continues a stopped/failed whole lesson from its checkpoint:
     * pages already in the deck are kept, remaining outline
     * sections are generated with any steering submitted before
     * the stop (or during the resume) applied. Quiz/cards/audio
     * are not regenerated on resume — the deck is the deliverable.
     */
    fun resumeLessonGeneration(deckId: Long) {
        if (isGenerationBusy()) {
            _notice.value = "正在生成中，先等回复完成"
            return
        }
        if (!modelConfigured()) {
            _notice.value = "还没有配置模型，先去「我的」填 API Key"
            return
        }
        generationStarting = true
        _isStreaming.value = true
        val taskId = "lesson-generate"
        val job = viewModelScope.launch {
            val app = getApplication<Application>()
            var topic = ""
            var totalSections = 0
            var completedSections = 0
            try {
                val deck = dao.deckById(deckId)
                if (deck == null || deck.deletedAt > 0L) {
                    _notice.value = "讲义不存在，无法继续生成"
                    return@launch
                }
                topic = deck.title
                val sections = parseDeckOutline(deck.outlineJson)
                totalSections = sections.size
                val slides = parseDeckPages(deck.pagesJson).toMutableList()
                completedSections = slides.size
                if (sections.isEmpty() || slides.size >= sections.size) {
                    _notice.value = "这份讲义已经生成完整了"
                    if (_lessonSteering.value?.deckId == deckId) {
                        _lessonSteering.value = null
                        lessonSteeringState = LessonSteeringState()
                    }
                    return@launch
                }
                // Steering from before the stop only carries over to
                // the same deck; resuming another deck starts clean
                // but can be steered while it runs.
                if (_lessonSteering.value?.deckId != deckId) {
                    lessonSteeringState = LessonSteeringState()
                }
                _streamingSpeakerName.value = "整课生成"
                streamBatcher.setText(
                    "正在继续生成「$topic」剩余 " +
                        "${sections.size - slides.size} 节…",
                )
                BackgroundTasks.start(
                    app, taskId, "继续生成整课", topic,
                    checkpoint = deckPagesJson(slides),
                )
                publishLessonSteering(
                    topic = topic, active = true,
                    sectionIndex = slides.size,
                    totalSections = sections.size, deckId = deckId,
                )
                var generatedPages = 0
                var skippedPages = 0
                for (index in slides.size until sections.size) {
                    val section = sections[index]
                    completedSections = index
                    publishLessonSteering(
                        topic = topic, active = true,
                        sectionIndex = index,
                        totalSections = sections.size, deckId = deckId,
                    )
                    BackgroundTasks.updateProgress(
                        app, taskId, index * 100 / sections.size,
                        "第 ${index + 1}/${sections.size} 节：${section.title}",
                    )
                    val (skip, afterSkip) = LessonSteering.consumeSkip(
                        lessonSteeringState, index,
                    )
                    lessonSteeringState = afterSkip
                    if (skip) {
                        skippedPages++
                        slides += SlideData(
                            title = section.title,
                            body = "（已按你的中途引导跳过本节，" +
                                "可在讲义库单页重生成。）",
                            note = "",
                        )
                    } else {
                        streamBatcher.setText(
                            "正在生成第 ${index + 1}/${sections.size} 节：" +
                                section.title + "…",
                        )
                        val prompt = lessonSectionPrompt(
                            topic, index, sections, depthLabel = null,
                        )
                        lessonSteeringState = LessonSteering.markApplied(
                            lessonSteeringState, index,
                        )
                        publishLessonSteering(
                            topic = topic, active = true,
                            sectionIndex = index,
                            totalSections = sections.size, deckId = deckId,
                        )
                        val raw = slotOneShot(
                            ModelSlot.CONTENT, prompt, 120_000,
                        )
                        val parsedSlide = raw?.let { parseSlideJson(it) }
                        if (parsedSlide != null) generatedPages++
                        slides += parsedSlide ?: SlideData(
                            title = section.title,
                            body = section.goal.ifBlank {
                                "（这一节生成失败，可在讲义库单页重生成。）"
                            },
                            note = "",
                        )
                    }
                    completedSections = slides.size
                    dao.updateDeckPages(
                        deckId, deckPagesJson(slides),
                        DeckStatus.GENERATING, System.currentTimeMillis(),
                    )
                    BackgroundTasks.saveCheckpoint(
                        app, taskId, deckPagesJson(slides),
                        "已完成 ${slides.size}/${sections.size} 节",
                    )
                }
                val anyContent = slides.any { slide ->
                    slide.body.isNotBlank() &&
                        !slide.body.startsWith("（已按你的中途引导跳过")
                }
                dao.updateDeckPages(
                    deckId, deckPagesJson(slides),
                    if (anyContent) DeckStatus.READY else DeckStatus.FAILED,
                    System.currentTimeMillis(),
                )
                if (generatedPages == 0 && skippedPages == 0 &&
                    !anyContent
                ) {
                    BackgroundTasks.fail(app, taskId, "继续生成失败")
                    _notice.value = "继续生成失败：模型没有返回内容"
                    publishLessonSteering(
                        topic = topic, active = false,
                        sectionIndex = completedSections,
                        totalSections = totalSections, deckId = deckId,
                        resumableDeckId = deckId,
                        remainingSections =
                            (totalSections - completedSections)
                                .coerceAtLeast(0),
                    )
                    return@launch
                }
                lessonSteeringState = LessonSteering.finish(
                    lessonSteeringState,
                )
                publishLessonSteering(
                    topic = topic, active = false,
                    sectionIndex = totalSections,
                    totalSections = totalSections, deckId = deckId,
                )
                BackgroundTasks.complete(app, taskId, "剩余章节已生成")
                _notice.value =
                    "剩余章节已生成，讲义已更新（测验/闪卡未重新生成）"
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    runCatching {
                        dao.setDeckStatus(
                            deckId, DeckStatus.FAILED,
                            System.currentTimeMillis(),
                        )
                    }
                }
                BackgroundTasks.cancel(app, taskId)
                if (topic.isNotBlank()) {
                    publishLessonSteering(
                        topic = topic, active = false,
                        sectionIndex = completedSections,
                        totalSections = totalSections, deckId = deckId,
                        resumableDeckId = deckId,
                        remainingSections =
                            (totalSections - completedSections)
                                .coerceAtLeast(0),
                    )
                }
                _notice.value =
                    "已停止，已生成的页保留在讲义库，可继续生成剩余章节"
                throw e
            } catch (e: Exception) {
                runCatching {
                    dao.setDeckStatus(
                        deckId, DeckStatus.FAILED,
                        System.currentTimeMillis(),
                    )
                }
                BackgroundTasks.fail(
                    app, taskId, e.message ?: "生成失败",
                )
                if (topic.isNotBlank()) {
                    publishLessonSteering(
                        topic = topic, active = false,
                        sectionIndex = completedSections,
                        totalSections = totalSections, deckId = deckId,
                        resumableDeckId = deckId,
                        remainingSections =
                            (totalSections - completedSections)
                                .coerceAtLeast(0),
                    )
                }
                _error.value =
                    "继续生成失败：${e.message ?: "请检查模型配置"}"
            } finally {
                generationStarting = false
                _isStreaming.value = false
                _streamingSpeakerName.value = null
                streamBatcher.reset()
                backgroundJobs.remove(taskId)
            }
        }
        backgroundJobs[taskId] = job
        generationJob = job
    }

    // ---- Whole lesson: outline first ----

    fun requestLessonOutline(topic: String, minutes: Int, depthLabel: String) {
        val trimmed = topic.trim()
        if (trimmed.isEmpty() || _lessonOutline.value?.loading == true) return
        if (isGenerationBusy()) {
            _notice.value = "正在生成中，先等回复完成再生成整课"
            return
        }
        if (!modelConfigured()) {
            _notice.value = "还没有配置模型，先去「我的」填 API Key 再开课"
            return
        }
        _lessonOutline.value = LessonOutlineDraft(
            topic = trimmed, minutes = minutes, depthLabel = depthLabel,
            sections = emptyList(), loading = true,
        )
        val taskId = "lesson-outline"
        val job = viewModelScope.launch {
            val app = getApplication<Application>()
            BackgroundTasks.start(app, taskId, "生成整课大纲", trimmed)
            try {
                val count = when (minutes) {
                    in 0..15 -> "5-6"
                    in 16..30 -> "7-9"
                    in 31..45 -> "9-11"
                    else -> "11-14"
                }
                val prompt = buildString {
                    appendLine("为一节课设计大纲，只输出 JSON 数组，不要解释。")
                    appendLine("主题：$trimmed；时长约 $minutes 分钟；深度：$depthLabel。")
                    appendLine("共 $count 节，每节一个核心要点，顺序符合认知梯度。")
                    append(
                        "格式：[{\"title\":\"节标题\",\"goal\":\"这一节要让学习者会什么\"}]",
                    )
                }
                val raw = slotOneShot(ModelSlot.OUTLINE, prompt, 60_000)
                val sections = raw?.let { parseOutlineSections(it) }
                    .orEmpty()
                if (sections.isEmpty()) {
                    BackgroundTasks.fail(app, taskId, "大纲生成失败")
                    _lessonOutline.value = LessonOutlineDraft(
                        topic = trimmed, minutes = minutes,
                        depthLabel = depthLabel,
                        sections = fallbackOutlineSections(trimmed),
                        loading = false,
                        error = "模型大纲生成失败，已给出可编辑的默认大纲，" +
                            "改好后点「按大纲生成」。",
                    )
                } else {
                    BackgroundTasks.complete(app, taskId, "大纲已生成")
                    _lessonOutline.value = LessonOutlineDraft(
                        topic = trimmed, minutes = minutes,
                        depthLabel = depthLabel,
                        sections = sections, loading = false,
                    )
                }
            } catch (e: CancellationException) {
                BackgroundTasks.cancel(app, taskId)
                // Only clear our own draft; a newer outline requested
                // right after cancel must survive.
                if (_lessonOutline.value?.topic == trimmed &&
                    _lessonOutline.value?.loading == true
                ) {
                    _lessonOutline.value = null
                }
                throw e
            } finally {
                if (backgroundJobs[taskId]?.isActive != true) {
                    backgroundJobs.remove(taskId)
                }
            }
        }
        backgroundJobs[taskId] = job
    }

    private fun parseOutlineSections(raw: String): List<LessonOutlineSection> {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        return runCatching {
            val array = JSONArray(raw.substring(start, end + 1))
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i)
                    val title = obj?.optString("title")?.trim()
                        ?: array.optString(i).trim()
                    if (title.isEmpty()) continue
                    add(
                        LessonOutlineSection(
                            title = title.take(80),
                            goal = obj?.optString("goal")?.trim()
                                .orEmpty().take(200),
                        ),
                    )
                }
            }.take(16)
        }.getOrDefault(emptyList())
    }

    private fun fallbackOutlineSections(
        topic: String,
    ): List<LessonOutlineSection> = listOf(
        LessonOutlineSection("为什么学$topic", "说清它解决什么问题"),
        LessonOutlineSection("核心概念", "建立准确定义与直觉"),
        LessonOutlineSection("关键原理", "讲清机制与推导"),
        LessonOutlineSection("典型例子", "用例子验证理解"),
        LessonOutlineSection("常见误解与边界", "指出易错点与适用范围"),
        LessonOutlineSection("小结与练习", "收束要点并自测"),
    )

    fun updateLessonOutline(sections: List<LessonOutlineSection>) {
        val draft = _lessonOutline.value ?: return
        _lessonOutline.value = draft.copy(sections = sections)
    }

    fun dismissLessonOutline() {
        backgroundJobs["lesson-outline"]?.cancel()
        _lessonOutline.value = null
    }

    /**
     * Confirmed outline -> generate section by section into a deck
     * asset (pages land incrementally, so interruption keeps what is
     * done), then quiz/cards/audio, then one assistant message with
     * the full lesson. Runs as a background task with progress.
     */
    fun confirmLessonOutline() {
        val draft = _lessonOutline.value ?: return
        val sections = draft.sections
            .map { it.copy(title = it.title.trim(), goal = it.goal.trim()) }
            .filter { it.title.isNotEmpty() }
        if (sections.isEmpty() || draft.loading) return
        if (isGenerationBusy()) {
            _notice.value = "正在生成中，先等回复完成"
            return
        }
        if (!modelConfigured()) {
            _notice.value = "还没有配置模型，先去「我的」填 API Key"
            return
        }
        _lessonOutline.value = null
        // Claim synchronously: no double-generation window.
        generationStarting = true
        _isStreaming.value = true
        // v0.17: fresh steering for this lesson; the progress UI
        // can submit instructions from the first section on.
        lessonSteeringState = LessonSteeringState()
        publishLessonSteering(
            topic = draft.topic, active = true, sectionIndex = 0,
            totalSections = sections.size, deckId = 0L,
        )
        val taskId = "lesson-generate"
        val job = viewModelScope.launch {
            val app = getApplication<Application>()
            val currentPrefs = settingsStore.currentPrefs()
            var deckId = 0L
            var completedSections = 0
            _isStreaming.value = true
            _streamingSpeakerName.value = "整课生成"
            streamBatcher.setText("正在按大纲逐节生成「${draft.topic}」…")
            BackgroundTasks.start(
                app, taskId, "生成整课", draft.topic,
                checkpoint = deckOutlineJson(sections),
            )
            try {
                val now = System.currentTimeMillis()
                val sessionId = _currentSessionId.value ?: dao.insertSession(
                    SessionEntity(
                        title = draft.topic.take(24),
                        createdAt = now,
                        updatedAt = now,
                        mode = _selectedMode.value,
                        depth = _selectedDepth.value,
                        roundtable = false,
                        sourceIdsJson = JSONArray(
                            _selectedSourceIds.value.sorted(),
                        ).toString(),
                        webSearch = _webSearchOn.value,
                        configId = _selectedConfigId.value,
                        autoDeleteDays = currentPrefs.autoDeleteDefaultDays,
                    ),
                ).also { _currentSessionId.value = it }
                dao.insertMessage(
                    MessageEntity(
                        sessionId = sessionId,
                        role = "user",
                        content = "生成整课：${draft.topic}" +
                            "（约 ${draft.minutes} 分钟，${draft.depthLabel}，" +
                            "大纲已确认，共 ${sections.size} 节）",
                        createdAt = now,
                    ),
                )
                deckId = dao.insertDeck(
                    DeckEntity(
                        title = draft.topic,
                        sessionId = sessionId,
                        status = DeckStatus.OUTLINE,
                        outlineJson = deckOutlineJson(sections),
                        pagesJson = "[]",
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
                publishLessonSteering(
                    topic = draft.topic, active = true, sectionIndex = 0,
                    totalSections = sections.size, deckId = deckId,
                )
                val slides = mutableListOf<SlideData>()
                var generatedPages = 0
                var skippedPages = 0
                for ((index, section) in sections.withIndex()) {
                    completedSections = index
                    publishLessonSteering(
                        topic = draft.topic, active = true,
                        sectionIndex = index,
                        totalSections = sections.size, deckId = deckId,
                    )
                    val percent = index * 70 / sections.size
                    BackgroundTasks.updateProgress(
                        app, taskId, percent,
                        "第 ${index + 1}/${sections.size} 节：${section.title}",
                    )
                    // Steering submitted while the previous section
                    // was generating applies from this section on;
                    // a pending skip consumes exactly this section.
                    val (skip, afterSkip) = LessonSteering.consumeSkip(
                        lessonSteeringState, index,
                    )
                    lessonSteeringState = afterSkip
                    if (skip) {
                        skippedPages++
                        slides += SlideData(
                            title = section.title,
                            body = "（已按你的中途引导跳过本节，" +
                                "可在讲义库单页重生成。）",
                            note = "",
                        )
                    } else {
                        streamBatcher.setText(
                            "正在生成第 ${index + 1}/${sections.size} 节：" +
                                section.title + "…",
                        )
                        val prompt = lessonSectionPrompt(
                            draft.topic, index, sections,
                            depthLabel = draft.depthLabel,
                        )
                        lessonSteeringState = LessonSteering.markApplied(
                            lessonSteeringState, index,
                        )
                        publishLessonSteering(
                            topic = draft.topic, active = true,
                            sectionIndex = index,
                            totalSections = sections.size, deckId = deckId,
                        )
                        val raw = slotOneShot(
                            ModelSlot.CONTENT, prompt, 120_000,
                        )
                        val parsedSlide = raw?.let { parseSlideJson(it) }
                        if (parsedSlide != null) generatedPages++
                        slides += parsedSlide ?: SlideData(
                            title = section.title,
                            body = section.goal.ifBlank {
                                "（这一节生成失败，可在讲义库单页重生成。）"
                            },
                            note = "",
                        )
                    }
                    completedSections = slides.size
                    dao.updateDeckPages(
                        deckId, deckPagesJson(slides),
                        DeckStatus.GENERATING, System.currentTimeMillis(),
                    )
                    BackgroundTasks.saveCheckpoint(
                        app, taskId, deckPagesJson(slides),
                        "已完成 ${slides.size}/${sections.size} 节",
                    )
                }
                dao.updateDeckPages(
                    deckId, deckPagesJson(slides),
                    if (generatedPages == 0 && skippedPages == 0) {
                        DeckStatus.FAILED
                    } else {
                        DeckStatus.READY
                    },
                    System.currentTimeMillis(),
                )
                if (generatedPages == 0 && skippedPages == 0) {
                    BackgroundTasks.fail(app, taskId, "整课生成失败")
                    publishLessonSteering(
                        topic = draft.topic, active = false,
                        sectionIndex = completedSections,
                        totalSections = sections.size, deckId = deckId,
                        resumableDeckId = deckId,
                        remainingSections = sections.size,
                    )
                    _notice.value =
                        "整课生成失败：模型没有返回内容，检查配置后重试"
                    return@launch
                }
                // Quiz （出题槽位） + cards/audio （内容槽位）; failures
                // degrade to a deck-only lesson, never lose the deck.
                BackgroundTasks.updateProgress(app, taskId, 78, "生成测验")
                streamBatcher.setText("讲义已完成，正在生成测验…")
                // Steering also shapes quiz/cards/audio; anything
                // submitted after this point becomes a follow-up.
                val finalSteeringBlock = LessonSteering.promptBlock(
                    lessonSteeringState,
                )
                lessonSteeringState = LessonSteering.markApplied(
                    lessonSteeringState, sections.size,
                )
                publishLessonSteering(
                    topic = draft.topic, active = true,
                    sectionIndex = sections.size,
                    totalSections = sections.size, deckId = deckId,
                )
                val quizCount = when (draft.minutes) {
                    in 0..15 -> 3
                    in 16..30 -> 4
                    in 31..45 -> 5
                    else -> 6
                }
                val quizRaw = slotOneShot(
                    ModelSlot.QUIZ,
                    "为整课《${draft.topic}》出 $quizCount 道题，只考下面大纲" +
                        "讲过的内容，题型混合 single/multiple/fill/short，" +
                        "每题一个 plenara-quiz 代码块（type、question、" +
                        "options/answerIndex 或 answerIndices 或 answer/" +
                        "acceptedAnswers 或 referenceAnswer/rubric、" +
                        "explanation、concept）。大纲：" +
                        sections.joinToString("、") { it.title } +
                        if (finalSteeringBlock.isBlank()) "" else
                            "\n" + finalSteeringBlock,
                    120_000,
                )
                val quizBlocks = quizRaw
                    ?.let { extractBlocks(it, "plenara-quiz") }
                    .orEmpty()
                    .filter { BlockParser.parseQuizzes(it).isNotEmpty() }
                BackgroundTasks.updateProgress(app, taskId, 90, "生成闪卡与音频讲解")
                val extraRaw = slotOneShot(
                    ModelSlot.CONTENT,
                    "为整课《${draft.topic}》生成：1) 一个 plenara-cards " +
                        "代码块，8 张闪卡（front/back/concept）；" +
                        "2) 一个 plenara-audio 代码块（title/lines，" +
                        "speaker/text），按大纲顺序口语化串讲，结尾提醒" +
                        "先做测验再用闪卡复习。大纲：" +
                        sections.joinToString("、") { it.title } +
                        if (finalSteeringBlock.isBlank()) "" else
                            "\n" + finalSteeringBlock,
                    120_000,
                )
                val cardsBlock = extraRaw
                    ?.let { extractBlocks(it, "plenara-cards").firstOrNull() }
                    ?.takeIf { BlockParser.parseCards(it).isNotEmpty() }
                val audioBlock = extraRaw
                    ?.let { extractBlocks(it, "plenara-audio").firstOrNull() }
                    ?.takeIf { BlockParser.parseAudio(it) != null }
                val deckJson = JSONObject().apply {
                    put("title", draft.topic)
                    put(
                        "slides",
                        JSONArray().apply {
                            slides.forEach { slide ->
                                put(
                                    JSONObject().apply {
                                        put("title", slide.title)
                                        put("body", slide.body)
                                        put("note", slide.note)
                                        if (slide.script.isNotEmpty()) {
                                            put(
                                                "script",
                                                JSONArray().apply {
                                                    slide.script.forEach { step ->
                                                        put(
                                                            JSONObject().apply {
                                                                put("focus", step.focus)
                                                                put("say", step.say)
                                                            },
                                                        )
                                                    }
                                                },
                                            )
                                        }
                                    },
                                )
                            }
                        },
                    )
                }
                val lessonText = buildString {
                    appendLine(
                        "「${draft.topic}」整课已按确认的大纲生成，" +
                            "讲义已存入讲义库，可逐页重生成/重排。",
                    )
                    appendLine()
                    appendLine("```plenara-deck")
                    appendLine(deckJson.toString())
                    appendLine("```")
                    quizBlocks.forEach { block ->
                        appendLine()
                        appendLine("```plenara-quiz")
                        appendLine(block)
                        appendLine("```")
                    }
                    cardsBlock?.let {
                        appendLine()
                        appendLine("```plenara-cards")
                        appendLine(it)
                        appendLine("```")
                    }
                    audioBlock?.let {
                        appendLine()
                        appendLine("```plenara-audio")
                        appendLine(it)
                        appendLine("```")
                    }
                    appendLine()
                    append(
                        "点讲义卡上的「进入课堂」开始上课：" +
                            "老师聚光讲解、同学讨论、互动答题、小测总结一节课走完；" +
                            "也可以先看讲义，再做测验，最后用闪卡复习。",
                    )
                }
                persistAssistantReply(
                    sessionId,
                    CompletionResult(text = lessonText, model = "整课生成"),
                    currentPrefs,
                    null,
                )
                awardXp(5)
                lessonSteeringState = LessonSteering.finish(
                    lessonSteeringState,
                )
                publishLessonSteering(
                    topic = draft.topic, active = false,
                    sectionIndex = sections.size,
                    totalSections = sections.size, deckId = deckId,
                )
                BackgroundTasks.complete(app, taskId, "整课已生成")
                _notice.value = "整课已生成，讲义已存入讲义库"
            } catch (e: CancellationException) {
                if (deckId != 0L) {
                    // Room calls in a cancelled coroutine throw again;
                    // NonCancellable lets the status actually land.
                    withContext(NonCancellable) {
                        runCatching {
                            dao.setDeckStatus(
                                deckId, DeckStatus.FAILED,
                                System.currentTimeMillis(),
                            )
                        }
                    }
                }
                BackgroundTasks.cancel(app, taskId)
                if (deckId != 0L) {
                    publishLessonSteering(
                        topic = draft.topic, active = false,
                        sectionIndex = completedSections,
                        totalSections = sections.size, deckId = deckId,
                        resumableDeckId = deckId,
                        remainingSections =
                            (sections.size - completedSections)
                                .coerceAtLeast(0),
                    )
                } else {
                    _lessonSteering.value = null
                    lessonSteeringState = LessonSteeringState()
                }
                _notice.value =
                    "整课生成已停止，已生成的页保留在讲义库，可继续生成剩余章节"
                throw e
            } catch (e: Exception) {
                if (deckId != 0L) {
                    runCatching {
                        dao.setDeckStatus(
                            deckId, DeckStatus.FAILED,
                            System.currentTimeMillis(),
                        )
                    }
                }
                BackgroundTasks.fail(app, taskId, e.message ?: "生成失败")
                if (deckId != 0L) {
                    publishLessonSteering(
                        topic = draft.topic, active = false,
                        sectionIndex = completedSections,
                        totalSections = sections.size, deckId = deckId,
                        resumableDeckId = deckId,
                        remainingSections =
                            (sections.size - completedSections)
                                .coerceAtLeast(0),
                    )
                }
                _error.value = "整课生成失败：${e.message ?: "请检查模型配置"}"
            } finally {
                generationStarting = false
                _isStreaming.value = false
                _streamingSpeakerName.value = null
                streamBatcher.reset()
                backgroundJobs.remove(taskId)
            }
        }
        backgroundJobs[taskId] = job
        generationJob = job
    }

    // ---- Classroom mode (v0.13.0) ----

    /**
     * One AI-classmate line for the current slide; null = stay silent
     * (no model, timeout, junk output). Never throws into the stage.
     */
    suspend fun classroomClassmateLine(
        classmate: Classmate,
        deck: DeckData,
        slide: SlideData?,
    ): String? {
        val raw = slotOneShot(
            ModelSlot.CONTENT,
            Classroom.classmatePrompt(
                classmate,
                deck.title.ifBlank { "本节课" },
                slide,
            ),
            timeoutMs = 30_000,
        )
        return Classroom.parseOneLine(raw, maxChars = 90)
    }

    /** Teacher answer to a raised-hand question; null degrades. */
    suspend fun classroomTeacherAnswer(
        teacherName: String,
        deck: DeckData,
        slide: SlideData?,
        question: String,
    ): String? {
        val raw = slotOneShot(
            ModelSlot.CONTENT,
            Classroom.teacherAnswerPrompt(
                teacherName,
                deck.title.ifBlank { "本节课" },
                slide,
                question,
            ),
            timeoutMs = 60_000,
        )
        // Preserve a trailing plenara-actions demonstration block:
        // truncate only the spoken text, re-attach the block for UI.
        val extracted = raw?.let { ClassActionParser.extract(it) }
        val spoken = Classroom.parseOneLine(
            extracted?.cleanText ?: raw,
            maxChars = 420,
        ) ?: return null
        return if (extracted != null && extracted.actions.isNotEmpty()) {
            val block = raw.substring(
                raw.indexOf("```plenara-actions").coerceAtLeast(0),
            )
            spoken + "\n" + block
        } else {
            spoken
        }
    }

    /** Interaction question for a slide; null -> local fallback. */
    suspend fun classroomInteractionQuestion(
        deck: DeckData,
        slide: SlideData?,
    ): String? {
        val raw = slotOneShot(
            ModelSlot.CONTENT,
            Classroom.interactionPrompt(
                deck.title.ifBlank { "本节课" },
                slide,
            ),
            timeoutMs = 30_000,
        )
        return Classroom.parseOneLine(raw, maxChars = 140)
    }

    /** Teacher feedback on an interaction answer; null degrades. */
    suspend fun classroomFeedback(
        question: String,
        answer: String,
        slide: SlideData?,
    ): String? {
        val raw = slotOneShot(
            ModelSlot.CONTENT,
            Classroom.feedbackPrompt(question, answer, slide),
            timeoutMs = 45_000,
        )
        return Classroom.parseOneLine(raw, maxChars = 260)
    }

    /**
     * Classroom quiz items (出题槽位）; empty list degrades to a
     * spoken recap beat instead of blocking the lesson.
     */
    suspend fun classroomQuiz(deck: DeckData): List<QuizData> {
        val raw = slotOneShot(
            ModelSlot.QUIZ,
            Classroom.quizPrompt(deck, count = 3),
            timeoutMs = 90_000,
        ) ?: return emptyList()
        return extractBlocks(raw, "plenara-quiz")
            .flatMap { BlockParser.parseQuizzes(it) }
            .take(4)
    }

    /**
     * Teacher summary + flashcards block; null -> local recap text.
     * The raw text is returned so a plenara-cards block inside it
     * becomes review cards when the record is persisted.
     */
    suspend fun classroomSummary(
        deck: DeckData,
        answers: List<ClassroomAnswer>,
        outcomes: List<ClassroomQuizOutcome>,
    ): String? = slotOneShot(
        ModelSlot.CONTENT,
        Classroom.summaryPrompt(deck, answers, outcomes),
        timeoutMs = 90_000,
    )?.trim()?.takeIf { it.isNotBlank() }

    /**
     * Persists the after-class record into the current session
     * (creating one when the classroom was entered from the deck
     * library), reusing the normal reply pipeline so flashcards in
     * the summary land in the review deck.
     */
    fun saveClassroomRecord(deckTitle: String, recordMarkdown: String) {
        if (recordMarkdown.isBlank()) return
        viewModelScope.launch {
            val currentPrefs = settingsStore.currentPrefs()
            val now = System.currentTimeMillis()
            val sessionId = _currentSessionId.value
                ?: dao.insertSession(
                    SessionEntity(
                        title = ("课堂：" + deckTitle).take(24),
                        createdAt = now,
                        updatedAt = now,
                        mode = _selectedMode.value,
                        depth = _selectedDepth.value,
                        roundtable = false,
                        sourceIdsJson = "[]",
                        webSearch = false,
                        configId = _selectedConfigId.value,
                        autoDeleteDays = currentPrefs.autoDeleteDefaultDays,
                    ),
                ).also { _currentSessionId.value = it }
            persistAssistantReply(
                sessionId,
                CompletionResult(
                    text = recordMarkdown,
                    model = "课堂模式",
                ),
                currentPrefs,
                null,
            )
            awardXp(8)
            _notice.value = "课堂纪要已存入会话"
        }
    }

    // ---- @资料 / @文件夹 ----

    /**
     * Resolves @mentions in [userText] to source ids: exact
     * @资料标题， @文件夹名 (whole folder), or a >=2-char token that
     * matches a title substring. Unknown mentions are ignored.
     */
    private fun mentionedSourceIds(
        userText: String,
        currentPrefs: AppPreferences,
    ): Set<Long> {
        if (!userText.contains('@')) return emptySet()
        val allSources = sources.value
        val ids = mutableSetOf<Long>()
        for (folder in currentPrefs.sourceFolders) {
            if (folder.name.isNotBlank() &&
                userText.contains("@" + folder.name)
            ) {
                allSources.forEach { source ->
                    if (currentPrefs.sourceFolderBySourceId[source.id] ==
                        folder.id
                    ) {
                        ids += source.id
                    }
                }
            }
        }
        for (source in allSources) {
            if (source.title.isNotBlank() &&
                userText.contains("@" + source.title)
            ) {
                ids += source.id
            }
        }
        if (ids.isEmpty()) {
            val tokens = Regex("@([^\\s@，。；;、]+)")
                .findAll(userText)
                .map { it.groupValues[1] }
                .filter { it.length >= 2 }
                .toList()
            for (token in tokens) {
                allSources.firstOrNull {
                    it.title.contains(token, ignoreCase = true)
                }?.let { ids += it.id }
            }
        }
        return ids
    }

    // ---- PBL ----

    private fun savePblProjects(projects: List<PblProject>) {
        updatePrefs {
            it.copy(pblProjectsJson = PblProjects.listToJson(projects))
        }
    }

    /** Creates a project and returns its id (for immediate opening). */
    fun createPblProject(): String {
        val project = PblProjects.create(title = "新项目", goal = "")
        savePblProjects(listOf(project) + pblProjects.value)
        return project.id
    }

    fun deletePblProject(projectId: String) {
        savePblProjects(pblProjects.value.filterNot { it.id == projectId })
        _notice.value = "项目已删除"
    }

    private fun applyPbl(
        projectId: String,
        transition: (PblProject) -> PblTransition,
    ) {
        val project = pblProjects.value.firstOrNull { it.id == projectId }
            ?: return
        val result = transition(project)
        if (result.ok) {
            savePblProjects(
                pblProjects.value.map {
                    if (it.id == projectId) result.project else it
                },
            )
        } else if (result.reason.isNotBlank()) {
            _notice.value = result.reason
        }
    }

    fun pblAdvance(projectId: String) =
        applyPbl(projectId) { PblProjects.advance(it) }

    fun pblRetreat(projectId: String) =
        applyPbl(projectId) { PblProjects.retreat(it) }

    fun pblAddMilestone(projectId: String, title: String, detail: String) =
        applyPbl(projectId) { PblProjects.addMilestone(it, title, detail) }

    fun pblRemoveMilestone(projectId: String, milestoneId: String) =
        applyPbl(projectId) { PblProjects.removeMilestone(it, milestoneId) }

    fun pblMilestoneStatus(
        projectId: String,
        milestoneId: String,
        status: PblMilestoneStatus,
    ) = applyPbl(projectId) {
        PblProjects.setMilestoneStatus(it, milestoneId, status)
    }

    fun pblSaveArtifact(projectId: String, milestoneId: String, text: String) =
        applyPbl(projectId) { PblProjects.setArtifact(it, milestoneId, text) }

    fun pblSaveCode(projectId: String, milestoneId: String, code: String) =
        applyPbl(projectId) { PblProjects.setCode(it, milestoneId, code) }

    fun pblSaveReflection(projectId: String, reflection: String) =
        applyPbl(projectId) { PblProjects.setReflection(it, reflection) }

    fun pblSaveTitleGoal(projectId: String, title: String, goal: String) =
        applyPbl(projectId) { PblProjects.updateTitleGoal(it, title, goal) }

    /** Runs milestone code in the JS sandbox and writes output back. */
    fun pblRunCode(projectId: String, milestoneId: String, code: String) {
        if (_pblRunningMilestoneId.value != null) return
        val project = pblProjects.value.firstOrNull { it.id == projectId }
            ?: return
        val saved = PblProjects.setCode(project, milestoneId, code)
        if (!saved.ok) {
            _notice.value = saved.reason
            return
        }
        savePblProjects(
            pblProjects.value.map {
                if (it.id == projectId) saved.project else it
            },
        )
        _pblRunningMilestoneId.value = milestoneId
        viewModelScope.launch {
            try {
                val result = JsSandbox.run(getApplication<Application>(), code)
                val output = if (result.ok) {
                    result.output.ifBlank { "（无输出）" } +
                        "\n（${result.durationMs}ms）"
                } else {
                    "运行失败：${result.error}" +
                        if (result.output.isNotBlank()) {
                            "\n已产生的输出：\n${result.output}"
                        } else {
                            ""
                        }
                }
                applyPbl(projectId) {
                    PblProjects.setOutput(it, milestoneId, output)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "代码运行失败：${e.message ?: "沙箱不可用"}"
            } finally {
                _pblRunningMilestoneId.value = null
            }
        }
    }

    /** Opens a fresh session to discuss the project with the tutor. */
    fun discussPblProject(project: PblProject) {
        if (_isStreaming.value) {
            _notice.value = "正在生成中，先等回复完成"
            return
        }
        newSession()
        val milestones = if (project.milestones.isEmpty()) {
            "（尚未拆里程碑）"
        } else {
            project.milestones.joinToString("\n") {
                "- [${it.status.label}] ${it.title}" +
                    if (it.detail.isNotBlank()) "：${it.detail}" else ""
            }
        }
        send(
            buildString {
                appendLine("我想推进一个项目式学习（PBL）项目，请陪我讨论。")
                appendLine("项目：${project.title}")
                appendLine("目标：${project.goal.ifBlank { "（还没定，请帮我一起定）" }}")
                appendLine("当前阶段：${project.stage.label}")
                appendLine("里程碑：\n$milestones")
                append(
                    "请先问我一两个关键问题确认方向，再给出下一步建议；" +
                        "如果目标或里程碑还不清晰，帮我拆解成可执行的里程碑，" +
                        "我会填回项目页。",
                )
            },
        )
    }

    // ---- Background tasks ----

    fun cancelBackgroundTask(taskId: String) {
        BackgroundTasks.cancel(getApplication<Application>(), taskId)
        backgroundJobs[taskId]?.cancel()
        if (taskId == "lesson-generate" || taskId == "lesson-outline") {
            _lessonOutline.value = null
        }
    }


    init {
        // v0.12 background tasks: cold-start reconcile (interrupted
        // tasks from a killed process) + observe cancellations coming
        // from the notification / other UI and cancel the real jobs.
        viewModelScope.launch {
            val interrupted = runCatching {
                BackgroundTasks.reconcileOnLaunch(getApplication<Application>())
            }.getOrDefault(emptyList())
            if (interrupted.isNotEmpty()) {
                val titles = interrupted.joinToString("、") { it.title }
                val message = "上次有 ${interrupted.size} 个后台任务被中断" +
                    "（$titles），已生成的讲义页保留在讲义库，可继续或重试"
                _notice.value = listOf(_notice.value.orEmpty(), message)
                    .filter { it.isNotBlank() }
                    .joinToString("；")
                runCatching {
                    BackgroundTasks.clearFinished(getApplication<Application>())
                }
            }
        }
        viewModelScope.launch {
            BackgroundTasks.states.collect { states ->
                states.filter {
                    it.status == BackgroundTaskStatus.CANCELLED
                }.forEach { state ->
                    backgroundJobs[state.taskId]?.cancel()
                }
            }
        }
    }

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /**
         * New-session composer draft storage. The plenara_ prefix is
         * kept across the COGNARA rename so drafts written by older
         * builds still restore.
         */
        private const val COMPOSER_DRAFT_PREFS = "plenara_composer_drafts"
        private const val NEW_SESSION_DRAFT_KEY = "new_session_draft"

        /** Composer draft persist debounce (typing never blocks). */
        private const val DRAFT_PERSIST_DEBOUNCE_MS = 600L

        /** v0.8.0: cap on one tool result fed back to the model. */
        private const val TOOL_RESULT_MAX_CHARS = 12000

        /** v0.7.0: max streaming StateFlow publish rate (~25 fps). */
        private const val STREAM_PUBLISH_INTERVAL_MS = 40L

        /** Audio/video attachment cap for model payloads (10MB). */
        private const val MAX_MEDIA_BYTES = 10L * 1024 * 1024

        /** Image cap for model payloads (8MB). */
        private const val MAX_IMAGE_BYTES = 8L * 1024 * 1024

        /** Max tool calls executed per round; extras get an ignored result. */
        private const val MAX_TOOL_CALLS_PER_ROUND = 8

        /** Auto-continuations after finish_reason=length (loop guard). */
        private const val MAX_LENGTH_CONTINUATIONS = 1

        /** Transcript chars per summary segment (see maybeSummarize). */
        private const val SUMMARY_SEGMENT_CHARS = 16000

        /** Fenced plenara-* block, label in group 1. */
        private val PLENARA_BLOCK_REGEX = Regex(
            "```(plenara-[a-z-]+)[^\\n]*\\n.*?```",
            setOf(RegexOption.DOT_MATCHES_ALL),
        )

        /** Streaming placeholder while DeepSeek web search runs. */
        private const val SEARCH_PLACEHOLDER = "正在联网搜索…"

        /** HTTP codes that trigger key-pool failover. */
        private val KEY_FAILOVER_CODES = setOf(401, 402, 429)

        private const val DEFAULT_SUMMARY_PROMPT =
            "请把以下学习对话总结成一份简洁但信息完整的中文摘要：" +
                "保留学习目标、已讲清的概念与结论、学习者的误解与薄弱点、" +
                "已做的题与结果、未解决的问题和下一步计划。" +
                "不要编造对话中没有的内容，也不要输出摘要以外的话。"
    }
}


/**
 * Throws unless [root] looks like a real export payload.
 * v0.19: exports carry app=COGNARA; imports accept BOTH
 * COGNARA and legacy PLENARA so old backups still restore.
 * (Function name kept: existing callers/tests reference it.)
 */
internal fun validatePlenaraExport(root: JSONObject) {
    require(root.optString("app") in setOf("COGNARA", "PLENARA")) {
        "这不是 COGNARA/PLENARA 的导出文件，已取消导入"
    }
    require(root.has("sessions") && root.has("messages")) {
        "导出文件不完整，已取消导入"
    }
}
