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

    @Query(
        "SELECT * FROM sessions WHERE deletedAt = 0 " +
            "ORDER BY pinned DESC, updatedAt DESC",
    )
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

    @Query(
        "SELECT m.createdAt FROM messages m " +
            "JOIN sessions s ON s.id = m.sessionId " +
            "WHERE s.deletedAt = 0 ORDER BY m.createdAt ASC",
    )
    fun observeMessageTimestamps(): Flow<List<Long>>

    @Query(
        "SELECT m.createdAt FROM messages m " +
            "JOIN sessions s ON s.id = m.sessionId " +
            "WHERE s.deletedAt = 0 ORDER BY m.createdAt ASC",
    )
    suspend fun messageTimestampsOnce(): List<Long>

    @Query("SELECT * FROM quiz_attempts")
    suspend fun allQuizAttemptsOnce(): List<QuizAttemptEntity>

    @Query("SELECT * FROM wrong_answers WHERE id = :id")
    suspend fun wrongAnswerById(id: Long): WrongAnswerEntity?

    /** v5: per-reply token usage rows for 今日 / 我的 usage stats. */
    @Query(
        "SELECT m.createdAt, m.promptTokens, m.completionTokens, " +
            "m.reasoningTokens, m.cacheHitTokens, m.cacheMissTokens " +
            "FROM messages m JOIN sessions s ON s.id = m.sessionId " +
            "WHERE s.deletedAt = 0 AND m.role = 'assistant' " +
            "AND (m.promptTokens > 0 OR m.completionTokens > 0) " +
            "ORDER BY m.createdAt ASC",
    )
    fun observeUsageRows(): Flow<List<UsageRow>>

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

    @Query(
        "SELECT * FROM flashcards WHERE deletedAt = 0 " +
            "ORDER BY nextReviewAt ASC, id ASC",
    )
    fun observeFlashcards(): Flow<List<FlashcardEntity>>

    @Insert
    suspend fun insertCard(card: FlashcardEntity): Long

    @Update
    suspend fun updateCard(card: FlashcardEntity)

    @Query("DELETE FROM flashcards WHERE id = :id")
    suspend fun deleteCard(id: Long)

    @Query(
        "SELECT * FROM flashcards WHERE front = :front " +
            "AND deletedAt = 0 LIMIT 1",
    )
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

    /** One attempt by composite identity (DB v11); null when absent. */
    @Query(
        "SELECT * FROM quiz_attempts WHERE messageId = :messageId " +
            "AND questionIndex = :questionIndex " +
            "AND contentHash = :contentHash LIMIT 1",
    )
    suspend fun quizAttemptByIdentity(
        messageId: Long,
        questionIndex: Int,
        contentHash: String,
    ): QuizAttemptEntity?

    // ---- Export / import ----
    // NOTE (DB v8): allXOnce below intentionally returns EVERY row,
    // trash included; the ViewModel filters deletedAt > 0 out when
    // exporting a backup so trashed items do not come back on import.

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


    // ---- v3: session flags ----

    @Query("UPDATE sessions SET roundtable = :roundtable WHERE id = :id")
    suspend fun setSessionRoundtable(id: Long, roundtable: Boolean)

    @Query("UPDATE sessions SET sourceIdsJson = :json WHERE id = :id")
    suspend fun setSessionSources(id: Long, json: String)

    @Query("UPDATE sessions SET webSearch = :webSearch WHERE id = :id")
    suspend fun setSessionWebSearch(id: Long, webSearch: Boolean)

    // ---- DB v5: summary + bound model config ----

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun sessionById(id: Long): SessionEntity?

    @Query(
        "UPDATE sessions SET summary = :summary, " +
            "summaryUpToMessageId = :upToId WHERE id = :id",
    )
    suspend fun updateSessionSummary(id: Long, summary: String?, upToId: Long)

    @Query("UPDATE sessions SET configId = :configId WHERE id = :id")
    suspend fun setSessionConfig(id: Long, configId: String?)

    // ---- v3: sources （资料库） ----

    @Query(
        "SELECT * FROM sources WHERE deletedAt = 0 " +
            "ORDER BY updatedAt DESC",
    )
    fun observeSources(): Flow<List<SourceEntity>>

    @Insert
    suspend fun insertSource(source: SourceEntity): Long

    @Update
    suspend fun updateSource(source: SourceEntity)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun deleteSource(id: Long)

    @Query("SELECT * FROM sources ORDER BY id ASC")
    suspend fun allSourcesOnce(): List<SourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSourceWithId(source: SourceEntity): Long

    // ---- v3: wrong answers （错题本） ----

    @Query(
        "SELECT * FROM wrong_answers WHERE deletedAt = 0 " +
            "ORDER BY mastered ASC, createdAt DESC",
    )
    fun observeWrongAnswers(): Flow<List<WrongAnswerEntity>>

    @Insert
    suspend fun insertWrongAnswer(item: WrongAnswerEntity): Long

    @Update
    suspend fun updateWrongAnswer(item: WrongAnswerEntity)

    @Query("DELETE FROM wrong_answers WHERE id = :id")
    suspend fun deleteWrongAnswer(id: Long)

    @Query(
        "SELECT * FROM wrong_answers WHERE question = :question " +
            "AND mastered = 0 AND deletedAt = 0 LIMIT 1",
    )
    suspend fun openWrongByQuestion(question: String): WrongAnswerEntity?

    @Query("SELECT * FROM wrong_answers ORDER BY id ASC")
    suspend fun allWrongOnce(): List<WrongAnswerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWrongWithId(item: WrongAnswerEntity): Long

    // ---- v3: goals & tasks ----

    @Query("SELECT * FROM goals ORDER BY archived ASC, createdAt DESC")
    fun observeGoals(): Flow<List<GoalEntity>>

    @Insert
    suspend fun insertGoal(goal: GoalEntity): Long

    @Update
    suspend fun updateGoal(goal: GoalEntity)

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun deleteGoal(id: Long)

    @Query("DELETE FROM goal_tasks WHERE goalId = :goalId")
    suspend fun deleteTasksOfGoal(goalId: Long)

    @Query("SELECT * FROM goal_tasks ORDER BY dateKey ASC, id ASC")
    fun observeGoalTasks(): Flow<List<GoalTaskEntity>>

    @Insert
    suspend fun insertGoalTask(task: GoalTaskEntity): Long

    @Update
    suspend fun updateGoalTask(task: GoalTaskEntity)

    @Query("DELETE FROM goal_tasks WHERE id = :id")
    suspend fun deleteGoalTask(id: Long)

    @Query("SELECT * FROM goals ORDER BY id ASC")
    suspend fun allGoalsOnce(): List<GoalEntity>

    @Query("SELECT * FROM goal_tasks ORDER BY id ASC")
    suspend fun allGoalTasksOnce(): List<GoalTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGoalWithId(goal: GoalEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGoalTaskWithId(task: GoalTaskEntity): Long

    // ---- v0.18 GOALS ----
    /** Fresh row for subtask toggles (avoid stale-snapshot overwrites). */
    @Query("SELECT * FROM goals WHERE id = :id")
    suspend fun goalOnce(id: Long): GoalEntity?
    // ---- end v0.18 GOALS ----

    // ---- v3: growth ----

    @Query("SELECT * FROM growth WHERE id = 1")
    fun observeGrowth(): Flow<GrowthEntity?>

    @Query("SELECT * FROM growth WHERE id = 1")
    suspend fun growthOnce(): GrowthEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGrowth(growth: GrowthEntity)

    // ---- DB v6: long-term memory ----

    @Query("SELECT * FROM long_memory ORDER BY updatedAt DESC, id DESC")
    fun observeLongMemory(): Flow<List<LongMemoryEntity>>

    @Query("SELECT * FROM long_memory ORDER BY id ASC")
    suspend fun allLongMemoryOnce(): List<LongMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLongMemoryWithId(e: LongMemoryEntity): Long

    @Query("SELECT * FROM reminders ORDER BY id ASC")
    suspend fun allRemindersOnce(): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminderWithId(e: ReminderEntity): Long

    @Query("SELECT * FROM plan_states")
    suspend fun allPlanStatesOnce(): List<PlanStateEntity>

    @Insert
    suspend fun insertLongMemory(e: LongMemoryEntity): Long

    @Query("DELETE FROM long_memory WHERE id = :id")
    suspend fun deleteLongMemory(id: Long)

    @Query("UPDATE long_memory SET text = :text, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateLongMemoryText(id: Long, text: String, updatedAt: Long)

    // ---- DB v6: concept evidence ----

    @Insert
    suspend fun insertEvidence(e: ConceptEvidenceEntity): Long

    @Query("SELECT * FROM concept_evidence WHERE concept = :concept ORDER BY createdAt DESC, id DESC")
    fun observeEvidence(concept: String): Flow<List<ConceptEvidenceEntity>>

    /** Chronological evidence trail for one concept (oldest first). */
    @Query("SELECT * FROM concept_evidence WHERE concept = :concept ORDER BY createdAt ASC, id ASC")
    suspend fun evidenceFor(concept: String): List<ConceptEvidenceEntity>

    // ---- DB v6: reminders ----

    @Insert
    suspend fun insertReminder(e: ReminderEntity): Long

    @Query("SELECT * FROM reminders ORDER BY done ASC, triggerAt ASC, id ASC")
    fun observeReminders(): Flow<List<ReminderEntity>>

    @Query(
        "SELECT * FROM reminders WHERE done = 0 AND triggerAt <= :now " +
            "ORDER BY triggerAt ASC, id ASC",
    )
    suspend fun pendingReminders(now: Long): List<ReminderEntity>

    @Query(
        "SELECT * FROM reminders WHERE done = 0 AND triggerAt > :now " +
            "ORDER BY triggerAt ASC",
    )
    suspend fun futureReminders(now: Long): List<ReminderEntity>

    @Query("UPDATE reminders SET done = 1 WHERE id = :id")
    suspend fun markReminderDone(id: Long)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminder(id: Long)

    // ---- DB v6: source embeddings ----

    @Insert
    suspend fun insertEmbeddings(list: List<SourceEmbeddingEntity>): List<Long>

    @Query("DELETE FROM source_embeddings WHERE sourceId = :sourceId")
    suspend fun deleteEmbeddingsForSource(sourceId: Long)

    @Query(
        "SELECT e.* FROM source_embeddings e " +
            "JOIN sources s ON s.id = e.sourceId " +
            "WHERE s.deletedAt = 0 AND e.sourceId IN (:ids) " +
            "ORDER BY e.sourceId ASC, e.chunkIndex ASC",
    )
    suspend fun embeddingsForSources(ids: List<Long>): List<SourceEmbeddingEntity>

    @Query("SELECT COUNT(*) FROM source_embeddings")
    suspend fun countEmbeddings(): Int

    // ---- DB v7: learning loop (evidence counts / diagnosis / weekly) ----

    /** Per-concept evidence count + latest time, for confidence display. */
    @Query(
        "SELECT concept, COUNT(*) AS count, MAX(createdAt) AS lastAt " +
            "FROM concept_evidence GROUP BY concept",
    )
    fun observeEvidenceCounts(): Flow<List<ConceptEvidenceCount>>

    @Query("SELECT COUNT(*) FROM concept_evidence WHERE concept = :concept")
    suspend fun evidenceCountFor(concept: String): Int

    @Query(
        "SELECT * FROM concept_evidence WHERE createdAt >= :since " +
            "ORDER BY createdAt ASC, id ASC",
    )
    suspend fun evidenceSince(since: Long): List<ConceptEvidenceEntity>

    @Query("SELECT * FROM concept_evidence ORDER BY id ASC")
    suspend fun allEvidenceOnce(): List<ConceptEvidenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvidenceWithId(e: ConceptEvidenceEntity): Long

    @Query(
        "SELECT * FROM quiz_attempts WHERE createdAt >= :since " +
            "ORDER BY createdAt ASC",
    )
    suspend fun quizAttemptsSince(since: Long): List<QuizAttemptEntity>

    @Query("SELECT * FROM wrong_answers WHERE id = :id")
    suspend fun wrongById(id: Long): WrongAnswerEntity?

    /** Conquered items whose interval retest is due. */
    @Query(
        "SELECT * FROM wrong_answers WHERE state = 'conquered' " +
            "AND deletedAt = 0 " +
            "AND nextRetestAt >= 1 AND nextRetestAt <= :now " +
            "ORDER BY nextRetestAt ASC, id ASC",
    )
    fun observeDueRetests(now: Long): Flow<List<WrongAnswerEntity>>

    @Insert
    suspend fun insertDiagnosisRecord(record: DiagnosisRecordEntity): Long

    @Query(
        "SELECT * FROM diagnosis_records ORDER BY createdAt DESC, id DESC " +
            "LIMIT :limit",
    )
    fun observeDiagnosisRecords(limit: Int = 20): Flow<List<DiagnosisRecordEntity>>

    @Query(
        "SELECT * FROM diagnosis_records WHERE topic = :topic " +
            "ORDER BY createdAt DESC, id DESC LIMIT 1",
    )
    suspend fun latestDiagnosisForTopic(topic: String): DiagnosisRecordEntity?

    @Query("DELETE FROM diagnosis_records WHERE id = :id")
    suspend fun deleteDiagnosisRecord(id: Long)

    @Query("SELECT * FROM diagnosis_records ORDER BY id ASC")
    suspend fun allDiagnosisOnce(): List<DiagnosisRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDiagnosisWithId(record: DiagnosisRecordEntity): Long

    /** Insert or replace the cached report for its week (unique week key). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeeklyReport(report: WeeklyReportEntity): Long

    @Query("SELECT * FROM weekly_reports ORDER BY weekStartKey DESC")
    fun observeWeeklyReports(): Flow<List<WeeklyReportEntity>>

    @Query("SELECT * FROM weekly_reports WHERE weekStartKey = :weekStartKey")
    suspend fun weeklyReportForWeek(weekStartKey: String): WeeklyReportEntity?

    @Query("SELECT * FROM weekly_reports ORDER BY id ASC")
    suspend fun allWeeklyReportsOnce(): List<WeeklyReportEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeeklyReportWithId(report: WeeklyReportEntity): Long

    // ---- DB v8: trash (soft delete) / auto-expire / draft / storage ----
    // Hard deletes (deleteSession / deleteSource / deleteWrongAnswer /
    // deleteCard) stay as the trash "delete forever" path. By-id lookups
    // (sessionById / wrongById / wrongAnswerById) stay unfiltered so the
    // trash UI can still load a trashed row to restore or preview it.

    @Query(
        "SELECT * FROM sessions WHERE deletedAt > 0 " +
            "ORDER BY deletedAt DESC, id DESC",
    )
    fun observeTrashSessions(): Flow<List<SessionEntity>>

    @Query(
        "SELECT * FROM sources WHERE deletedAt > 0 " +
            "ORDER BY deletedAt DESC, id DESC",
    )
    fun observeTrashSources(): Flow<List<SourceEntity>>

    @Query(
        "SELECT * FROM wrong_answers WHERE deletedAt > 0 " +
            "ORDER BY deletedAt DESC, id DESC",
    )
    fun observeTrashWrong(): Flow<List<WrongAnswerEntity>>

    @Query(
        "SELECT * FROM flashcards WHERE deletedAt > 0 " +
            "ORDER BY deletedAt DESC, id DESC",
    )
    fun observeTrashCards(): Flow<List<FlashcardEntity>>

    @Query("UPDATE sessions SET deletedAt = :now WHERE id = :id AND deletedAt = 0")
    suspend fun softDeleteSession(id: Long, now: Long): Int

    @Query("UPDATE sources SET deletedAt = :now WHERE id = :id AND deletedAt = 0")
    suspend fun softDeleteSource(id: Long, now: Long): Int

    @Query(
        "UPDATE wrong_answers SET deletedAt = :now " +
            "WHERE id = :id AND deletedAt = 0",
    )
    suspend fun softDeleteWrong(id: Long, now: Long): Int

    @Query(
        "UPDATE flashcards SET deletedAt = :now " +
            "WHERE id = :id AND deletedAt = 0",
    )
    suspend fun softDeleteCard(id: Long, now: Long): Int

    @Query("UPDATE sessions SET deletedAt = 0 WHERE id = :id")
    suspend fun restoreSession(id: Long): Int

    @Query("UPDATE sources SET deletedAt = 0 WHERE id = :id")
    suspend fun restoreSource(id: Long): Int

    @Query("UPDATE wrong_answers SET deletedAt = 0 WHERE id = :id")
    suspend fun restoreWrong(id: Long): Int

    @Query("UPDATE flashcards SET deletedAt = 0 WHERE id = :id")
    suspend fun restoreCard(id: Long): Int

    /** Permanently deletes trash older than [cutoff]; one query per table. */
    @Query("DELETE FROM sessions WHERE deletedAt > 0 AND deletedAt <= :cutoff")
    suspend fun purgeExpiredTrashSessions(cutoff: Long): Int

    @Query("DELETE FROM sources WHERE deletedAt > 0 AND deletedAt <= :cutoff")
    suspend fun purgeExpiredTrashSources(cutoff: Long): Int

    @Query(
        "DELETE FROM wrong_answers WHERE deletedAt > 0 AND deletedAt <= :cutoff",
    )
    suspend fun purgeExpiredTrashWrong(cutoff: Long): Int

    @Query(
        "DELETE FROM flashcards WHERE deletedAt > 0 AND deletedAt <= :cutoff",
    )
    suspend fun purgeExpiredTrashCards(cutoff: Long): Int

    /** Live sessions idle past their auto-expire window (SQL arithmetic). */
    @Query(
        "SELECT * FROM sessions WHERE deletedAt = 0 AND autoDeleteDays > 0 " +
            "AND updatedAt + autoDeleteDays * 86400000 <= :now " +
            "ORDER BY updatedAt ASC, id ASC",
    )
    suspend fun sessionsDueAutoDelete(now: Long): List<SessionEntity>

    @Query("UPDATE sessions SET draft = :draft WHERE id = :id")
    suspend fun updateSessionDraft(id: Long, draft: String): Int

    @Query("UPDATE sessions SET autoDeleteDays = :days WHERE id = :id")
    suspend fun setSessionAutoDelete(id: Long, days: Int): Int

    /** Total trash items across the five soft-deletable tables. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM sessions WHERE deletedAt > 0) + " +
            "(SELECT COUNT(*) FROM sources WHERE deletedAt > 0) + " +
            "(SELECT COUNT(*) FROM wrong_answers WHERE deletedAt > 0) + " +
            "(SELECT COUNT(*) FROM flashcards WHERE deletedAt > 0) + " +
            "(SELECT COUNT(*) FROM decks WHERE deletedAt > 0)",
    )
    suspend fun countTrash(): Int

    @Query("SELECT COUNT(*) FROM sessions WHERE deletedAt > 0")
    suspend fun countTrashSessions(): Int

    @Query("SELECT COUNT(*) FROM sources WHERE deletedAt > 0")
    suspend fun countTrashSources(): Int

    @Query("SELECT COUNT(*) FROM wrong_answers WHERE deletedAt > 0")
    suspend fun countTrashWrong(): Int

    @Query("SELECT COUNT(*) FROM flashcards WHERE deletedAt > 0")
    suspend fun countTrashCards(): Int

    // Storage-page row counts (live rows where trash applies).

    @Query("SELECT COUNT(*) FROM sessions WHERE deletedAt = 0")
    suspend fun countLiveSessions(): Int

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun countMessages(): Int

    @Query("SELECT COUNT(*) FROM sources WHERE deletedAt = 0")
    suspend fun countLiveSources(): Int

    @Query("SELECT COUNT(*) FROM flashcards WHERE deletedAt = 0")
    suspend fun countLiveCards(): Int

    @Query("SELECT COUNT(*) FROM wrong_answers WHERE deletedAt = 0")
    suspend fun countLiveWrong(): Int

    @Query("SELECT COUNT(*) FROM concepts")
    suspend fun countConcepts(): Int

    // ---- DB v9: decks （讲义库，大纲先行） ----
    // Soft delete mirrors the v8 trash tables: observe* hides trashed
    // rows, deckById stays unfiltered for trash preview / restore, and
    // deleteDeck is the hard "delete forever" path. Outline / pages are
    // rewritten as whole JSON by the caller (single-page regenerate and
    // reorder both land as one updateDeckPages), so a half-written page
    // can never be observed.

    @Query(
        "SELECT * FROM decks WHERE deletedAt = 0 " +
            "ORDER BY updatedAt DESC, id DESC",
    )
    fun observeDecks(): Flow<List<DeckEntity>>

    /** Live decks that originated from one session, newest first. */
    @Query(
        "SELECT * FROM decks WHERE deletedAt = 0 AND sessionId = :sessionId " +
            "ORDER BY updatedAt DESC, id DESC",
    )
    fun observeDecksForSession(sessionId: Long): Flow<List<DeckEntity>>

    @Query(
        "SELECT * FROM decks WHERE deletedAt > 0 " +
            "ORDER BY deletedAt DESC, id DESC",
    )
    fun observeTrashDecks(): Flow<List<DeckEntity>>

    @Query("SELECT * FROM decks WHERE id = :id")
    suspend fun deckById(id: Long): DeckEntity?

    @Insert
    suspend fun insertDeck(deck: DeckEntity): Long

    @Update
    suspend fun updateDeck(deck: DeckEntity)

    /** Hard delete (trash "delete forever"); UI delete is soft. */
    @Query("DELETE FROM decks WHERE id = :id")
    suspend fun deleteDeck(id: Long)

    @Query("UPDATE decks SET deletedAt = :now WHERE id = :id AND deletedAt = 0")
    suspend fun softDeleteDeck(id: Long, now: Long): Int

    @Query("UPDATE decks SET deletedAt = 0 WHERE id = :id")
    suspend fun restoreDeck(id: Long): Int

    @Query("DELETE FROM decks WHERE deletedAt > 0 AND deletedAt <= :cutoff")
    suspend fun purgeExpiredTrashDecks(cutoff: Long): Int

    @Query("SELECT COUNT(*) FROM decks WHERE deletedAt > 0")
    suspend fun countTrashDecks(): Int

    @Query("SELECT COUNT(*) FROM decks WHERE deletedAt = 0")
    suspend fun countLiveDecks(): Int

    @Query("UPDATE decks SET title = :title, updatedAt = :now WHERE id = :id")
    suspend fun renameDeck(id: Long, title: String, now: Long): Int

    /** Outline-first step 1: persist the outline before any page exists. */
    @Query(
        "UPDATE decks SET outlineJson = :outlineJson, status = :status, " +
            "updatedAt = :now WHERE id = :id",
    )
    suspend fun updateDeckOutline(
        id: Long,
        outlineJson: String,
        status: String,
        now: Long,
    ): Int

    /**
     * Outline-first step 2 / single-page regenerate / reorder: replace
     * the whole pages JSON and status atomically in one row update.
     */
    @Query(
        "UPDATE decks SET pagesJson = :pagesJson, status = :status, " +
            "updatedAt = :now WHERE id = :id",
    )
    suspend fun updateDeckPages(
        id: Long,
        pagesJson: String,
        status: String,
        now: Long,
    ): Int

    @Query(
        "UPDATE decks SET status = :status, updatedAt = :now WHERE id = :id",
    )
    suspend fun setDeckStatus(id: Long, status: String, now: Long): Int

    /** Export / import: every row, trash included (caller filters). */
    @Query("SELECT * FROM decks ORDER BY id ASC")
    suspend fun allDecksOnce(): List<DeckEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeckWithId(deck: DeckEntity): Long

    // ==== FEED v10 BEGIN （动态页；合并时保留整块） ====
    // Live cards newest first. Deleted rows stay queryable via
    // allFeedOnce for generation dedupe / taste, but never display.

    @Query(
        "SELECT * FROM feed_cards WHERE deletedAt = 0 " +
            "ORDER BY createdAt DESC, id DESC",
    )
    fun observeFeedCards(): Flow<List<FeedCardEntity>>

    @Insert
    suspend fun insertFeedCard(card: FeedCardEntity): Long

    @Query("UPDATE feed_cards SET loved = :loved WHERE id = :id")
    suspend fun setFeedCardLoved(id: Long, loved: Boolean): Int

    @Query(
        "UPDATE feed_cards SET discussed = 1, discussedAt = :now " +
            "WHERE id = :id",
    )
    suspend fun markFeedCardDiscussed(id: Long, now: Long): Int

    /** Soft delete: row remains for dedupe/taste, card never shows. */
    @Query(
        "UPDATE feed_cards SET deletedAt = :now " +
            "WHERE id = :id AND deletedAt = 0",
    )
    suspend fun softDeleteFeedCard(id: Long, now: Long): Int

    /** Opening the feed clears the 学习舱 new-card badge. */
    @Query("UPDATE feed_cards SET seen = 1 WHERE deletedAt = 0 AND seen = 0")
    suspend fun markAllFeedCardsSeen(): Int

    /** Export / dedupe / taste: every row, soft-deleted included. */
    @Query("SELECT * FROM feed_cards ORDER BY id ASC")
    suspend fun allFeedOnce(): List<FeedCardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeedCardWithId(card: FeedCardEntity): Long

    // ==== FEED v10 END ====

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

    @Query("DELETE FROM sources")
    suspend fun deleteAllSources()

    @Query("DELETE FROM wrong_answers")
    suspend fun deleteAllWrongAnswers()

    @Query("DELETE FROM goals")
    suspend fun deleteAllGoals()

    @Query("DELETE FROM goal_tasks")
    suspend fun deleteAllGoalTasks()

    @Query("DELETE FROM growth")
    suspend fun deleteAllGrowth()

    @Query("DELETE FROM source_embeddings")
    suspend fun deleteAllEmbeddings()

    @Query("DELETE FROM long_memory")
    suspend fun deleteAllLongMemory()

    @Query("DELETE FROM concept_evidence")
    suspend fun deleteAllEvidence()

    @Query("DELETE FROM reminders")
    suspend fun deleteAllReminders()

    @Query("DELETE FROM diagnosis_records")
    suspend fun deleteAllDiagnosisRecords()

    @Query("DELETE FROM weekly_reports")
    suspend fun deleteAllWeeklyReports()

    @Query("DELETE FROM decks")
    suspend fun deleteAllDecks()

    // FEED v10: clear-all also wipes feed cards.
    @Query("DELETE FROM feed_cards")
    suspend fun deleteAllFeedCards()
}

/** DB v7: evidence aggregate per concept (Room POJO). */
data class ConceptEvidenceCount(
    val concept: String,
    val count: Int,
    val lastAt: Long,
)

/** v5: one assistant reply's token usage (Room POJO for aggregate stats). */
data class UsageRow(
    val createdAt: Long,
    val promptTokens: Int,
    val completionTokens: Int,
    val reasoningTokens: Int,
    val cacheHitTokens: Int,
    val cacheMissTokens: Int,
)
