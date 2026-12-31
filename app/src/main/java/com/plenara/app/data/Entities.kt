package com.plenara.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val pinned: Boolean = false,
    /** Learning mode id, see SystemPrompt.MODES. */
    val mode: String = "free",
    /** Depth level 0 (入门) .. 4 (专家). */
    val depth: Int = 2,
    /** v3: multi-tutor roundtable session. */
    @ColumnInfo(defaultValue = "0") val roundtable: Boolean = false,
    /** v3: JSON array of enabled source ids, e.g. "[1,3]". */
    @ColumnInfo(defaultValue = "'[]'") val sourceIdsJson: String = "[]",
    /** v3: web search grounding enabled for this session. */
    @ColumnInfo(defaultValue = "0") val webSearch: Boolean = false,
    /** DB v5: rolling summary of older messages, null if none yet. */
    val summary: String? = null,
    /** DB v5: id of the last message folded into [summary] (0 = none). */
    @ColumnInfo(defaultValue = "0") val summaryUpToMessageId: Long = 0,
    /** DB v5: bound model-config (profile) id; null = follow the default. */
    val configId: String? = null,
    /** DB v8: soft-delete time (trash); 0 = live. */
    @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0,
    /** DB v8: auto-expire after N idle days (0 = off, 1 / 7 / 30). */
    @ColumnInfo(defaultValue = "0") val autoDeleteDays: Int = 0,
    /** DB v8: unsent composer draft for this session. */
    @ColumnInfo(defaultValue = "''") val draft: String = "",
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionId")],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    /** "user" or "assistant". */
    val role: String,
    val content: String,
    val createdAt: Long,
    /** Local file path of an attached image, if any. */
    val imagePath: String? = null,
    /** v3: roundtable tutor id for assistant messages, null for solo replies. */
    val speakerId: String? = null,
    /** v3: display name of the speaking tutor (denormalized for history). */
    val speakerName: String? = null,
    /** v3: ARGB color of the speaking tutor. */
    @ColumnInfo(defaultValue = "0") val speakerColor: Long = 0,
    /** v5: model chain-of-thought (DeepSeek reasoning_content), display only. */
    val reasoning: String? = null,
    /** v5: model id that actually produced this reply (routing transparency). */
    val modelName: String? = null,
    /** v5: token usage reported by the provider (0 = unknown). */
    @ColumnInfo(defaultValue = "0") val promptTokens: Int = 0,
    @ColumnInfo(defaultValue = "0") val completionTokens: Int = 0,
    @ColumnInfo(defaultValue = "0") val reasoningTokens: Int = 0,
    @ColumnInfo(defaultValue = "0") val cacheHitTokens: Int = 0,
    @ColumnInfo(defaultValue = "0") val cacheMissTokens: Int = 0,
    /** DB v5: JSON array of {"name","label"} tool calls made for this reply. */
    val toolCallsJson: String? = null,
    /** DB v5: local file path of an attached audio/video file, if any. */
    val attachmentPath: String? = null,
    /** DB v5: "audio" / "video" for [attachmentPath]. */
    val attachmentKind: String? = null,
)

/** One tracked concept in the local learner model. */
@Entity(tableName = "concepts")
data class ConceptEntity(
    @PrimaryKey val name: String,
    /** Estimated mastery, 0.0 (unknown) to 1.0 (solid). */
    val mastery: Double,
    val misconception: String? = null,
    val lastReviewedAt: Long = 0,
    val nextReviewAt: Long = 0,
    val updatedAt: Long = 0,
    /** v3: JSON array of related concept names, for the knowledge map. */
    @ColumnInfo(defaultValue = "'[]'") val relationsJson: String = "[]",
    /** DB v7: first tracked time (0 = unknown, weekly report falls back). */
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
)

/**
 * One spaced-repetition flashcard. Scheduling is FSRS-style (stability /
 * difficulty / retrievability); intervalDays/ease are kept for v2 data
 * compatibility and display.
 */
@Entity(tableName = "flashcards")
data class FlashcardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val front: String,
    val back: String,
    val concept: String? = null,
    val createdAt: Long,
    val nextReviewAt: Long,
    val intervalDays: Double = 1.0,
    val ease: Double = 2.5,
    val repetitions: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAt: Long = 0,
    /** v3 FSRS: memory stability in days (0 = new card). */
    @ColumnInfo(defaultValue = "0.0") val stability: Double = 0.0,
    /** v3 FSRS: difficulty 1 (easy) .. 10 (hard). */
    @ColumnInfo(defaultValue = "5.0") val difficulty: Double = 5.0,
    /** v3 FSRS state: 0 new, 1 review, 2 relearning. */
    @ColumnInfo(defaultValue = "0") val fsrsState: Int = 0,
    /** DB v8: soft-delete time (trash); 0 = live. */
    @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0,
)

/** Checked-step state of a plenara-plan block, keyed by its message. */
@Entity(tableName = "plan_states")
data class PlanStateEntity(
    @PrimaryKey val messageId: Long,
    /** JSON array of checked step indices, e.g. "[0,2]". */
    val checkedJson: String = "[]",
)

/** The learner's answer to one question of a plenara-quiz block. */
@Entity(
    tableName = "quiz_attempts",
    primaryKeys = ["messageId", "questionIndex", "contentHash"],
)
data class QuizAttemptEntity(
    val messageId: Long,
    val selectedIndex: Int,
    val correct: Boolean,
    val createdAt: Long,
    /** DB v7: concept this attempt tested, for evidence/weekly stats. */
    val concept: String? = null,
    /** DB v7: "quiz" / "diagnosis" / "variant". */
    @ColumnInfo(defaultValue = "'quiz'") val source: String = "quiz",
    /**
     * DB v11 composite identity (messageId + questionIndex +
     * contentHash, mirroring agent.QuizIdentity) so every question
     * in a multi-question message records its own attempt row.
     * Legacy rows migrated from v10 keep questionIndex 0 and an
     * empty contentHash. Declared last so existing positional
     * constructions keep their meaning.
     */
    @ColumnInfo(defaultValue = "0") val questionIndex: Int = 0,
    @ColumnInfo(defaultValue = "''") val contentHash: String = "",
)

/** v3: a user-supplied source document for grounded answers （资料库）. */
@Entity(tableName = "sources")
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** "文件" / "粘贴" / "会话". */
    val origin: String = "粘贴",
    /** DB v8: soft-delete time (trash); 0 = live. */
    @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0,
)

/**
 * DB v7 错题攻克状态：待攻克 / 变式中 / 已攻克 / 复测中。
 * 取值存 wrong_answers.state，状态机见 agent.WrongConquest。
 */
object WrongStates {
    const val PENDING = "pending"
    const val VARIANT = "variant"
    const val CONQUERED = "conquered"
    const val RETESTING = "retesting"

    val ALL: List<String> = listOf(PENDING, VARIANT, CONQUERED, RETESTING)

    fun label(state: String): String = when (state) {
        VARIANT -> "变式中"
        CONQUERED -> "已攻克"
        RETESTING -> "复测中"
        else -> "待攻克"
    }
}

/**
 * 有效状态：已攻克但复测到期时显示为复测中（派生，不必写库）；
 * 旧代码只写 mastered 时也认作已攻克，保证迁移期兼容。
 */
fun WrongAnswerEntity.effectiveWrongState(
    now: Long = System.currentTimeMillis(),
): String = when {
    state == WrongStates.CONQUERED && nextRetestAt in 1..now ->
        WrongStates.RETESTING
    state in WrongStates.ALL && state != WrongStates.PENDING -> state
    mastered -> WrongStates.CONQUERED
    else -> WrongStates.PENDING
}

/** v3: one wrong quiz answer collected into the 错题本. */
@Entity(tableName = "wrong_answers")
data class WrongAnswerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val question: String,
    /** JSON array of option strings. */
    val optionsJson: String,
    val selectedIndex: Int,
    val answerIndex: Int,
    val explanation: String = "",
    val concept: String? = null,
    val createdAt: Long,
    /** Kept in sync with state == conquered for legacy stats/exports. */
    val mastered: Boolean = false,
    val redoCount: Int = 0,
    /** DB v7: one of [WrongStates]. */
    @ColumnInfo(defaultValue = "'pending'")
    val state: String = WrongStates.PENDING,
    /** DB v7: variant/retest attempts so far. */
    @ColumnInfo(defaultValue = "0") val variantCount: Int = 0,
    /** DB v7: variant/retest attempts answered correctly. */
    @ColumnInfo(defaultValue = "0") val variantCorrectCount: Int = 0,
    /** DB v7: last variant generated/answered time, 0 = never. */
    @ColumnInfo(defaultValue = "0") val lastVariantAt: Long = 0,
    /** DB v7: scheduled retest time after conquering, 0 = none. */
    @ColumnInfo(defaultValue = "0") val nextRetestAt: Long = 0,
    /** DB v7: when last conquered, 0 = never (weekly report counts). */
    @ColumnInfo(defaultValue = "0") val conqueredAt: Long = 0,
    /** DB v7: last redo/variant attempt time, 0 = never. */
    @ColumnInfo(defaultValue = "0") val lastAttemptAt: Long = 0,
    /** DB v8: soft-delete time (trash); 0 = live. */
    @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0,
)

/** v3: a learning goal with a deadline and daily time budget. */
@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Deadline epoch millis, 0 = none. */
    val deadlineAt: Long = 0,
    val dailyMinutes: Int = 20,
    val createdAt: Long,
    val archived: Boolean = false,
    // ---- v0.18 GOALS (DB v10, additive columns only) ----
    /** 学习 / 考试 / 技能 / 习惯 / 兴趣 / 其他，见 agent.Goals。 */
    @ColumnInfo(defaultValue = "'学习'") val category: String = "学习",
    /** Free-form notes shown on the goal detail page. */
    @ColumnInfo(defaultValue = "''") val notes: String = "",
    /** JSON array of {"id","title","done","xpAwarded","doneAt"}. */
    @ColumnInfo(defaultValue = "'[]'") val subtasksJson: String = "[]",
    /** JSON array of linked concept names (tracked or free text). */
    @ColumnInfo(defaultValue = "'[]'")
    val linkedConceptsJson: String = "[]",
    /** Completion time; 0 = still tracking. Distinct from archived. */
    @ColumnInfo(defaultValue = "0") val completedAt: Long = 0,
    /** Goal-completion XP already granted (reopen cannot re-farm). */
    @ColumnInfo(defaultValue = "0") val xpAwarded: Boolean = false,
    /** Last edit time; 0 for pre-v10 rows. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
    // ---- end v0.18 GOALS ----
)

/** v3: one dated task belonging to a goal (shown on 今日）. */
@Entity(tableName = "goal_tasks")
data class GoalTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    val title: String,
    /** Local date key "yyyy-MM-dd". */
    val dateKey: String,
    val done: Boolean = false,
    val xpAwarded: Boolean = false,
    val createdAt: Long,
)

/** v3: singleton growth state (XP / streak / badges), id always 1. */
@Entity(tableName = "growth")
data class GrowthEntity(
    @PrimaryKey val id: Int = 1,
    val xp: Int = 0,
    val streakDays: Int = 0,
    /** Streak-freeze cards （补签卡）. */
    val freezeCount: Int = 1,
    /** Last active local date key "yyyy-MM-dd", empty if never. */
    val lastActiveDateKey: String = "",
    /** JSON object: badgeId -> unlock epoch millis. */
    val badgesJson: String = "{}",
    val totalQuizCorrect: Int = 0,
    val totalReviews: Int = 0,
    val totalTasksDone: Int = 0,
)

/**
 * DB v6: one embedded chunk of a source document, for hybrid
 * (vector + keyword) retrieval. [vectorJson] is a JSON float array.
 */
@Entity(
    tableName = "source_embeddings",
    indices = [Index("sourceId")],
)
data class SourceEmbeddingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val chunkIndex: Int,
    val chunkText: String,
    /** JSON array of floats, e.g. "[0.12,-0.03,...]". */
    val vectorJson: String,
    /** Embedding model id that produced [vectorJson]. */
    val model: String,
    val createdAt: Long,
)

/** DB v6: one long-term memory note about the learner. */
@Entity(tableName = "long_memory")
data class LongMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    /** Memory kind, e.g. "preference" / "goal" / "fact" (free-form). */
    val kind: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * DB v6: one piece of evidence behind a concept's mastery estimate
 * (what the learner did, how confident it is, mastery after applying it).
 */
@Entity(
    tableName = "concept_evidence",
    indices = [Index("concept")],
)
data class ConceptEvidenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val concept: String,
    val evidence: String,
    /** Confidence of this evidence, 0.0..1.0. */
    val confidence: Double,
    /** Concept mastery (0.0..1.0) after this evidence was applied. */
    val masteryAfter: Double,
    val createdAt: Long,
    /**
     * DB v7: evidence source id, see agent.MasteryEvidenceKind
     * (quiz / variant / diagnosis / review / model / manual).
     */
    @ColumnInfo(defaultValue = "'model'") val kind: String = "model",
    /** DB v7: calibration weight actually applied (0 = legacy row). */
    @ColumnInfo(defaultValue = "0.0") val weight: Double = 0.0,
)

/** DB v6: one user/model-created reminder. */
@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Trigger time, epoch millis. */
    val triggerAt: Long,
    val done: Boolean = false,
    val createdAt: Long,
)

/**
 * DB v7: one completed 入门诊断 record (topic, verdicts, learning path).
 * Concept lists and path steps are JSON, shapes owned by agent.Diagnosis.
 */
@Entity(
    tableName = "diagnosis_records",
    indices = [Index("createdAt")],
)
data class DiagnosisRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val topic: String,
    val createdAt: Long,
    val questionCount: Int,
    val correctCount: Int,
    /** JSON array of mastered concept names. */
    val masteredConceptsJson: String,
    /** JSON array of gap + shaky concept names. */
    val gapConceptsJson: String,
    /** JSON array of {"concept","action","reason"} path steps. */
    val pathJson: String,
    val summary: String,
)

/**
 * DB v7: cached weekly report, one row per natural week (Monday key).
 * Regenerating the same week replaces the row via the unique index.
 */
@Entity(
    tableName = "weekly_reports",
    indices = [Index(value = ["weekStartKey"], unique = true)],
)
data class WeeklyReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Monday date key "yyyy-MM-dd". */
    val weekStartKey: String,
    /** Sunday date key "yyyy-MM-dd". */
    val weekEndKey: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** JSON stats snapshot, shape owned by agent.WeeklyReports. */
    val statsJson: String,
    /** Locally generated report body (Markdown). */
    val reportText: String,
    /** Optional model commentary; null = pure local report. */
    val modelComment: String? = null,
)

/**
 * DB v9 讲义生成状态（大纲先行）：先落大纲、再逐页填充。
 * 取值存 decks.status。
 */
object DeckStatus {
    /** 只有大纲，页面尚未生成。 */
    const val OUTLINE = "outline"

    /** 页面生成中（pagesJson 可能只填了一部分）。 */
    const val GENERATING = "generating"

    /** 页面已生成完，可直接打开。 */
    const val READY = "ready"

    /** 生成失败；outlineJson 保留，可按大纲重试。 */
    const val FAILED = "failed"

    val ALL: List<String> = listOf(OUTLINE, GENERATING, READY, FAILED)

    fun label(status: String): String = when (status) {
        OUTLINE -> "大纲待生成"
        GENERATING -> "生成中"
        FAILED -> "生成失败"
        else -> "已就绪"
    }
}

/**
 * DB v9: one saved slide deck （讲义资产）, independent of the chat
 * message that produced it. Outline-first generation writes
 * [outlineJson] with status=outline, then fills [pagesJson] page by
 * page (status generating -> ready), so a deck survives interruption
 * and single pages can be regenerated / reordered without redoing
 * the whole deck.
 *
 * [outlineJson]: JSON array of {"title","goal"} (goal optional).
 * [pagesJson]: JSON array of {"title","body","note"}, the same slide
 * shape as a plenara-deck block, so existing deck rendering / export
 * code can consume it unchanged.
 *
 * [sessionId] is provenance only, deliberately NOT a foreign key:
 * deleting (or trashing) the origin session must not destroy the
 * deck asset. Null = created outside a session.
 */
@Entity(
    tableName = "decks",
    indices = [Index("sessionId"), Index("deletedAt")],
)
data class DeckEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Origin session id, provenance only (no FK); null = standalone. */
    val sessionId: Long? = null,
    /** One of [DeckStatus]. */
    @ColumnInfo(defaultValue = "'ready'")
    val status: String = DeckStatus.READY,
    /** JSON array of {"title","goal"} outline entries. */
    @ColumnInfo(defaultValue = "'[]'") val outlineJson: String = "[]",
    /** JSON array of {"title","body","note"} pages (plenara-deck shape). */
    @ColumnInfo(defaultValue = "'[]'") val pagesJson: String = "[]",
    val createdAt: Long,
    val updatedAt: Long,
    /** DB v9: soft-delete time (trash); 0 = live. */
    @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0,
)

// ==== FEED v10 BEGIN (动态页；与目标页并行开发，合并时保留整块) ====

/**
 * DB v10: one 动态 (Feed) card, written fresh by the model from the
 * learner's brief + local learning data, or assembled locally from
 * due review / wrong book when no model is configured ([source]
 * tells which; UI labels local cards 「本地生成」).
 *
 * Delete is a soft delete ([deletedAt]): the row stays so its
 * title/topic keep participating in generation dedupe and its type
 * counts as a taste signal, but it never shows again and is excluded
 * from export. [seen] drives the 学习舱 entry new-card badge;
 * opening the feed marks everything seen.
 *
 * [type] is one of agent.FeedCardTypes ids; [actionPrompt] is what
 * 「立即开始」 sends to 问老师 (blank = synthesized by type).
 */
@Entity(
    tableName = "feed_cards",
    indices = [Index("createdAt"), Index("deletedAt")],
)
data class FeedCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** agent.FeedCardTypes id, e.g. "daily_quiz". */
    @ColumnInfo(defaultValue = "'concept'") val type: String = "concept",
    val title: String,
    @ColumnInfo(defaultValue = "''") val body: String = "",
    /** Topic/concept name for dedupe + taste; may be blank. */
    @ColumnInfo(defaultValue = "''") val topic: String = "",
    /** Why this card, why now （为什么推这张）. */
    @ColumnInfo(defaultValue = "''") val why: String = "",
    /** Prompt sent to 问老师 on 「立即开始」; blank = by type. */
    @ColumnInfo(defaultValue = "''") val actionPrompt: String = "",
    /** "model" (model-written) / "local" (local-data fallback). */
    @ColumnInfo(defaultValue = "'model'") val source: String = "model",
    @ColumnInfo(defaultValue = "0") val loved: Boolean = false,
    /** Taken into 问老师 via 讨论 (taste signal). */
    @ColumnInfo(defaultValue = "0") val discussed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val discussedAt: Long = 0,
    /** Seen in the feed; unseen live cards count as the entry badge. */
    @ColumnInfo(defaultValue = "0") val seen: Boolean = false,
    val createdAt: Long,
    /** Soft-delete time; 0 = live. Deleted rows feed dedupe/taste. */
    @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0,
)

// ==== FEED v10 END ====
