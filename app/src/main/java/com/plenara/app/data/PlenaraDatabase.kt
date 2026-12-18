package com.plenara.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SessionEntity::class,
        MessageEntity::class,
        ConceptEntity::class,
        FlashcardEntity::class,
        PlanStateEntity::class,
        QuizAttemptEntity::class,
        SourceEntity::class,
        WrongAnswerEntity::class,
        GoalEntity::class,
        GoalTaskEntity::class,
        GrowthEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class PlenaraDatabase : RoomDatabase() {
    abstract fun dao(): PlenaraDao

    companion object {
        /**
         * v2 -> v3: roundtable/source/web columns on sessions, speaker
         * columns on messages, concept relations, FSRS columns on
         * flashcards, plus sources / wrong_answers / goals / goal_tasks /
         * growth tables. All v2 data is preserved.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE sessions ADD COLUMN roundtable INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE sessions ADD COLUMN sourceIdsJson TEXT NOT NULL DEFAULT '[]'",
                )
                db.execSQL(
                    "ALTER TABLE sessions ADD COLUMN webSearch INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL("ALTER TABLE messages ADD COLUMN speakerId TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN speakerName TEXT")
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN speakerColor INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE concepts ADD COLUMN relationsJson TEXT NOT NULL DEFAULT '[]'",
                )
                db.execSQL(
                    "ALTER TABLE flashcards ADD COLUMN stability REAL NOT NULL DEFAULT 0.0",
                )
                db.execSQL(
                    "ALTER TABLE flashcards ADD COLUMN difficulty REAL NOT NULL DEFAULT 5.0",
                )
                db.execSQL(
                    "ALTER TABLE flashcards ADD COLUMN fsrsState INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS sources (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "title TEXT NOT NULL, content TEXT NOT NULL, " +
                        "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, " +
                        "origin TEXT NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS wrong_answers (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "question TEXT NOT NULL, optionsJson TEXT NOT NULL, " +
                        "selectedIndex INTEGER NOT NULL, answerIndex INTEGER NOT NULL, " +
                        "explanation TEXT NOT NULL, concept TEXT, " +
                        "createdAt INTEGER NOT NULL, mastered INTEGER NOT NULL, " +
                        "redoCount INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS goals (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "title TEXT NOT NULL, deadlineAt INTEGER NOT NULL, " +
                        "dailyMinutes INTEGER NOT NULL, createdAt INTEGER NOT NULL, " +
                        "archived INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS goal_tasks (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "goalId INTEGER NOT NULL, title TEXT NOT NULL, " +
                        "dateKey TEXT NOT NULL, done INTEGER NOT NULL, " +
                        "xpAwarded INTEGER NOT NULL, createdAt INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS growth (" +
                        "id INTEGER NOT NULL, xp INTEGER NOT NULL, " +
                        "streakDays INTEGER NOT NULL, freezeCount INTEGER NOT NULL, " +
                        "lastActiveDateKey TEXT NOT NULL, badgesJson TEXT NOT NULL, " +
                        "totalQuizCorrect INTEGER NOT NULL, " +
                        "totalReviews INTEGER NOT NULL, " +
                        "totalTasksDone INTEGER NOT NULL, PRIMARY KEY(id))",
                )
            }
        }

        /**
         * v3 -> v4: DeepSeek reasoning / answering-model / token-usage
         * columns on messages. All v3 data is preserved; old messages
         * simply have no reasoning or usage recorded.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN reasoning TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN modelName TEXT")
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN promptTokens INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN completionTokens INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN reasoningTokens INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN cacheHitTokens INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN cacheMissTokens INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        /**
         * v4 -> v5: conversation summary + bound model config on
         * sessions; tool-call record + audio/video attachment on
         * messages. All v4 data is preserved.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN summary TEXT")
                db.execSQL(
                    "ALTER TABLE sessions ADD COLUMN summaryUpToMessageId " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL("ALTER TABLE sessions ADD COLUMN configId TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN toolCallsJson TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentPath TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentKind TEXT")
            }
        }

        @Volatile
        private var instance: PlenaraDatabase? = null

        fun get(context: Context): PlenaraDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PlenaraDatabase::class.java,
                    "plenara.db",
                ).addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    // Last resort only (e.g. downgrade / unknown version):
                    // the 2->3, 3->4 and 4->5 paths above preserve all data.
                    .fallbackToDestructiveMigration()
                    .build().also { instance = it }
            }
    }
}
