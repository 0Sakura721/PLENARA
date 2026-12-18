package com.plenara.app.data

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
)

/** One spaced-repetition flashcard (SM-2 style scheduling). */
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
)

/** Checked-step state of a plenara-plan block, keyed by its message. */
@Entity(tableName = "plan_states")
data class PlanStateEntity(
    @PrimaryKey val messageId: Long,
    /** JSON array of checked step indices, e.g. "[0,2]". */
    val checkedJson: String = "[]",
)

/** The learner's answer to a plenara-quiz block, keyed by its message. */
@Entity(tableName = "quiz_attempts")
data class QuizAttemptEntity(
    @PrimaryKey val messageId: Long,
    val selectedIndex: Int,
    val correct: Boolean,
    val createdAt: Long,
)
