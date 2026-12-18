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
import com.plenara.app.data.toJson
import com.plenara.app.net.BalanceInfo
import com.plenara.app.net.ChatClient
import com.plenara.app.net.ChatException
import com.plenara.app.net.ChatTurn
import com.plenara.app.net.CompletionResult
import com.plenara.app.net.ModelParams
import com.plenara.app.net.SearchClient
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
                model = profile.model,
                apiKey = profile.encryptedKey
                    .takeIf { it.isNotBlank() }
                    ?.let { KeystoreCrypto.decrypt(it) } ?: "",
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ProviderSettings(apiKey = ""))

    val sessions: StateFlow<List<SessionEntity>> = dao.observeSessions().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )
    val concepts: StateFlow<List<ConceptEntity>> = dao.observeConcepts().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )
    val flashcards: StateFlow<List<FlashcardEntity>> = dao.observeFlashcards().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )
    val messageTimestamps: StateFlow<List<Long>> = dao.observeMessageTimestamps().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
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
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )
    val growth: StateFlow<GrowthEntity> = dao.observeGrowth()
        .map { it ?: GrowthEntity() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, GrowthEntity())

    /** v5: per-reply token usage for 今日 / 我的 stats. */
    val usageRows: StateFlow<List<UsageRow>> = dao.observeUsageRows().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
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
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val quizAttempts: StateFlow<Map<Long, QuizAttemptEntity>> = dao.observeQuizAttempts()
        .map { list -> list.associateBy { it.messageId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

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

    fun send(text: String, imagePath: String? = null) {
        val trimmed = text.trim()
        if ((trimmed.isEmpty() && imagePath == null) || _isStreaming.value) return
        generationJob = viewModelScope.launch {
            val currentPrefs = settingsStore.currentPrefs()
            val active = settings.value
            if (!active.isConfigured) {
                _error.value = "还没有配置模型。去「我的」里添加服务商档案并填入 API Key。"
                return@launch
            }
            _error.value = null
            val now = System.currentTimeMillis()
            val sessionId = _currentSessionId.value ?: dao.insertSession(
                SessionEntity(
                    title = trimmed.lineSequence().firstOrNull()?.take(24)
                        ?.ifBlank { "图片学习" } ?: "图片学习",
                    createdAt = now,
                    updatedAt = now,
                    mode = _selectedMode.value,
                    depth = _selectedDepth.value,
                    roundtable = _selectedRoundtable.value,
                    sourceIdsJson = JSONArray(_selectedSourceIds.value.sorted()).toString(),
                    webSearch = _webSearchOn.value,
                ),
            ).also { _currentSessionId.value = it }

            dao.insertMessage(
                MessageEntity(
                    sessionId = sessionId,
                    role = "user",
                    content = trimmed,
                    createdAt = now,
                    imagePath = imagePath,
                ),
            )
            dao.touchSession(sessionId, now)
            awardXp(2)

            runGeneration(sessionId, active, currentPrefs, trimmed, imagePath)
        }
    }

    fun stopGeneration() {
        stopRequested = true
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
            val active = settings.value
            if (!active.isConfigured) {
                _error.value = "还没有配置模型。去「我的」里添加服务商档案并填入 API Key。"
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
            val currentPrefs = settingsStore.currentPrefs()
            runGeneration(
                sessionId, active, currentPrefs,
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
            send(newText, message.imagePath)
        }
    }

    /**
     * One generation round: solo reply, or a roundtable sequence of tutor
     * replies. Grounding (sources / web search) is resolved once per round.
     */
    private suspend fun runGeneration(
        sessionId: Long,
        active: ProviderSettings,
        currentPrefs: AppPreferences,
        userText: String,
        imagePath: String?,
        onlySpeakerId: String? = null,
        forcePro: Boolean = false,
    ) {
        stopRequested = false
        _isStreaming.value = true
        _streamingText.value = ""
        _streamingReasoning.value = ""
        _streamingSpeakerName.value = null
        var currentSpeaker: TutorProfile? = null
        try {
            val sourcesContext = buildSourcesContext(currentPrefs, userText)
            val webContext = buildWebContext(sessionId, currentPrefs, userText)

            if (!_selectedRoundtable.value) {
                val history = dao.messagesOnce(sessionId)
                val turns = buildSoloTurns(
                    currentPrefs, history, sourcesContext, webContext,
                    DeepSeek.isDeepSeek(active.baseUrl),
                )
                val reply = streamOne(active, currentPrefs, turns, null, forcePro)
                persistAssistantReply(sessionId, reply, currentPrefs, null)
            } else {
                val roster = currentPrefs.tutors.filter { it.enabled }
                    .ifEmpty { currentPrefs.tutors.take(2) }
                val sequence = speakerSequence(roster, userText, currentPrefs, onlySpeakerId)
                for (tutor in sequence) {
                    if (stopRequested) break
                    currentSpeaker = tutor
                    _streamingSpeakerName.value = "${tutor.name}（${tutor.role}）"
                    _streamingSpeakerColor.value = tutor.colorArgb
                    _streamingText.value = ""
                    val history = dao.messagesOnce(sessionId)
                    val turns = buildTutorTurns(
                        currentPrefs, history, tutor, roster,
                        sourcesContext, webContext, imagePath,
                        DeepSeek.isDeepSeek(active.baseUrl),
                    )
                    val reply = streamOne(active, currentPrefs, turns, tutor, forcePro)
                    persistAssistantReply(sessionId, reply, currentPrefs, tutor)
                }
            }
        } catch (e: CancellationException) {
            val partial = partialResult()
            if (partial.text.isNotBlank() || partial.reasoning.isNotBlank()) {
                withContext(NonCancellable) {
                    persistAssistantReply(sessionId, partial, currentPrefs, currentSpeaker)
                }
            }
            if (stopRequested) _notice.value = "已停止生成"
            throw e
        } catch (e: ChatException) {
            val partial = partialResult()
            if (partial.text.isNotBlank() || partial.reasoning.isNotBlank()) {
                withContext(NonCancellable) {
                    persistAssistantReply(sessionId, partial, currentPrefs, currentSpeaker)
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
            _streamingText.value = ""
            _streamingReasoning.value = ""
            _streamingSpeakerName.value = null
            _streamingSpeakerColor.value = 0
            _streamingModelName.value = null
        }
    }

    /** Snapshot of the in-flight reply for partial persistence. */
    private fun partialResult(): CompletionResult = CompletionResult(
        text = _streamingText.value,
        reasoning = _streamingReasoning.value,
        model = _streamingModelName.value.orEmpty(),
    )

    /**
     * Effective provider settings for one round. DeepSeek smart routing:
     * Flash for normal turns, Pro when [forcePro] or the learning mode is
     * 深度讲解/刷题训练/考试冲刺. Non-DeepSeek profiles are untouched.
     */
    private fun routedSettings(
        active: ProviderSettings,
        currentPrefs: AppPreferences,
        forcePro: Boolean,
    ): ProviderSettings {
        if (!DeepSeek.isDeepSeek(active.baseUrl)) return active
        val escalate = forcePro ||
            (currentPrefs.smartRouting && _selectedMode.value in DeepSeek.ESCALATE_MODES)
        return when {
            escalate -> active.copy(model = DeepSeek.MODEL_PRO)
            currentPrefs.smartRouting -> active.copy(model = DeepSeek.MODEL_FLASH)
            else -> active
        }
    }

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
        val excerpts = SourceRetrieval.retrieve(selected, userText)
        return SourceRetrieval.contextSection(excerpts)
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
     * settings UI explains this.
     */
    private fun effectiveContextLimit(
        currentPrefs: AppPreferences,
        isDeepSeek: Boolean,
    ): Int {
        val configured = currentPrefs.contextLimit.coerceAtLeast(1)
        return if (isDeepSeek) maxOf(configured, 120) else configured
    }

    private fun buildSoloTurns(
        currentPrefs: AppPreferences,
        history: List<MessageEntity>,
        sourcesContext: String,
        webContext: String,
        isDeepSeek: Boolean,
    ): List<ChatTurn> {
        val conceptList = if (currentPrefs.memoryEnabled) concepts.value else emptyList()
        val system = SystemPrompt.build(
            prefs = currentPrefs,
            modeId = _selectedMode.value,
            depth = _selectedDepth.value,
            concepts = conceptList,
            sourcesContext = sourcesContext,
            webContext = webContext,
        )
        // Reasoning is display-only: history sent to the API carries
        // content only (DeepSeek ignores reasoning_content in plain
        // chat; stripping keeps requests lean and cache-friendly).
        val historyTurns = history
            .takeLast(effectiveContextLimit(currentPrefs, isDeepSeek))
            .map { msg -> ChatTurn(msg.role, msg.content, imageBase64(msg.imagePath)) }
        return listOf(ChatTurn("system", system)) + historyTurns
    }

    private fun buildTutorTurns(
        currentPrefs: AppPreferences,
        history: List<MessageEntity>,
        tutor: TutorProfile,
        roster: List<TutorProfile>,
        sourcesContext: String,
        webContext: String,
        imagePath: String?,
        isDeepSeek: Boolean,
    ): List<ChatTurn> {
        val conceptList = if (currentPrefs.memoryEnabled) concepts.value else emptyList()
        val system = SystemPrompt.buildTutor(
            prefs = currentPrefs,
            modeId = _selectedMode.value,
            depth = _selectedDepth.value,
            concepts = conceptList,
            tutor = tutor,
            roster = roster,
            sourcesContext = sourcesContext,
            webContext = webContext,
        )
        val recent = history.takeLast(effectiveContextLimit(currentPrefs, isDeepSeek))
        val transcript = recent.joinToString("\n\n") { msg ->
            val label = when {
                msg.role == "user" -> "学习者"
                msg.speakerName != null -> {
                    val role = roster.firstOrNull { it.id == msg.speakerId }?.role
                    if (role != null) "${msg.speakerName}（$role）" else msg.speakerName
                }
                else -> "导师"
            }
            "$label：${MemoryParser.stripForDisplay(msg.content)}"
        }
        val prompt = "以下是圆桌对话记录：\n\n$transcript\n\n" +
            "现在轮到你（${tutor.name}，${tutor.role}）发言。直接说你的内容，不要写名字前缀。"
        return listOf(
            ChatTurn("system", system),
            ChatTurn("user", prompt, imageBase64(imagePath)),
        )
    }

    private fun imageBase64(imagePath: String?): String? {
        if (imagePath.isNullOrBlank()) return null
        return runCatching {
            val file = File(imagePath)
            if (!file.exists() || file.length() > 8 * 1024 * 1024) return null
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }.getOrNull()
    }

    private suspend fun streamOne(
        active: ProviderSettings,
        currentPrefs: AppPreferences,
        turns: List<ChatTurn>,
        speaker: TutorProfile?,
        forcePro: Boolean = false,
    ): CompletionResult {
        _streamingText.value = ""
        _streamingReasoning.value = ""
        _streamingStartedAt.value = System.currentTimeMillis()
        val routed = routedSettings(active, currentPrefs, forcePro)
        _streamingModelName.value = routed.model
        val isDeepSeek = DeepSeek.isDeepSeek(routed.baseUrl)
        val params = if (isDeepSeek) {
            val level = routedThinkingLevel(currentPrefs, forcePro)
            val thinkingOn = DeepSeek.thinkingEnabled(level)
            ModelParams(
                temperature = currentPrefs.temperature.toDouble(),
                topP = currentPrefs.topP.toDouble(),
                maxTokens = DeepSeek.effectiveMaxTokens(
                    currentPrefs.maxTokens, level,
                ),
                streaming = currentPrefs.streaming,
                // Off: thinking disabled, no effort field. On: enabled
                // plus effort low/high/max.
                reasoningEffort = if (thinkingOn) level else null,
                thinkingEnabled = thinkingOn,
                // Sampling params have no effect in thinking mode.
                sendSamplingParams = !thinkingOn,
                includeUsage = true,
            )
        } else {
            ModelParams(
                temperature = currentPrefs.temperature.toDouble(),
                topP = currentPrefs.topP.toDouble(),
                maxTokens = currentPrefs.maxTokens,
                streaming = currentPrefs.streaming,
                reasoningEffort = if (currentPrefs.reasoningEnabled) {
                    currentPrefs.reasoningEffort
                } else {
                    null
                },
            )
        }
        val result = chatClient.streamCompletion(
            settings = routed,
            turns = turns,
            params = params,
            onReasoning = { delta -> _streamingReasoning.value += delta },
        ) { delta -> _streamingText.value += delta }
        return if (result.model.isBlank()) {
            result.copy(model = routed.model)
        } else {
            result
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
            ),
        )
        dao.touchSession(sessionId, now)

        // Flashcards the model generated become review cards.
        for (body in extractBlocks(reply, "plenara-cards")) {
            for (card in BlockParser.parseCards(body)) {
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
        }

        // Goal tasks the model scheduled become dated 今日 tasks.
        for (body in extractBlocks(reply, "plenara-tasks")) {
            val parsed = BlockParser.parseTasks(body) ?: continue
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
        for (update in MemoryParser.parse(reply)) {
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
        val trimmedContent = content.trim()
        if (trimmedContent.isEmpty()) {
            _error.value = "资料内容是空的"
            return
        }
        viewModelScope.launch {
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
        val markdown = currentSessionMarkdown()
        if (markdown.isNullOrBlank()) {
            _notice.value = "当前会话还没有内容"
            return
        }
        val title = sessions.value.firstOrNull { it.id == _currentSessionId.value }
            ?.title ?: "学习会话"
        addSource(title, markdown, "会话")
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

    fun deleteProfile(id: String) {
        viewModelScope.launch {
            settingsStore.deleteProfile(id)
            _notice.value = "档案已删除"
        }
    }

    fun setActiveProfile(id: String) {
        viewModelScope.launch { settingsStore.setActiveProfile(id) }
    }

    private fun profileSettings(profile: ProviderProfile, apiKey: String): ProviderSettings =
        ProviderSettings(
            baseUrl = profile.baseUrl,
            model = profile.model,
            apiKey = apiKey.ifBlank {
                profile.encryptedKey.takeIf { it.isNotBlank() }
                    ?.let { KeystoreCrypto.decrypt(it) } ?: ""
            },
        )

    fun testConnection(profile: ProviderProfile, apiKey: String) {
        viewModelScope.launch {
            _connectionState.value = "正在测试连接…"
            _connectionState.value = try {
                chatClient.testConnection(profileSettings(profile, apiKey))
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
                val models = chatClient.fetchModels(profileSettings(profile, apiKey))
                _modelList.value = models
                _connectionState.value = "拉取成功，共 ${models.size} 个模型，点选一个填入"
            } catch (e: ChatException) {
                _connectionState.value = "拉取失败：${e.message}"
            } catch (e: Exception) {
                _connectionState.value = "拉取失败：${e.message ?: e.javaClass.simpleName}"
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
        _balanceState.value = BalanceState(loading = true)
        viewModelScope.launch {
            _balanceState.value = try {
                BalanceState(
                    info = chatClient.fetchBalance(active),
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

    /** One-tap switch from a retired DeepSeek model to its replacement. */
    fun switchRetiredModel(profileId: String) {
        viewModelScope.launch {
            val profile = prefs.value.profiles.firstOrNull { it.id == profileId }
                ?: return@launch
            val replacement = DeepSeek.replacementFor(profile.model) ?: return@launch
            settingsStore.saveProfile(profile.copy(model = replacement), "")
            _notice.value = "已切换到 ${DeepSeek.displayName(replacement)}（$replacement）"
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
            val root = JSONObject().apply {
                put("app", "PLENARA")
                put("version", 4)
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
                    profiles = prefs.value.profiles.map { it.copy(encryptedKey = "") },
                    searchEncryptedKey = "",
                )
                put("prefs", JSONObject(safePrefs.toJson()))
            }
            onResult(root.toString(2))
        }
    }

    fun importJson(json: String) {
        viewModelScope.launch {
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
    }
}
