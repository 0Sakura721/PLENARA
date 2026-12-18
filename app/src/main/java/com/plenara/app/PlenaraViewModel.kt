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
import com.plenara.app.agent.LearningTools
import com.plenara.app.agent.MemoryParser
import com.plenara.app.agent.QuizData
import com.plenara.app.agent.SourceRetrieval
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.GoalEntity
import com.plenara.app.data.GoalTaskEntity
import com.plenara.app.data.GrowthEntity
import com.plenara.app.data.KeystoreCrypto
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
import com.plenara.app.net.CompletionResult
import com.plenara.app.net.ModelParams
import com.plenara.app.net.RequestOptions
import com.plenara.app.net.ToolCallData
import com.plenara.app.net.UsageInfo
import com.plenara.app.net.SearchClient
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
class PlenaraViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = PlenaraDatabase.get(application).dao()
    private val settingsStore = SettingsStore(application)
    private val chatClient = ChatClient()
    private val searchClient = SearchClient()

    val prefs: StateFlow<AppPreferences> = settingsStore.prefs.stateIn(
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
        // v0.7.0: chunking + retrieval scoring over full source texts off main.
        return withContext(Dispatchers.Default) {
            val excerpts = SourceRetrieval.retrieve(selected, userText)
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
     * One model+key attempt. With tools on, loops up to 3 rounds:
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
        val maxRounds = if (toolsEnabled) 3 else 1
        for (round in 0 until maxRounds) {
            val params = buildParams(
                config, currentPrefs, model, forcePro,
                toolsJson = if (toolsEnabled) {
                    LearningTools.toolsJson()
                } else {
                    null
                },
            )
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
                // Error/stop: publish the complete tail immediately.
                streamBatcher.flushNow()
                throw e
            }
            // Round finished (final answer or tool calls next): publish the
            // complete text before tool chips / persistence proceed.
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
            val roundBlocks = result.toolCalls.map { LearningTools.blockFor(it) }
            blocks += roundBlocks.filterNotNull()
            if (round == maxRounds - 1) break
            currentTurns = currentTurns + ChatTurn(
                role = "assistant",
                content = result.text,
                toolCallsJson = rawToolCallsJson(result.toolCalls),
                reasoningContent = result.reasoning,
            ) + result.toolCalls.mapIndexed { index, call ->
                ChatTurn(
                    role = "tool",
                    content = LearningTools.resultText(
                        call, roundBlocks[index] != null,
                    ),
                    toolCallId = call.id,
                )
            }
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
        )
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
                toolCallsJson = result.toolCalls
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
            dao.insertSource(
                SourceEntity(
                    title = title.trim().ifBlank { "未命名资料" }.take(80),
                    content = trimmedContent.take(200_000),
                    createdAt = now,
                    updatedAt = now,
                    origin = origin,
                ),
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
        viewModelScope.launch { settingsStore.update(transform) }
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
            settingsStore.resetAll()
            _currentSessionId.value = null
            _selectedSourceIds.value = emptySet()
            _notice.value = "全部数据已清空"
        }
    }

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000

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
