package com.plenara.app

import android.app.Application
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.plenara.app.agent.BlockParser
import com.plenara.app.agent.DeepSeek
import com.plenara.app.agent.Fsrs
import com.plenara.app.agent.Growth
import com.plenara.app.agent.GrowthStats
import com.plenara.app.agent.JsSandbox
import com.plenara.app.agent.LearningTools
import com.plenara.app.agent.MemoryParser
import com.plenara.app.agent.QuizData
import com.plenara.app.agent.SourceRetrieval
import com.plenara.app.agent.CustomTools
import com.plenara.app.agent.FileIngest
import com.plenara.app.agent.ReminderScheduler
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.ConceptEvidenceEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.GoalEntity
import com.plenara.app.data.GoalTaskEntity
import com.plenara.app.data.GrowthEntity
import com.plenara.app.data.KeystoreCrypto
import com.plenara.app.data.LongMemoryEntity
import com.plenara.app.data.ReminderEntity
import com.plenara.app.data.SourceEmbeddingEntity
import com.plenara.app.data.MessageEntity
import com.plenara.app.data.PlanStateEntity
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
import com.plenara.app.net.WebFetcher
import com.plenara.app.net.SearchClient
import java.io.File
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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

class PlenaraViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = PlenaraDatabase.get(application).dao()
    private val settingsStore = SettingsStore(application)
    private val chatClient = ChatClient()
    private val searchClient = SearchClient()

    // v0.10.1 zero-latency: optimistic prefs overlay. A tap updates
    // the UI in the same frame; DataStore writes are coalesced
    // (sliders fire dozens of transforms per drag) and flushed in
    // order shortly after. The overlay clears once the stored value
    // catches up, or after a short timeout so direct store writes
    // (saveConfig etc.) are never masked for long.
    private val optimisticPrefs = MutableStateFlow<AppPreferences?>(null)
    private val pendingPrefTransforms =
        mutableListOf<(AppPreferences) -> AppPreferences>()
    private var prefFlushJob: Job? = null

    val prefs: StateFlow<AppPreferences> = combine(
        settingsStore.prefs, optimisticPrefs,
    ) { stored, optimistic -> optimistic ?: stored }.stateIn(
        viewModelScope, SharingStarted.Eagerly, AppPreferences(),
    )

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

    val quizAttempts: StateFlow<Map<Long, QuizAttemptEntity>> = dao.observeQuizAttempts()
        .map { list -> list.associateBy { it.messageId } }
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

    init {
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
                val due = flashcards.value.count { it.nextReviewAt <= now } +
                    concepts.value.count { it.nextReviewAt in 1..now }
                val streak = growth.value.streakDays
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

    /** Configs whose provider rejected native tools this process run. */
    private val toolFallbackConfigs = mutableSetOf<String>()

    private var generationJob: Job? = null
    @Volatile private var stopRequested = false

    fun dismissError() { _error.value = null }
    fun dismissNotice() { _notice.value = null }

    // ---------- Sessions ----------

    fun newSession() {
        if (_isStreaming.value) return
        _currentSessionId.value = null
        _error.value = null
    }

    fun openSession(sessionId: Long) {
        if (_isStreaming.value) return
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
        viewModelScope.launch {
            dao.deleteSession(sessionId)
            if (_currentSessionId.value == sessionId) _currentSessionId.value = null
            _notice.value = "会话已删除"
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
        if (_isStreaming.value) return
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
            _isStreaming.value
        ) {
            return
        }
        generationJob = viewModelScope.launch {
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
            awardXp(2)

            runGeneration(sessionId, config, currentPrefs, trimmed, imagePath)
        }
    }

    fun stopGeneration() {
        stopRequested = true
        _askRequest.value?.deferred?.complete("（学习者停止了生成）")
        _askRequest.value = null
        streamBatcher.flushNow()
        chatClient.cancelCurrent()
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
        if (_isStreaming.value) return
        val sessionId = _currentSessionId.value ?: return
        generationJob = viewModelScope.launch {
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
        }
    }

    fun editAndResend(message: MessageEntity, newText: String) {
        if (_isStreaming.value || newText.isBlank()) return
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
                _selectedMode.value in DeepSeek.ESCALATE_MODES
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
    ): String {
        if (DeepSeek.isDeepSeek(config.baseUrl) &&
            (forcePro || currentPrefs.smartRouting)
        ) {
            val escalate = forcePro ||
                _selectedMode.value in DeepSeek.ESCALATE_MODES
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
    ): String = if (forcePro) {
        DeepSeek.THINKING_MAX
    } else if (currentPrefs.smartRouting &&
        _selectedMode.value in DeepSeek.ESCALATE_MODES &&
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
    ): ModelParams {
        val isDeepSeek = DeepSeek.isDeepSeek(config.baseUrl)
        val rule = matchThinkingRule(config.thinkingRules, model)
        val rawLevel = when {
            thinkingOff -> DeepSeek.THINKING_OFF
            rule != null -> rule.level
            isDeepSeek -> routedThinkingLevel(currentPrefs, forcePro)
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
        _isStreaming.value = true
        streamBatcher.reset()
        _streamingSpeakerName.value = null
        _streamingToolNames.value = emptyList()
        _toolTimeline.value = emptyList()
        var currentSpeaker: TutorProfile? = null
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
            val sourcesContext = if (config.context.sendSources) {
                buildSourcesContext(currentPrefs, userText)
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
                val roster = currentPrefs.tutors.filter { it.enabled }
                    .ifEmpty { currentPrefs.tutors.take(2) }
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
        if (!lastUser.imagePath.isNullOrBlank() && !config.visionEnabled) {
            insertSystemNotice(
                sessionId,
                "当前配置未启用识图，本轮图片未发送给模型。" +
                    "可在「我的 → 模型配置」中开启识图。",
            )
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

    private suspend fun buildSourcesContext(
        currentPrefs: AppPreferences,
        userText: String,
    ): String {
        val selected = sources.value.filter { it.id in _selectedSourceIds.value }
        if (selected.isEmpty()) return ""
        // v0.10.0: hybrid keyword + embedding retrieval when configured.
        val vector = queryVector(currentPrefs, userText)
        val embeddings = if (vector != null) {
            runCatching {
                dao.embeddingsForSources(selected.map { it.id })
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        return withContext(Dispatchers.Default) {
            val excerpts = SourceRetrieval.retrieveHybrid(
                selected, userText, embeddings, vector,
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
                currentPrefs.searchEndpoint, key, userText,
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

    /** Messages not yet folded into the session summary. */
    private fun historyAfterSummary(
        session: SessionEntity?,
        history: List<MessageEntity>,
    ): List<MessageEntity> =
        if (!session?.summary.isNullOrBlank()) {
            history.filter { it.id > session.summaryUpToMessageId }
        } else {
            history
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
            var total = result.sumOf { estimateTokens(it.content) }
            while (result.size > 1 && total > ctx.tokenBudget) {
                total -= estimateTokens(result.first().content)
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
        for (msg in visible) {
            var content = msg.content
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
            turns += ChatTurn(
                role = msg.role,
                content = content,
                imageBase64 = if (config.visionEnabled) {
                    imageBase64(msg.imagePath)
                } else {
                    null
                },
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
            val body = MemoryParser.stripForDisplay(msg.content) +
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
        turns += ChatTurn(
            role = "user",
            content = prompt,
            imageBase64 = if (config.visionEnabled) {
                imageBase64(imagePath)
            } else {
                null
            },
            audioBase64 = audioBase64,
            audioFormat = audioFormat,
            videoBase64 = videoBase64,
            videoMime = videoMime,
        )
        return turns
    }

    private fun imageBase64(imagePath: String?): String? =
        imagePath?.takeIf { it.isNotBlank() }
            ?.let { fileBase64(it, 8 * 1024 * 1024) }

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
                        forcePro, toolMode, state,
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
                                forcePro, false, retryState,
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
     * (cards / tasks / memory) works exactly like block mode.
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
        for (round in 0 until maxRounds) {
            val lastRound = round == maxRounds - 1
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
                        customToolSchemas = customToolSchemas(currentPrefs),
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
                        customToolSchemas = customToolSchemas(currentPrefs),
                    )
                } else {
                    // Final round: tools withdrawn so the model must
                    // produce the answer instead of calling forever.
                    null
                },
            )
            if (round == 0) {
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
            if (result.toolCalls.isEmpty()) break
            state.anyReceived = true
            allCalls += result.toolCalls
            _streamingToolNames.value =
                allCalls.map { LearningTools.label(it.name) }
            // Execute: read tools (and fetch/search) in parallel,
            // write tools + JS sequentially, preserving call order
            // for the tool-result turns.
            val outcomes = executeToolCalls(
                result.toolCalls, config, currentPrefs,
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
     * Executes one round of tool calls: read tools (local state, web
     * search/fetch) run in parallel; write tools and JS run
     * sequentially. Order of outcomes matches call order. Every
     * failure becomes a tool result, never a crash; cancellation
     * propagates so the stop button kills the loop.
     */
    private suspend fun executeToolCalls(
        calls: List<ToolCallData>,
        config: ProviderProfile,
        currentPrefs: AppPreferences,
    ): List<ToolOutcome> = coroutineScope {
        val deferred = calls.map { call ->
            if (LearningTools.isReadTool(call.name)) {
                async { executeOneTool(call, config, currentPrefs) }
            } else {
                null
            }
        }
        calls.mapIndexed { index, call ->
            deferred[index]?.await()
                ?: executeOneTool(call, config, currentPrefs)
        }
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
                "web_search" -> toolWebSearch(call, currentPrefs)
                "fetch_url" -> toolFetchUrl(call, currentPrefs)
                "run_js" -> toolRunJs(call, currentPrefs)
                "save_note" -> toolSaveNote(call)
                "create_task" -> toolCreateTask(call)
                "update_goal" -> toolUpdateGoal(call)
                "schedule_review" -> toolScheduleReview(call)
                "add_wrong_answer" -> toolAddWrongAnswer(call)
                "update_concept" -> toolUpdateConcept(call)
                "set_reminder" -> toolSetReminder(call)
                "ask_user" -> toolAskUser(call)
                "delegate" -> toolDelegate(call, config, currentPrefs)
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
        return ToolOutcome(
            resultText = resultText.take(TOOL_RESULT_MAX_CHARS),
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
                    goals.value.filter { !it.archived }.take(10)
                        .forEach { g ->
                            put(
                                JSONObject().apply {
                                    put("title", g.title)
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
        val now = System.currentTimeMillis()
        val existing = dao.conceptByName(concept)
        dao.upsertConcept(
            (existing ?: ConceptEntity(name = concept, mastery = mastery)).copy(
                mastery = mastery,
                misconception = args.optString("misconception").trim()
                    .ifEmpty { existing?.misconception },
                lastReviewedAt = now,
                updatedAt = now,
            ),
        )
        dao.insertEvidence(
            ConceptEvidenceEntity(
                concept = concept,
                evidence = evidence,
                confidence = confidence,
                masteryAfter = mastery,
                createdAt = now,
            ),
        )
        return "概念「$concept」掌握度已更新为 " +
            "${(mastery * 100).toInt()}%，证据已记录。"
    }

    private suspend fun toolSetReminder(call: ToolCallData): String {
        val args = toolArgs(call)
        val title = args.optString("title").trim()
        val minutes = args.optInt("minutesFromNow", 0)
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
        val name = "plenara-闪卡-${Growth.todayKey()}.csv"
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
        val model = primaryModel(config, currentPrefs, forcePro = false)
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
                                "你是 PLENARA 的子代理，只完成分配的子任务。" +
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
                            )
                            val result = chatClient.streamCompletion(
                                settings = settings,
                                turns = turns,
                                params = params,
                                options = requestOptions(config),
                            ) { }
                            finalText = result.text
                            if (result.toolCalls.isEmpty()) break
                            val outcomes = executeToolCalls(
                                result.toolCalls, config, currentPrefs,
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
                ),
            ),
            params = buildParams(
                config, prefs.value, model, forcePro = false,
                toolsJson = null, thinkingOff = true, streaming = false,
            ),
            options = requestOptions(config),
        ) { }
        return result.text.trim()
    }

    /** Save a generated file/image into the source library (file card). */
    fun saveGeneratedToSources(name: String, path: String) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { File(path).readText() }.getOrNull()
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
        val markers = listOf(
            "计算", "证明", "推导", "代码", "算法", "为什么", "原理",
            "解方程", "积分", "概率", "复杂度",
        )
        return markers.any { userText.contains(it) }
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
        val model = primaryModel(config, currentPrefs, forcePro = false)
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
            "plenara-quiz" to { BlockParser.parseQuiz(it) != null },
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
                "$who：${MemoryParser.stripForDisplay(msg.content)}"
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
        if (_isStreaming.value || _summarizing.value) return
        viewModelScope.launch {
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
        val existing = if (fromScratch) "" else session.summary.orEmpty()
        val transcript = chunk
            .filter { it.speakerName != "系统" }
            .joinToString("\n\n") { msg ->
                val who = when {
                    msg.role == "user" -> "学习者"
                    msg.speakerName != null -> msg.speakerName
                    else -> "导师"
                }
                "$who：${MemoryParser.stripForDisplay(msg.content)}"
            }
        val cappedTranscript = if (transcript.length > 24000) {
            transcript.take(12000) + "\n\n……（中间部分省略）……\n\n" +
                transcript.takeLast(12000)
        } else {
            transcript
        }
        val instruction = config.summary.summaryPrompt.trim()
            .ifBlank { DEFAULT_SUMMARY_PROMPT }
        val prompt = buildString {
            append(instruction)
            if (existing.isNotBlank()) {
                append("\n\n## 已有总结（合并更新，不要丢失重要信息）\n")
                append(existing)
            }
            append("\n\n## 对话记录\n")
            append(cappedTranscript)
        }
        _summarizing.value = true
        try {
            val params = buildParams(
                summaryConfig, currentPrefs, model,
                forcePro = false, toolsJson = null,
                thinkingOff = true, streaming = false,
            )
            val result = chatClient.streamCompletion(
                settings = ProviderSettings(
                    baseUrl = normalizeBaseUrl(summaryConfig.baseUrl),
                    model = model,
                    apiKey = key.plain,
                ),
                turns = listOf(ChatTurn("user", prompt)),
                params = params,
                options = requestOptions(summaryConfig),
                onReasoning = {},
            ) { }
            recordKeyStats(summaryConfig.id, key.entryId, "成功")
            val summary = result.text.trim()
            if (summary.isBlank()) {
                insertSystemNotice(
                    session.id,
                    "总结生成了空内容，本轮继续使用完整上下文。",
                )
                return@withContext false
            }
            dao.updateSessionSummary(session.id, summary, chunk.last().id)
            if (prefs.value.autoLongMemory && summary.isNotBlank()) {
                val nowMs = System.currentTimeMillis()
                runCatching {
                    dao.insertLongMemory(
                        LongMemoryEntity(
                            text = summary.take(400),
                            kind = "结论",
                            createdAt = nowMs,
                            updatedAt = nowMs,
                        ),
                    )
                }
            }
            if (notify) _notice.value = "对话总结已更新"
            return@withContext true
        } catch (e: ChatException) {
            recordKeyStats(
                summaryConfig.id, key.entryId,
                if (e.httpCode > 0) "HTTP ${e.httpCode}" else "失败",
            )
            insertSystemNotice(
                session.id,
                "自动总结失败（${e.message}），本轮继续使用完整上下文。",
            )
            return@withContext false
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

    fun recordQuiz(messageId: Long, selected: Int, correct: Boolean, concept: String?) {
        viewModelScope.launch {
            applyQuizResult(messageId, selected, correct, concept)
        }
    }

    /** Full quiz answer: attempt + wrong-book collection + XP + mastery. */
    fun recordQuizAnswer(messageId: Long, quiz: QuizData, selected: Int) {
        viewModelScope.launch {
            val correct = selected == quiz.answerIndex
            applyQuizResult(messageId, selected, correct, quiz.concept)
            if (!correct) {
                val now = System.currentTimeMillis()
                val existing = dao.openWrongByQuestion(quiz.question)
                if (existing != null) {
                    dao.updateWrongAnswer(
                        existing.copy(
                            selectedIndex = selected,
                            redoCount = existing.redoCount + 1,
                            createdAt = now,
                        ),
                    )
                } else {
                    dao.insertWrongAnswer(
                        WrongAnswerEntity(
                            question = quiz.question,
                            optionsJson = JSONArray(quiz.options).toString(),
                            selectedIndex = selected,
                            answerIndex = quiz.answerIndex,
                            explanation = quiz.explanation,
                            concept = quiz.concept,
                            createdAt = now,
                        ),
                    )
                }
                _notice.value = "已收入错题本"
            }
        }
    }

    private suspend fun applyQuizResult(
        messageId: Long,
        selected: Int,
        correct: Boolean,
        concept: String?,
    ) {
        val now = System.currentTimeMillis()
        dao.upsertQuizAttempt(QuizAttemptEntity(messageId, selected, correct, now))
        if (correct) {
            awardXp(10) { it.copy(totalQuizCorrect = it.totalQuizCorrect + 1) }
        } else {
            awardXp(2)
        }
        if (!concept.isNullOrBlank() && prefs.value.memoryEnabled) {
            val existing = dao.conceptByName(concept)
            val base = existing?.mastery ?: 0.3
            dao.upsertConcept(
                ConceptEntity(
                    name = concept,
                    mastery = (base + if (correct) 0.15 else -0.12).coerceIn(0.0, 1.0),
                    misconception = existing?.misconception,
                    lastReviewedAt = now,
                    nextReviewAt = now + (if (correct) 3 else 1) * DAY_MS,
                    updatedAt = now,
                    relationsJson = existing?.relationsJson ?: "[]",
                ),
            )
        }
    }

    fun redoWrongAnswer(item: WrongAnswerEntity, selected: Int) {
        viewModelScope.launch {
            val correct = selected == item.answerIndex
            dao.updateWrongAnswer(
                item.copy(
                    selectedIndex = selected,
                    redoCount = item.redoCount + 1,
                    mastered = if (correct) true else item.mastered,
                ),
            )
            if (correct) {
                awardXp(8) { it.copy(totalQuizCorrect = it.totalQuizCorrect + 1) }
                _notice.value = "答对了，这道错题已掌握"
            } else {
                _notice.value = "还是不对，已更新错题记录"
            }
        }
    }

    fun markWrongMastered(item: WrongAnswerEntity) {
        viewModelScope.launch {
            dao.updateWrongAnswer(item.copy(mastered = true))
            _notice.value = "已标记掌握"
        }
    }

    fun deleteWrongAnswer(item: WrongAnswerEntity) {
        viewModelScope.launch { dao.deleteWrongAnswer(item.id) }
    }

    fun togglePlanStep(messageId: Long, index: Int, checked: Boolean) {
        viewModelScope.launch {
            val current = planStates.value[messageId].orEmpty().toMutableSet()
            if (checked) current += index else current -= index
            dao.upsertPlanState(
                PlanStateEntity(messageId, JSONArray(current.sorted()).toString()),
            )
            if (checked) awardXp(3)
        }
    }

    /** grade: 0 忘了 / 1 模糊 / 2 记得 / 3 熟练 (FSRS-style scheduling). */
    fun gradeCard(card: FlashcardEntity, grade: Int) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            dao.updateCard(Fsrs.schedule(card, grade, now))
            awardXp(if (grade >= 3) 5 else 3) {
                it.copy(totalReviews = it.totalReviews + 1)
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
        viewModelScope.launch { dao.deleteCard(card.id) }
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
                ),
            )
        }
    }

    fun reviewConcept(concept: ConceptEntity, remembered: Boolean) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            dao.upsertConcept(
                concept.copy(
                    mastery = (concept.mastery + if (remembered) 0.12 else -0.15)
                        .coerceIn(0.0, 1.0),
                    lastReviewedAt = now,
                    nextReviewAt = now + (if (remembered) 4 else 1) * DAY_MS,
                    updatedAt = now,
                ),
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
                _error.value = "资料内容是空的"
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
            val markdown = currentSessionMarkdown()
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
            dao.deleteSource(source.id)
            runCatching { dao.deleteEmbeddingsForSource(source.id) }
            _selectedSourceIds.value = _selectedSourceIds.value - source.id
            _notice.value = "资料已删除"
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
    private suspend fun awardXp(
        amount: Int,
        counters: (GrowthEntity) -> GrowthEntity = { it },
    ) {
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
        optimisticPrefs.value = transform(prefs.value)
        synchronized(pendingPrefTransforms) {
            pendingPrefTransforms += transform
        }
        prefFlushJob?.cancel()
        prefFlushJob = viewModelScope.launch {
            delay(180)
            val batch = synchronized(pendingPrefTransforms) {
                val copy = pendingPrefTransforms.toList()
                pendingPrefTransforms.clear()
                copy
            }
            if (batch.isNotEmpty()) {
                settingsStore.update { current ->
                    batch.fold(current) { acc, t -> t(acc) }
                }
            }
            // Give the stored flow a moment to catch up, then drop
            // the overlay (unless a newer tap replaced it meanwhile).
            val applied = optimisticPrefs.value
            delay(600)
            if (optimisticPrefs.value == applied) {
                optimisticPrefs.value = null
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

    fun testConnection(profile: ProviderProfile, apiKey: String) {
        viewModelScope.launch {
            _connectionState.value = "正在测试连接…"
            _connectionState.value = try {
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
        }
    }

    fun fetchModels(profile: ProviderProfile, apiKey: String) {
        viewModelScope.launch {
            _connectionState.value = "正在拉取模型列表…"
            try {
                val models = chatClient.fetchModels(
                    profileSettings(profile, apiKey),
                    requestOptions(profile),
                )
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
            append("# ").append(session?.title ?: "PLENARA 学习会话").append("\n\n")
            for (msg in msgs) {
                val who = when {
                    msg.role == "user" -> "我"
                    msg.speakerName != null -> msg.speakerName
                    else -> "PLENARA"
                }
                append("## ").append(who).append("\n\n")
                append(MemoryParser.stripForDisplay(msg.content)).append("\n\n")
            }
        }
    }

    // ---------- Export / import / clear ----------

    fun exportJson(onResult: (String) -> Unit) {
        viewModelScope.launch {
            // v0.7.0: full-database JSON assembly + pretty-printing off
            // main; onResult (file write) still runs on main as before.
            val exported = withContext(Dispatchers.Default) {
                JSONObject().apply {
                put("app", "PLENARA")
                put("version", 5)
                put("exportedAt", System.currentTimeMillis())
                put("sessions", JSONArray().apply {
                    dao.allSessionsOnce().forEach { s ->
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
                        })
                    }
                })
                put("messages", JSONArray().apply {
                    dao.allMessagesOnce().forEach { m ->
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
                        })
                    }
                })
                put("flashcards", JSONArray().apply {
                    dao.allCardsOnce().forEach { c ->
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
                    dao.allSourcesOnce().forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.id); put("title", s.title)
                            put("content", s.content)
                            put("createdAt", s.createdAt); put("updatedAt", s.updatedAt)
                            put("origin", s.origin)
                        })
                    }
                })
                put("wrongAnswers", JSONArray().apply {
                    dao.allWrongOnce().forEach { w ->
                        put(JSONObject().apply {
                            put("id", w.id); put("question", w.question)
                            put("optionsJson", w.optionsJson)
                            put("selectedIndex", w.selectedIndex)
                            put("answerIndex", w.answerIndex)
                            put("explanation", w.explanation)
                            put("concept", w.concept ?: JSONObject.NULL)
                            put("createdAt", w.createdAt)
                            put("mastered", w.mastered); put("redoCount", w.redoCount)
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
                // Preferences without any API keys.
                val safePrefs = prefs.value.copy(
                    profiles = prefs.value.profiles.map { profile ->
                        profile.copy(
                            encryptedKey = "",
                            keyPool = profile.keyPool.map { entry ->
                                entry.copy(encryptedKey = "")
                            },
                            // Header values can carry credentials.
                            customHeaders = profile.customHeaders.map { header ->
                                header.copy(value = "")
                            },
                        )
                    },
                    searchEncryptedKey = "",
                )
                    put("prefs", JSONObject(safePrefs.toJson()))
                }.toString(2)
            }
            onResult(exported)
        }
    }

    fun importJson(json: String) {
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val root = JSONObject(json)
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
                runCatching { dao.deleteAllEmbeddings() }
                runCatching { dao.deleteAllLongMemory() }
                runCatching { dao.deleteAllEvidence() }
                runCatching { dao.deleteAllReminders() }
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
                                attachmentPath = o.optString("attachmentPath")
                                    .takeIf { it.isNotBlank() && it != "null" },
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
                                mastery = o.optDouble("mastery", 0.0),
                                misconception = o.optString("misconception")
                                    .takeIf { it.isNotBlank() && it != "null" },
                                lastReviewedAt = o.optLong("lastReviewedAt"),
                                nextReviewAt = o.optLong("nextReviewAt"),
                                updatedAt = o.optLong("updatedAt"),
                                relationsJson = o.optString("relationsJson", "[]"),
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
                                intervalDays = o.optDouble("intervalDays", 1.0),
                                ease = o.optDouble("ease", 2.5),
                                repetitions = o.optInt("repetitions"),
                                lapses = o.optInt("lapses"),
                                lastReviewedAt = o.optLong("lastReviewedAt"),
                                stability = o.optDouble("stability", 0.0),
                                difficulty = o.optDouble("difficulty", 5.0),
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
                            xp = o.optInt("xp"),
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
                root.optJSONObject("prefs")?.let { prefsJson ->
                    val imported = appPreferencesFromJson(prefsJson.toString())
                    // Keep existing profiles/keys; import the rest.
                    settingsStore.update { current ->
                        imported.copy(
                            profiles = current.profiles,
                            activeProfileId = current.activeProfileId,
                            searchEncryptedKey = current.searchEncryptedKey,
                        )
                    }
                }
                _currentSessionId.value = null
                _notice.value = "导入完成"
            } catch (e: Exception) {
                _error.value = "导入失败：文件格式不正确（${e.message ?: e.javaClass.simpleName}）"
            }
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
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
            settingsStore.resetAll()
            _currentSessionId.value = null
            _selectedSourceIds.value = emptySet()
            _notice.value = "全部数据已清空"
        }
    }

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** v0.8.0: cap on one tool result fed back to the model. */
        private const val TOOL_RESULT_MAX_CHARS = 12000

        /** v0.7.0: max streaming StateFlow publish rate (~25 fps). */
        private const val STREAM_PUBLISH_INTERVAL_MS = 40L

        /** Audio/video attachment cap for model payloads (10MB). */
        private const val MAX_MEDIA_BYTES = 10L * 1024 * 1024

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
