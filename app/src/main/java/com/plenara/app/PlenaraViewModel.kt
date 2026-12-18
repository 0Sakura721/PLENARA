package com.plenara.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.plenara.app.agent.MemoryParser
import com.plenara.app.agent.SystemPrompt
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.MessageEntity
import com.plenara.app.data.PlenaraDatabase
import com.plenara.app.data.ProviderSettings
import com.plenara.app.data.SessionEntity
import com.plenara.app.data.SettingsStore
import com.plenara.app.net.ChatClient
import com.plenara.app.net.ChatException
import com.plenara.app.net.ChatTurn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class PlenaraViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = PlenaraDatabase.get(application).dao()
    private val settingsStore = SettingsStore(application)
    private val chatClient = ChatClient()

    val settings: StateFlow<ProviderSettings> = settingsStore.settings.stateIn(
        viewModelScope, SharingStarted.Eagerly, ProviderSettings(),
    )

    val sessions: StateFlow<List<SessionEntity>> = dao.observeSessions().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )

    val concepts: StateFlow<List<ConceptEntity>> = dao.observeConcepts().stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyList(),
    )

    private val _currentSessionId = MutableStateFlow<Long?>(null)
    val currentSessionId: StateFlow<Long?> = _currentSessionId.asStateFlow()

    val messages: StateFlow<List<MessageEntity>> = _currentSessionId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else dao.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun dismissError() {
        _error.value = null
    }

    fun newSession() {
        if (_isStreaming.value) return
        _currentSessionId.value = null
        _error.value = null
    }

    fun openSession(sessionId: Long) {
        if (_isStreaming.value) return
        _currentSessionId.value = sessionId
        _error.value = null
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            dao.deleteSession(sessionId)
            if (_currentSessionId.value == sessionId) _currentSessionId.value = null
        }
    }

    fun saveSettings(baseUrl: String, model: String, apiKey: String) {
        viewModelScope.launch { settingsStore.save(baseUrl, model, apiKey) }
    }

    fun clearApiKey() {
        viewModelScope.launch { settingsStore.clearApiKey() }
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _isStreaming.value) return
        viewModelScope.launch {
            val currentSettings = settingsStore.current()
            if (!currentSettings.isConfigured) {
                _error.value = "No model configured yet. Open Settings, pick a provider, " +
                    "and paste your API key."
                return@launch
            }
            _error.value = null
            val now = System.currentTimeMillis()
            val sessionId = _currentSessionId.value ?: dao.insertSession(
                SessionEntity(
                    title = trimmed.take(48),
                    createdAt = now,
                    updatedAt = now,
                ),
            ).also { _currentSessionId.value = it }

            val history = dao.messagesOnce(sessionId)
            dao.insertMessage(
                MessageEntity(sessionId = sessionId, role = "user", content = trimmed, createdAt = now),
            )
            dao.touchSession(sessionId, now)

            val turns = buildList {
                add(ChatTurn("system", SystemPrompt.TEXT))
                SystemPrompt.learnerContext(dao.observeConcepts().first())
                    ?.let { add(ChatTurn("system", it)) }
                history.forEach { add(ChatTurn(it.role, it.content)) }
                add(ChatTurn("user", trimmed))
            }

            _isStreaming.value = true
            _streamingText.value = ""
            try {
                val reply = chatClient.streamCompletion(currentSettings, turns) { delta ->
                    _streamingText.value += delta
                }
                persistAssistantReply(sessionId, reply)
            } catch (e: ChatException) {
                // Keep any partial reply so the learner does not lose it.
                val partial = _streamingText.value
                if (partial.isNotBlank()) persistAssistantReply(sessionId, partial)
                _error.value = e.message
            } catch (e: Exception) {
                _error.value = "Unexpected error: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                _isStreaming.value = false
                _streamingText.value = ""
            }
        }
    }

    private suspend fun persistAssistantReply(sessionId: Long, reply: String) {
        val now = System.currentTimeMillis()
        dao.insertMessage(
            MessageEntity(sessionId = sessionId, role = "assistant", content = reply, createdAt = now),
        )
        dao.touchSession(sessionId, now)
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

    /** Review outcome: [remembered] true pushes review out, false brings it near. */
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

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
