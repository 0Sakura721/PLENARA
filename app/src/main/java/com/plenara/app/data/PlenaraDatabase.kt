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
        SourceEmbeddingEntity::class,
        LongMemoryEntity::class,
        ConceptEvidenceEntity::class,
        ReminderEntity::class,
        DiagnosisRecordEntity::class,
        WeeklyReportEntity::class,
        DeckEntity::class,
        // FEED v10: 动态页卡片表（合并时保留此行）。
        FeedCardEntity::class,
    ],
    // v10: v0.18 GOALS columns on goals + FEED feed_cards table,
    // both inside the single 9 -> 10 step (MIGRATION_9_10).
    // v11: quiz_attempts composite PK (MIGRATION_10_11).
    version = 11,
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

        /**
         * v5 -> v6: source_embeddings (hybrid retrieval vectors),
         * long_memory, concept_evidence and reminders tables.
         * Purely additive; all v5 data is preserved.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS source_embeddings (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "sourceId INTEGER NOT NULL, chunkIndex INTEGER NOT NULL, " +
                        "chunkText TEXT NOT NULL, vectorJson TEXT NOT NULL, " +
                        "model TEXT NOT NULL, createdAt INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_source_embeddings_sourceId " +
                        "ON source_embeddings (sourceId)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS long_memory (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "text TEXT NOT NULL, kind TEXT NOT NULL, " +
                        "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS concept_evidence (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "concept TEXT NOT NULL, evidence TEXT NOT NULL, " +
                        "confidence REAL NOT NULL, masteryAfter REAL NOT NULL, " +
                        "createdAt INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_concept_evidence_concept " +
                        "ON concept_evidence (concept)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS reminders (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "title TEXT NOT NULL, triggerAt INTEGER NOT NULL, " +
                        "done INTEGER NOT NULL, createdAt INTEGER NOT NULL)",
                )
            }
        }

        /**
         * v6 -> v7: learning loop. Wrong-answer conquest state columns
         * (mastered rows backfilled as conquered), concept createdAt
         * (backfilled from updatedAt), evidence kind/weight, quiz attempt
         * concept/source, plus diagnosis_records and weekly_reports
         * tables. Purely additive; all v6 data is preserved.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE wrong_answers ADD COLUMN state " +
                        "TEXT NOT NULL DEFAULT 'pending'",
                )
                db.execSQL(
                    "ALTER TABLE wrong_answers ADD COLUMN variantCount " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE wrong_answers ADD COLUMN variantCorrectCount " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE wrong_answers ADD COLUMN lastVariantAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE wrong_answers ADD COLUMN nextRetestAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE wrong_answers ADD COLUMN conqueredAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE wrong_answers ADD COLUMN lastAttemptAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                // Legacy mastered rows are already conquered; their
                // retest gets scheduled on next interaction.
                db.execSQL(
                    "UPDATE wrong_answers SET state = 'conquered', " +
                        "conqueredAt = createdAt WHERE mastered = 1",
                )
                db.execSQL(
                    "ALTER TABLE concepts ADD COLUMN createdAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "UPDATE concepts SET createdAt = updatedAt " +
                        "WHERE updatedAt > 0",
                )
                db.execSQL(
                    "ALTER TABLE concept_evidence ADD COLUMN kind " +
                        "TEXT NOT NULL DEFAULT 'model'",
                )
                db.execSQL(
                    "ALTER TABLE concept_evidence ADD COLUMN weight " +
                        "REAL NOT NULL DEFAULT 0.0",
                )
                db.execSQL("ALTER TABLE quiz_attempts ADD COLUMN concept TEXT")
                db.execSQL(
                    "ALTER TABLE quiz_attempts ADD COLUMN source " +
                        "TEXT NOT NULL DEFAULT 'quiz'",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS diagnosis_records (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "topic TEXT NOT NULL, createdAt INTEGER NOT NULL, " +
                        "questionCount INTEGER NOT NULL, " +
                        "correctCount INTEGER NOT NULL, " +
                        "masteredConceptsJson TEXT NOT NULL, " +
                        "gapConceptsJson TEXT NOT NULL, " +
                        "pathJson TEXT NOT NULL, summary TEXT NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "index_diagnosis_records_createdAt " +
                        "ON diagnosis_records (createdAt)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS weekly_reports (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "weekStartKey TEXT NOT NULL, " +
                        "weekEndKey TEXT NOT NULL, " +
                        "createdAt INTEGER NOT NULL, " +
                        "updatedAt INTEGER NOT NULL, " +
                        "statsJson TEXT NOT NULL, reportText TEXT NOT NULL, " +
                        "modelComment TEXT)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "index_weekly_reports_weekStartKey " +
                        "ON weekly_reports (weekStartKey)",
                )
            }
        }

        /**
         * v7 -> v8: trash (soft delete) + session auto-expire + draft.
         * Purely additive: deletedAt on sessions / sources /
         * wrong_answers / flashcards, autoDeleteDays + draft on
         * sessions. All v7 data is preserved and starts out live.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE sessions ADD COLUMN deletedAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE sessions ADD COLUMN autoDeleteDays " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE sessions ADD COLUMN draft " +
                        "TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE sources ADD COLUMN deletedAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE wrong_answers ADD COLUMN deletedAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE flashcards ADD COLUMN deletedAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        /**
         * v8 -> v9: decks table （讲义库）. Purely additive: one new
         * table plus its sessionId / deletedAt indices; no existing
         * table is touched and all v8 data is preserved. sessionId
         * has no foreign key on purpose (deck assets outlive their
         * origin session), so no FK clause here either.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS decks (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "title TEXT NOT NULL, sessionId INTEGER, " +
                        "status TEXT NOT NULL DEFAULT 'ready', " +
                        "outlineJson TEXT NOT NULL DEFAULT '[]', " +
                        "pagesJson TEXT NOT NULL DEFAULT '[]', " +
                        "createdAt INTEGER NOT NULL, " +
                        "updatedAt INTEGER NOT NULL, " +
                        "deletedAt INTEGER NOT NULL DEFAULT 0)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_decks_sessionId " +
                        "ON decks (sessionId)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_decks_deletedAt " +
                        "ON decks (deletedAt)",
                )
            }
        }

        // ---- v0.18 GOALS: DB v9 -> v10 (goals columns only) ----
        // Feed worker adds its own table in the same 9 -> 10 step;
        // merge by keeping both blocks inside one Migration(9, 10).
        /**
         * v9 -> v10 (GOALS part): seven additive columns on the
         * existing v3 goals table — category / notes / subtasksJson /
         * linkedConceptsJson / completedAt / xpAwarded / updatedAt.
         * No new table, no existing column touched; old goals read
         * back as 学习 category, empty checklist, still tracking.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE goals ADD COLUMN category " +
                        "TEXT NOT NULL DEFAULT '学习'",
                )
                db.execSQL(
                    "ALTER TABLE goals ADD COLUMN notes " +
                        "TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE goals ADD COLUMN subtasksJson " +
                        "TEXT NOT NULL DEFAULT '[]'",
                )
                db.execSQL(
                    "ALTER TABLE goals ADD COLUMN linkedConceptsJson " +
                        "TEXT NOT NULL DEFAULT '[]'",
                )
                db.execSQL(
                    "ALTER TABLE goals ADD COLUMN completedAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE goals ADD COLUMN xpAwarded " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE goals ADD COLUMN updatedAt " +
                        "INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "UPDATE goals SET updatedAt = createdAt " +
                        "WHERE updatedAt = 0",
                )
                // ==== FEED v10 BEGIN （动态页 feed_cards 表） ====
                // Purely additive: one new table plus createdAt /
                // deletedAt indices; no existing table is touched.
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS feed_cards (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "type TEXT NOT NULL DEFAULT 'concept', " +
                        "title TEXT NOT NULL, " +
                        "body TEXT NOT NULL DEFAULT '', " +
                        "topic TEXT NOT NULL DEFAULT '', " +
                        "why TEXT NOT NULL DEFAULT '', " +
                        "actionPrompt TEXT NOT NULL DEFAULT '', " +
                        "source TEXT NOT NULL DEFAULT 'model', " +
                        "loved INTEGER NOT NULL DEFAULT 0, " +
                        "discussed INTEGER NOT NULL DEFAULT 0, " +
                        "discussedAt INTEGER NOT NULL DEFAULT 0, " +
                        "seen INTEGER NOT NULL DEFAULT 0, " +
                        "createdAt INTEGER NOT NULL, " +
                        "deletedAt INTEGER NOT NULL DEFAULT 0)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_feed_cards_createdAt " +
                        "ON feed_cards (createdAt)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_feed_cards_deletedAt " +
                        "ON feed_cards (deletedAt)",
                )
                // ==== FEED v10 END ====
            }
        }
        // ---- end v0.18 GOALS + FEED ----

        /**
         * v10 -> v11: quiz_attempts primary key widens from
         * messageId alone to the composite identity (messageId,
         * questionIndex, contentHash) so every question in a
         * multi-question message keeps its own attempt row.
         * Table rebuild (SQLite cannot alter a PK in place):
         * create the v11 shape, copy every row with
         * questionIndex 0 / contentHash '' (legacy rows only ever
         * described the first question), drop, rename. No other
         * table references quiz_attempts, so no FK handling.
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS quiz_attempts_new (" +
                        "messageId INTEGER NOT NULL, " +
                        "selectedIndex INTEGER NOT NULL, " +
                        "correct INTEGER NOT NULL, " +
                        "createdAt INTEGER NOT NULL, " +
                        "concept TEXT, " +
                        "source TEXT NOT NULL DEFAULT 'quiz', " +
                        "questionIndex INTEGER NOT NULL DEFAULT 0, " +
                        "contentHash TEXT NOT NULL DEFAULT '', " +
                        "PRIMARY KEY(messageId, questionIndex, contentHash))",
                )
                db.execSQL(
                    "INSERT INTO quiz_attempts_new (messageId, " +
                        "selectedIndex, correct, createdAt, concept, " +
                        "source, questionIndex, contentHash) " +
                        "SELECT messageId, selectedIndex, correct, " +
                        "createdAt, concept, source, 0, '' " +
                        "FROM quiz_attempts",
                )
                db.execSQL("DROP TABLE quiz_attempts")
                db.execSQL(
                    "ALTER TABLE quiz_attempts_new " +
                        "RENAME TO quiz_attempts",
                )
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
                ).addMigrations(
                    MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                    MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
                    MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
                )
                    // Last resort only (e.g. downgrade / unknown version):
                    // the 2->3 .. 10->11 paths above preserve all data.
                    .fallbackToDestructiveMigration()
                    .build().also { instance = it }
            }
    }
}
