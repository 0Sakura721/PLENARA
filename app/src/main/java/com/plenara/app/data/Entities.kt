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
