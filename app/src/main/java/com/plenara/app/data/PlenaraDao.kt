package com.plenara.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PlenaraDao {

    // ---- Sessions & messages ----

    @Query("SELECT * FROM sessions ORDER BY updatedAt DESC")
    fun observeSessions(): Flow<List<SessionEntity>>

    @Insert
    suspend fun insertSession(session: SessionEntity): Long

    @Query("UPDATE sessions SET updatedAt = :now WHERE id = :sessionId")
    suspend fun touchSession(sessionId: Long, now: Long)

    @Query("DELETE FROM sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    fun observeMessages(sessionId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    suspend fun messagesOnce(sessionId: Long): List<MessageEntity>

    @Insert
    suspend fun insertMessage(message: MessageEntity): Long

    // ---- Learner memory ----

    @Query("SELECT * FROM concepts ORDER BY nextReviewAt ASC, name ASC")
    fun observeConcepts(): Flow<List<ConceptEntity>>

    @Query("SELECT * FROM concepts WHERE name = :name")
    suspend fun conceptByName(name: String): ConceptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConcept(concept: ConceptEntity)

    @Query("DELETE FROM concepts WHERE name = :name")
    suspend fun deleteConcept(name: String)
}
