package com.plenara.app

import android.app.Application
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.plenara.app.agent.BlockParser
import com.plenara.app.agent.MemoryParser
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.KeystoreCrypto
import com.plenara.app.data.MessageEntity
import com.plenara.app.data.PlanStateEntity
import com.plenara.app.data.PlenaraDatabase
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.ProviderSettings
import com.plenara.app.data.QuizAttemptEntity
import com.plenara.app.data.SessionEntity
import com.plenara.app.data.SettingsStore
import com.plenara.app.data.appPreferencesFromJson
import com.plenara.app.data.toJson
import com.plenara.app.net.ChatClient
import com.plenara.app.net.ChatException
import com.plenara.app.net.ChatTurn
import com.plenara.app.net.ModelParams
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

@OptIn(ExperimentalCoroutinesApi::class)
class PlenaraViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = PlenaraDatabase.get(application).dao()
    private val settingsStore = SettingsStore(application)
    private val chatClient = ChatClient()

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

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _selectedMode = MutableStateFlow("free")
    val selectedMode: StateFlow<String> = _selectedMode.asStateFlow()

    private val _selectedDepth = MutableStateFlow(2)
    val selectedDepth: StateFlow<Int> = _selectedDepth.asStateFlow()

    private val _modelList = MutableStateFlow<List<String>>(emptyList())
    val modelList: StateFlow<List<String>> = _modelList.asStateFlow()

    private val _connectionState = MutableStateFlow<String?>(null)
    val connectionState: StateFlow<String?> = _connectionState.asStateFlow()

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

    fun deleteMessage(message: MessageEntity) {
        viewModelScope.launch { dao.deleteMessage(message.id) }
    }

    // ---------- Generation ----------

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
                ),
            ).also { _currentSessionId.value = it }

            val history = dao.messagesOnce(sessionId)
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

            val turns = buildTurns(currentPrefs, history) +
                ChatTurn("user", trimmed, imageBase64(imagePath))
            generate(sessionId, active, currentPrefs, turns)
        }
    }

    fun stopGeneration() {
        stopRequested = true
        chatClient.cancelCurrent()
        generationJob?.cancel()
    }

    fun regenerate() {
        if (_isStreaming.value) return
        val sessionId = _currentSessionId.value ?: return
        generationJob = viewModelScope.launch {
            val active = settings.value
            if (!active.isConfigured) {
                _error.value = "还没有配置模型。去「我的」里添加服务商档案并填入 API Key。"
                return@launch
            }
            val history = dao.messagesOnce(sessionId)
            val lastAssistant = history.lastOrNull { it.role == "assistant" } ?: return@launch
            dao.deleteMessagesFrom(sessionId, lastAssistant.id)
            val remaining = history.filter { it.id < lastAssistant.id }
            val currentPrefs = settingsStore.currentPrefs()
            generate(sessionId, active, currentPrefs, buildTurns(currentPrefs, remaining))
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

    private fun buildTurns(
        currentPrefs: AppPreferences,
        history: List<MessageEntity>,
    ): List<ChatTurn> {
        val conceptList = if (currentPrefs.memoryEnabled) concepts.value else emptyList()
        val system = SystemPrompt.build(
            prefs = currentPrefs,
            modeId = _selectedMode.value,
            depth = _selectedDepth.value,
            concepts = conceptList,
        )
        val historyTurns = history.takeLast(currentPrefs.contextLimit.coerceAtLeast(1))
            .map { msg -> ChatTurn(msg.role, msg.content, imageBase64(msg.imagePath)) }
        return listOf(ChatTurn("system", system)) + historyTurns
    }

    private fun imageBase64(imagePath: String?): String? {
        if (imagePath.isNullOrBlank()) return null
        return runCatching {
            val file = File(imagePath)
            if (!file.exists() || file.length() > 8 * 1024 * 1024) return null
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }.getOrNull()
    }

    private suspend fun generate(
        sessionId: Long,
        active: ProviderSettings,
        currentPrefs: AppPreferences,
        turns: List<ChatTurn>,
    ) {
        stopRequested = false
        _isStreaming.value = true
        _streamingText.value = ""
        try {
            val reply = chatClient.streamCompletion(
                settings = active,
                turns = turns,
                params = ModelParams(
                    temperature = currentPrefs.temperature.toDouble(),
                    topP = currentPrefs.topP.toDouble(),
                    maxTokens = currentPrefs.maxTokens,
                    streaming = currentPrefs.streaming,
                ),
            ) { delta -> _streamingText.value += delta }
            persistAssistantReply(sessionId, reply, currentPrefs)
        } catch (e: CancellationException) {
            val partial = _streamingText.value
            if (partial.isNotBlank()) {
                withContext(NonCancellable) {
                    persistAssistantReply(sessionId, partial, currentPrefs)
                }
            }
            if (stopRequested) _notice.value = "已停止生成"
            throw e
        } catch (e: ChatException) {
            val partial = _streamingText.value
            if (partial.isNotBlank()) {
                withContext(NonCancellable) {
                    persistAssistantReply(sessionId, partial, currentPrefs)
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
        }
    }

    private suspend fun persistAssistantReply(
        sessionId: Long,
        reply: String,
        currentPrefs: AppPreferences,
    ) {
        val now = System.currentTimeMillis()
        dao.insertMessage(
            MessageEntity(sessionId = sessionId, role = "assistant", content = reply, createdAt = now),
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

        if (!currentPrefs.memoryEnabled) return
        for (update in MemoryParser.parse(reply)) {
            val existing = dao.conceptByName(update.name)
            dao.upsertConcept(
                ConceptEntity(
                    name = update.name,
                    mastery = update.mastery,
                    misconception = update.misconception ?: existing?.misconception,
                    lastReviewedAt = existing?.lastReviewedAt ?: 0,
                    nextReviewAt = now + update.reviewInDays * DAY_MS,
                    updatedAt = now,
                ),
            )
        }
    }

    private fun extractBlocks(text: String, label: String): List<String> =
        Regex("```$label\\s*\\n(.*?)```", setOf(RegexOption.DOT_MATCHES_ALL))
            .findAll(text).map { it.groupValues[1].trim() }.toList()

    // ---------- Quiz / plan / cards / concepts ----------

    fun recordQuiz(messageId: Long, selected: Int, correct: Boolean, concept: String?) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            dao.upsertQuizAttempt(QuizAttemptEntity(messageId, selected, correct, now))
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
                    ),
                )
            }
        }
    }

    fun togglePlanStep(messageId: Long, index: Int, checked: Boolean) {
        viewModelScope.launch {
            val current = planStates.value[messageId].orEmpty().toMutableSet()
            if (checked) current += index else current -= index
            dao.upsertPlanState(
                PlanStateEntity(messageId, JSONArray(current.sorted()).toString()),
            )
        }
    }

    /** grade: 0 忘了 / 1 模糊 / 2 记得 / 3 熟练 (SM-2-like scheduling). */
    fun gradeCard(card: FlashcardEntity, grade: Int) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = when (grade) {
                0 -> card.copy(
                    repetitions = 0,
                    lapses = card.lapses + 1,
                    ease = (card.ease - 0.2).coerceAtLeast(1.3),
                    intervalDays = 1.0,
                    lastReviewedAt = now,
                    nextReviewAt = now + 10 * 60 * 1000L,
                )
                1 -> {
                    val interval = (card.intervalDays * 1.2).coerceAtLeast(1.0)
                    card.copy(
                        repetitions = card.repetitions + 1,
                        ease = (card.ease - 0.05).coerceAtLeast(1.3),
                        intervalDays = interval,
                        lastReviewedAt = now,
                        nextReviewAt = now + (interval * DAY_MS).toLong(),
                    )
                }
                3 -> {
                    val interval = if (card.repetitions == 0) 3.0
                        else card.intervalDays * card.ease * 1.3
                    card.copy(
                        repetitions = card.repetitions + 1,
                        ease = card.ease + 0.1,
                        intervalDays = interval,
                        lastReviewedAt = now,
                        nextReviewAt = now + (interval * DAY_MS).toLong(),
                    )
                }
                else -> {
                    val interval = when (card.repetitions) {
                        0 -> 1.0
                        1 -> 3.0
                        else -> card.intervalDays * card.ease
                    }
                    card.copy(
                        repetitions = card.repetitions + 1,
                        intervalDays = interval,
                        lastReviewedAt = now,
                        nextReviewAt = now + (interval * DAY_MS).toLong(),
                    )
                }
            }
            dao.updateCard(updated)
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
        }
    }

    fun deleteConcept(concept: ConceptEntity) {
        viewModelScope.launch { dao.deleteConcept(concept.name) }
    }

    // ---------- Preferences & provider profiles ----------

    fun updatePrefs(transform: (AppPreferences) -> AppPreferences) {
        viewModelScope.launch { settingsStore.update(transform) }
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

    // ---------- Export / import / clear ----------

    fun currentSessionMarkdown(): String? {
        val sessionId = _currentSessionId.value ?: return null
        val session = sessions.value.firstOrNull { it.id == sessionId }
        val msgs = messages.value
        if (msgs.isEmpty()) return null
        return buildString {
            append("# ").append(session?.title ?: "PLENARA 学习会话").append("\n\n")
            for (msg in msgs) {
                append(if (msg.role == "user") "## 我\n\n" else "## PLENARA\n\n")
                append(MemoryParser.stripForDisplay(msg.content)).append("\n\n")
            }
        }
    }

    fun exportJson(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val root = JSONObject().apply {
                put("app", "PLENARA")
                put("version", 2)
                put("exportedAt", System.currentTimeMillis())
                put("sessions", JSONArray().apply {
                    dao.allSessionsOnce().forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.id); put("title", s.title)
                            put("createdAt", s.createdAt); put("updatedAt", s.updatedAt)
                            put("pinned", s.pinned); put("mode", s.mode); put("depth", s.depth)
                        })
                    }
                })
                put("messages", JSONArray().apply {
                    dao.allMessagesOnce().forEach { m ->
                        put(JSONObject().apply {
                            put("id", m.id); put("sessionId", m.sessionId)
                            put("role", m.role); put("content", m.content)
                            put("createdAt", m.createdAt)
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
                        })
                    }
                })
                // Preferences without API keys.
                val safePrefs = prefs.value.copy(
                    profiles = prefs.value.profiles.map { it.copy(encryptedKey = "") },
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
                            ),
                        )
                    }
                }
                root.optJSONObject("prefs")?.let { prefsJson ->
                    val imported = appPreferencesFromJson(prefsJson.toString())
                    // Keep existing profiles (and their keys); import the rest.
                    settingsStore.update { current ->
                        imported.copy(
                            profiles = current.profiles,
                            activeProfileId = current.activeProfileId,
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
            settingsStore.resetAll()
            _currentSessionId.value = null
            _notice.value = "全部数据已清空"
        }
    }

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
