package com.plenara.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PlenaraDao {

    // ---- Sessions & messages ----

    @Query("SELECT * FROM sessions ORDER BY pinned DESC, updatedAt DESC")
    fun observeSessions(): Flow<List<SessionEntity>>

    @Insert
    suspend fun insertSession(session: SessionEntity): Long

    @Query("UPDATE sessions SET updatedAt = :now WHERE id = :sessionId")
    suspend fun touchSession(sessionId: Long, now: Long)

    @Query("UPDATE sessions SET title = :title WHERE id = :id")
    suspend fun renameSession(id: Long, title: String)

    @Query("UPDATE sessions SET pinned = :pinned WHERE id = :id")
    suspend fun setSessionPinned(id: Long, pinned: Boolean)

    @Query("UPDATE sessions SET mode = :mode, depth = :depth WHERE id = :id")
    suspend fun setSessionModeDepth(id: Long, mode: String, depth: Int)

    @Query("DELETE FROM sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    fun observeMessages(sessionId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    suspend fun messagesOnce(sessionId: Long): List<MessageEntity>

    @Insert
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteMessage(id: Long)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteMessageById(id: Long)

    @Query("UPDATE messages SET content = :content WHERE id = :id")
    suspend fun updateMessageContent(id: Long, content: String)

    /** Deletes [fromId] and every later message in the session (for regenerate/edit). */
    @Query("DELETE FROM messages WHERE sessionId = :sessionId AND id >= :fromId")
    suspend fun deleteMessagesFrom(sessionId: Long, fromId: Long)

    @Query("SELECT createdAt FROM messages ORDER BY createdAt ASC")
    fun observeMessageTimestamps(): Flow<List<Long>>

    // ---- Learner memory ----

    @Query("SELECT * FROM concepts ORDER BY nextReviewAt ASC, name ASC")
    fun observeConcepts(): Flow<List<ConceptEntity>>

    @Query("SELECT * FROM concepts WHERE name = :name")
    suspend fun conceptByName(name: String): ConceptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConcept(concept: ConceptEntity)

    @Query("DELETE FROM concepts WHERE name = :name")
    suspend fun deleteConcept(name: String)

    // ---- Flashcards ----

    @Query("SELECT * FROM flashcards ORDER BY nextReviewAt ASC, id ASC")
    fun observeFlashcards(): Flow<List<FlashcardEntity>>

    @Insert
    suspend fun insertCard(card: FlashcardEntity): Long

    @Update
    suspend fun updateCard(card: FlashcardEntity)

    @Query("DELETE FROM flashcards WHERE id = :id")
    suspend fun deleteCard(id: Long)

    @Query("SELECT * FROM flashcards WHERE front = :front LIMIT 1")
    suspend fun cardByFront(front: String): FlashcardEntity?

    // ---- Plan & quiz state ----

    @Query("SELECT * FROM plan_states")
    fun observePlanStates(): Flow<List<PlanStateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlanState(state: PlanStateEntity)

    @Query("SELECT * FROM quiz_attempts")
    fun observeQuizAttempts(): Flow<List<QuizAttemptEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuizAttempt(attempt: QuizAttemptEntity)

    // ---- Export / import ----

    @Query("SELECT * FROM sessions ORDER BY id ASC")
    suspend fun allSessionsOnce(): List<SessionEntity>

    @Query("SELECT * FROM messages ORDER BY id ASC")
    suspend fun allMessagesOnce(): List<MessageEntity>

    @Query("SELECT * FROM concepts ORDER BY name ASC")
    suspend fun allConceptsOnce(): List<ConceptEntity>

    @Query("SELECT * FROM flashcards ORDER BY id ASC")
    suspend fun allCardsOnce(): List<FlashcardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSessionWithId(session: SessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessageWithId(message: MessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCardWithId(card: FlashcardEntity): Long

    // ---- Clear all ----

    @Query("DELETE FROM sessions")
    suspend fun deleteAllSessions()

    @Query("DELETE FROM messages")
    suspend fun deleteAllMessages()

    @Query("DELETE FROM concepts")
    suspend fun deleteAllConcepts()

    @Query("DELETE FROM flashcards")
    suspend fun deleteAllCards()

    @Query("DELETE FROM plan_states")
    suspend fun deleteAllPlanStates()

    @Query("DELETE FROM quiz_attempts")
    suspend fun deleteAllQuizAttempts()
}
