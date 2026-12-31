package com.plenara.app.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Room 迁移链（PlenaraDatabase.MIGRATION_*）直测：手工建旧版本表结构 +
 * 旧数据，跑 migrate() 后断言新列默认值与旧数据保留。
 *
 * 不用 room-testing 的 MigrationTestHelper（依赖未必引入），改用 Room
 * 运行时自带的 sqlite-framework SupportSQLiteOpenHelper 建内存库，
 * migrate() 本身只吃 SupportSQLiteDatabase，与生产路径一致。
 * 注意：这里只建迁移触及的表；未触及的表不建（迁移不引用它们）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationRobolectricTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun openDb(version: Int): SupportSQLiteOpenHelper {
        val callback = object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onCreate(db: SupportSQLiteDatabase) = Unit
            override fun onUpgrade(
                db: SupportSQLiteDatabase,
                oldVersion: Int,
                newVersion: Int,
            ) = Unit
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null) // 内存库
            .callback(callback)
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config)
    }

    private fun SupportSQLiteDatabase.queryStrings(sql: String): List<String?> =
        query(sql).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(if (cursor.isNull(0)) null else cursor.getString(0))
                }
            }
        }

    private fun SupportSQLiteDatabase.queryLong(sql: String): Long =
        query(sql).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getLong(0)
        }

    private fun SupportSQLiteDatabase.tableNames(): Set<String> =
        queryStrings(
            "SELECT name FROM sqlite_master WHERE type='table'",
        ).filterNotNull().toSet()

    private fun SupportSQLiteDatabase.indexNames(): Set<String> =
        queryStrings(
            "SELECT name FROM sqlite_master WHERE type='index'",
        ).filterNotNull().toSet()

    /** v7 的四张软删表（列取自 Entities 去掉 v8 新增列）。 */
    private fun createV7TrashTables(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE sessions (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "title TEXT NOT NULL, createdAt INTEGER NOT NULL, " +
                "updatedAt INTEGER NOT NULL, pinned INTEGER NOT NULL, " +
                "mode TEXT NOT NULL, depth INTEGER NOT NULL, " +
                "roundtable INTEGER NOT NULL DEFAULT 0, " +
                "sourceIdsJson TEXT NOT NULL DEFAULT '[]', " +
                "webSearch INTEGER NOT NULL DEFAULT 0, summary TEXT, " +
                "summaryUpToMessageId INTEGER NOT NULL DEFAULT 0, " +
                "configId TEXT)",
        )
        db.execSQL(
            "CREATE TABLE sources (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "title TEXT NOT NULL, content TEXT NOT NULL, " +
                "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, " +
                "origin TEXT NOT NULL)",
        )
        db.execSQL(
            "CREATE TABLE wrong_answers (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "question TEXT NOT NULL, optionsJson TEXT NOT NULL, " +
                "selectedIndex INTEGER NOT NULL, answerIndex INTEGER NOT NULL, " +
                "explanation TEXT NOT NULL, concept TEXT, " +
                "createdAt INTEGER NOT NULL, mastered INTEGER NOT NULL, " +
                "redoCount INTEGER NOT NULL, " +
                "state TEXT NOT NULL DEFAULT 'pending', " +
                "variantCount INTEGER NOT NULL DEFAULT 0, " +
                "variantCorrectCount INTEGER NOT NULL DEFAULT 0, " +
                "lastVariantAt INTEGER NOT NULL DEFAULT 0, " +
                "nextRetestAt INTEGER NOT NULL DEFAULT 0, " +
                "conqueredAt INTEGER NOT NULL DEFAULT 0, " +
                "lastAttemptAt INTEGER NOT NULL DEFAULT 0)",
        )
        db.execSQL(
            "CREATE TABLE flashcards (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "front TEXT NOT NULL, back TEXT NOT NULL, concept TEXT, " +
                "createdAt INTEGER NOT NULL, nextReviewAt INTEGER NOT NULL, " +
                "intervalDays REAL NOT NULL, ease REAL NOT NULL, " +
                "repetitions INTEGER NOT NULL, lapses INTEGER NOT NULL, " +
                "lastReviewedAt INTEGER NOT NULL, " +
                "stability REAL NOT NULL DEFAULT 0.0, " +
                "difficulty REAL NOT NULL DEFAULT 5.0, " +
                "fsrsState INTEGER NOT NULL DEFAULT 0)",
        )
    }

    @Test
    fun migration7to8AddsTrashDraftAutoDeleteWithDefaults() {
        val helper = openDb(7)
        try {
            val db = helper.writableDatabase
            createV7TrashTables(db)
            db.execSQL(
                "INSERT INTO sessions (id, title, createdAt, updatedAt, pinned, " +
                    "mode, depth, summary, configId) VALUES " +
                    "(1, '旧会话', 1000, 2000, 1, 'free', 2, '摘要', 'cfg1')",
            )
            db.execSQL(
                "INSERT INTO sources (id, title, content, createdAt, updatedAt, origin) " +
                    "VALUES (1, '旧资料', '正文', 1000, 2000, '粘贴')",
            )
            db.execSQL(
                "INSERT INTO wrong_answers (id, question, optionsJson, selectedIndex, " +
                    "answerIndex, explanation, concept, createdAt, mastered, redoCount, " +
                    "state, conqueredAt) VALUES " +
                    "(1, '旧错题', '[\"A\"]', 0, 1, '解析', '函数', 3000, 1, 2, " +
                    "'conquered', 4000)",
            )
            db.execSQL(
                "INSERT INTO flashcards (id, front, back, concept, createdAt, " +
                    "nextReviewAt, intervalDays, ease, repetitions, lapses, " +
                    "lastReviewedAt, stability, difficulty, fsrsState) VALUES " +
                    "(1, '旧卡', '背面', '函数', 1000, 5000, 3.0, 2.5, 2, 0, 1500, " +
                    "3.0, 5.0, 1)",
            )

            PlenaraDatabase.MIGRATION_7_8.migrate(db)

            // 新列默认值：全部活行、无自动过期、空草稿。
            assertEquals(0L, db.queryLong("SELECT deletedAt FROM sessions WHERE id=1"))
            assertEquals(0L, db.queryLong("SELECT autoDeleteDays FROM sessions WHERE id=1"))
            assertEquals("", db.queryStrings("SELECT draft FROM sessions WHERE id=1").single())
            assertEquals(0L, db.queryLong("SELECT deletedAt FROM sources WHERE id=1"))
            assertEquals(0L, db.queryLong("SELECT deletedAt FROM wrong_answers WHERE id=1"))
            assertEquals(0L, db.queryLong("SELECT deletedAt FROM flashcards WHERE id=1"))

            // 旧数据原样保留。
            assertEquals("旧会话", db.queryStrings("SELECT title FROM sessions").single())
            assertEquals("摘要", db.queryStrings("SELECT summary FROM sessions").single())
            assertEquals("cfg1", db.queryStrings("SELECT configId FROM sessions").single())
            assertEquals(1L, db.queryLong("SELECT pinned FROM sessions"))
            assertEquals("正文", db.queryStrings("SELECT content FROM sources").single())
            assertEquals(
                "conquered",
                db.queryStrings("SELECT state FROM wrong_answers").single(),
            )
            assertEquals(4000L, db.queryLong("SELECT conqueredAt FROM wrong_answers"))
            assertEquals("旧卡", db.queryStrings("SELECT front FROM flashcards").single())

            // 新列可写（草稿/软删的实际用法）。
            db.execSQL("UPDATE sessions SET draft='草稿', deletedAt=9000 WHERE id=1")
            assertEquals("草稿", db.queryStrings("SELECT draft FROM sessions").single())
            assertEquals(9000L, db.queryLong("SELECT deletedAt FROM sessions"))
        } finally {
            helper.close()
        }
    }

    @Test
    fun migration6to7BackfillsConqueredAndCreatedAt() {
        val helper = openDb(6)
        try {
            val db = helper.writableDatabase
            // v6 结构：wrong_answers/concepts/concept_evidence/quiz_attempts
            // 均无 v7 列。
            db.execSQL(
                "CREATE TABLE wrong_answers (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "question TEXT NOT NULL, optionsJson TEXT NOT NULL, " +
                    "selectedIndex INTEGER NOT NULL, answerIndex INTEGER NOT NULL, " +
                    "explanation TEXT NOT NULL, concept TEXT, " +
                    "createdAt INTEGER NOT NULL, mastered INTEGER NOT NULL, " +
                    "redoCount INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE concepts (" +
                    "name TEXT NOT NULL PRIMARY KEY, mastery REAL NOT NULL, " +
                    "misconception TEXT, lastReviewedAt INTEGER NOT NULL, " +
                    "nextReviewAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, " +
                    "relationsJson TEXT NOT NULL DEFAULT '[]')",
            )
            db.execSQL(
                "CREATE TABLE concept_evidence (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "concept TEXT NOT NULL, evidence TEXT NOT NULL, " +
                    "confidence REAL NOT NULL, masteryAfter REAL NOT NULL, " +
                    "createdAt INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE quiz_attempts (" +
                    "messageId INTEGER NOT NULL PRIMARY KEY, " +
                    "selectedIndex INTEGER NOT NULL, correct INTEGER NOT NULL, " +
                    "createdAt INTEGER NOT NULL)",
            )
            db.execSQL(
                "INSERT INTO wrong_answers VALUES " +
                    "(1, '已掌握题', '[]', 0, 1, '', '函数', 3000, 1, 1)",
            )
            db.execSQL(
                "INSERT INTO wrong_answers VALUES " +
                    "(2, '未掌握题', '[]', 0, 1, '', '极限', 3500, 0, 0)",
            )
            db.execSQL(
                "INSERT INTO concepts VALUES ('函数', 0.8, NULL, 1000, 2000, 2500, '[]')",
            )
            db.execSQL(
                "INSERT INTO concept_evidence VALUES (1, '函数', '答对', 0.9, 0.8, 2600)",
            )
            db.execSQL("INSERT INTO quiz_attempts VALUES (10, 1, 1, 2700)")

            PlenaraDatabase.MIGRATION_6_7.migrate(db)

            // mastered=1 回填 conquered + conqueredAt=createdAt；其余 pending。
            assertEquals(
                "conquered",
                db.queryStrings("SELECT state FROM wrong_answers WHERE id=1").single(),
            )
            assertEquals(
                3000L,
                db.queryLong("SELECT conqueredAt FROM wrong_answers WHERE id=1"),
            )
            assertEquals(
                "pending",
                db.queryStrings("SELECT state FROM wrong_answers WHERE id=2").single(),
            )
            assertEquals(
                0L,
                db.queryLong("SELECT variantCount FROM wrong_answers WHERE id=2"),
            )
            assertEquals(
                0L,
                db.queryLong("SELECT nextRetestAt FROM wrong_answers WHERE id=1"),
            )
            // concepts.createdAt 由 updatedAt 回填。
            assertEquals(2500L, db.queryLong("SELECT createdAt FROM concepts"))
            // 证据 kind/weight 默认 model/0.0。
            assertEquals(
                "model",
                db.queryStrings("SELECT kind FROM concept_evidence").single(),
            )
            assertEquals(
                0L,
                db.queryLong("SELECT CAST(weight AS INTEGER) FROM concept_evidence"),
            )
            // quiz_attempts concept 可空、source 默认 quiz。
            assertNull(db.queryStrings("SELECT concept FROM quiz_attempts").single())
            assertEquals(
                "quiz",
                db.queryStrings("SELECT source FROM quiz_attempts").single(),
            )
            // 新表 + 索引（含 weekly_reports 唯一索引）建成且可写。
            assertTrue("diagnosis_records" in db.tableNames())
            assertTrue("weekly_reports" in db.tableNames())
            assertTrue("index_diagnosis_records_createdAt" in db.indexNames())
            assertTrue("index_weekly_reports_weekStartKey" in db.indexNames())
            db.execSQL(
                "INSERT INTO weekly_reports (weekStartKey, weekEndKey, createdAt, " +
                    "updatedAt, statsJson, reportText, modelComment) VALUES " +
                    "('2026-12-14', '2026-12-20', 1, 1, '{}', '周报', NULL)",
            )
            assertEquals(1L, db.queryLong("SELECT COUNT(*) FROM weekly_reports"))
        } finally {
            helper.close()
        }
    }

    @Test
    fun migration5to6CreatesEmbeddingMemoryEvidenceReminderTables() {
        val helper = openDb(5)
        try {
            val db = helper.writableDatabase
            PlenaraDatabase.MIGRATION_5_6.migrate(db)

            val tables = db.tableNames()
            assertTrue("source_embeddings" in tables)
            assertTrue("long_memory" in tables)
            assertTrue("concept_evidence" in tables)
            assertTrue("reminders" in tables)
            assertTrue("index_source_embeddings_sourceId" in db.indexNames())
            assertTrue("index_concept_evidence_concept" in db.indexNames())

            db.execSQL(
                "INSERT INTO source_embeddings (sourceId, chunkIndex, chunkText, " +
                    "vectorJson, model, createdAt) VALUES (1, 0, '块', '[0.1]', 'm', 100)",
            )
            db.execSQL(
                "INSERT INTO long_memory (text, kind, createdAt, updatedAt) " +
                    "VALUES ('喜欢例子', 'preference', 100, 100)",
            )
            db.execSQL(
                "INSERT INTO reminders (title, triggerAt, done, createdAt) " +
                    "VALUES ('复习', 9999, 0, 100)",
            )
            assertEquals(1L, db.queryLong("SELECT COUNT(*) FROM source_embeddings"))
            assertEquals(
                "喜欢例子",
                db.queryStrings("SELECT text FROM long_memory").single(),
            )
            assertEquals(9999L, db.queryLong("SELECT triggerAt FROM reminders"))
        } finally {
            helper.close()
        }
    }

    @Test
    fun migrationChain5to8PreservesData() {
        val helper = openDb(5)
        try {
            val db = helper.writableDatabase
            db.execSQL(
                "CREATE TABLE sessions (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "title TEXT NOT NULL, createdAt INTEGER NOT NULL, " +
                    "updatedAt INTEGER NOT NULL, pinned INTEGER NOT NULL, " +
                    "mode TEXT NOT NULL, depth INTEGER NOT NULL, " +
                    "roundtable INTEGER NOT NULL DEFAULT 0, " +
                    "sourceIdsJson TEXT NOT NULL DEFAULT '[]', " +
                    "webSearch INTEGER NOT NULL DEFAULT 0, summary TEXT, " +
                    "summaryUpToMessageId INTEGER NOT NULL DEFAULT 0, " +
                    "configId TEXT)",
            )
            db.execSQL(
                "CREATE TABLE sources (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "title TEXT NOT NULL, content TEXT NOT NULL, " +
                    "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, " +
                    "origin TEXT NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE wrong_answers (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "question TEXT NOT NULL, optionsJson TEXT NOT NULL, " +
                    "selectedIndex INTEGER NOT NULL, answerIndex INTEGER NOT NULL, " +
                    "explanation TEXT NOT NULL, concept TEXT, " +
                    "createdAt INTEGER NOT NULL, mastered INTEGER NOT NULL, " +
                    "redoCount INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE flashcards (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "front TEXT NOT NULL, back TEXT NOT NULL, concept TEXT, " +
                    "createdAt INTEGER NOT NULL, nextReviewAt INTEGER NOT NULL, " +
                    "intervalDays REAL NOT NULL, ease REAL NOT NULL, " +
                    "repetitions INTEGER NOT NULL, lapses INTEGER NOT NULL, " +
                    "lastReviewedAt INTEGER NOT NULL, " +
                    "stability REAL NOT NULL DEFAULT 0.0, " +
                    "difficulty REAL NOT NULL DEFAULT 5.0, " +
                    "fsrsState INTEGER NOT NULL DEFAULT 0)",
            )
            db.execSQL(
                "CREATE TABLE concepts (" +
                    "name TEXT NOT NULL PRIMARY KEY, mastery REAL NOT NULL, " +
                    "misconception TEXT, lastReviewedAt INTEGER NOT NULL, " +
                    "nextReviewAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, " +
                    "relationsJson TEXT NOT NULL DEFAULT '[]')",
            )
            db.execSQL(
                "CREATE TABLE quiz_attempts (" +
                    "messageId INTEGER NOT NULL PRIMARY KEY, " +
                    "selectedIndex INTEGER NOT NULL, correct INTEGER NOT NULL, " +
                    "createdAt INTEGER NOT NULL)",
            )
            db.execSQL(
                "INSERT INTO sessions (id, title, createdAt, updatedAt, pinned, mode, depth) " +
                    "VALUES (1, 'v5会话', 1000, 2000, 0, 'free', 2)",
            )
            db.execSQL(
                "INSERT INTO wrong_answers VALUES (1, 'v5错题', '[]', 0, 1, '', NULL, 3000, 1, 0)",
            )
            db.execSQL(
                "INSERT INTO concepts VALUES ('函数', 0.5, NULL, 0, 0, 2500, '[]')",
            )

            PlenaraDatabase.MIGRATION_5_6.migrate(db)
            PlenaraDatabase.MIGRATION_6_7.migrate(db)
            PlenaraDatabase.MIGRATION_7_8.migrate(db)

            assertEquals("v5会话", db.queryStrings("SELECT title FROM sessions").single())
            assertEquals(0L, db.queryLong("SELECT deletedAt FROM sessions"))
            assertEquals("", db.queryStrings("SELECT draft FROM sessions").single())
            assertEquals(
                "conquered",
                db.queryStrings("SELECT state FROM wrong_answers").single(),
            )
            assertEquals(0L, db.queryLong("SELECT deletedAt FROM wrong_answers"))
            assertEquals(2500L, db.queryLong("SELECT createdAt FROM concepts"))
            assertTrue("concept_evidence" in db.tableNames())
            assertTrue("weekly_reports" in db.tableNames())
        } finally {
            helper.close()
        }
    }

    @Test
    fun migration8to9CreatesDecksTableWithDefaultsAndIndices() {
        val helper = openDb(8)
        try {
            val db = helper.writableDatabase
            // v8 已有表（迁移不触碰它们，只验证旧数据保留）。
            db.execSQL(
                "CREATE TABLE sessions (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "title TEXT NOT NULL, createdAt INTEGER NOT NULL, " +
                    "updatedAt INTEGER NOT NULL)",
            )
            db.execSQL(
                "INSERT INTO sessions VALUES (1, 'v8会话', 1000, 2000)",
            )

            PlenaraDatabase.MIGRATION_8_9.migrate(db)

            assertTrue("decks" in db.tableNames())
            assertTrue("index_decks_sessionId" in db.indexNames())
            assertTrue("index_decks_deletedAt" in db.indexNames())
            assertEquals("v8会话", db.queryStrings("SELECT title FROM sessions").single())

            // 默认值：status=ready、大纲/页面空数组、活行；sessionId 可空。
            db.execSQL(
                "INSERT INTO decks (title, createdAt, updatedAt) " +
                    "VALUES ('独立讲义', 3000, 4000)",
            )
            assertEquals(
                "ready",
                db.queryStrings("SELECT status FROM decks").single(),
            )
            assertEquals(
                "[]",
                db.queryStrings("SELECT outlineJson FROM decks").single(),
            )
            assertEquals(
                "[]",
                db.queryStrings("SELECT pagesJson FROM decks").single(),
            )
            assertEquals(0L, db.queryLong("SELECT deletedAt FROM decks"))
            assertNull(
                db.queryStrings("SELECT sessionId FROM decks").single(),
            )

            // 大纲先行写入 + 软删的实际用法；sessionId 无外键，
            // 引用不存在的会话也允许（资产独立于会话存活）。
            db.execSQL(
                "INSERT INTO decks (title, sessionId, status, outlineJson, " +
                    "pagesJson, createdAt, updatedAt, deletedAt) VALUES " +
                    "('大纲讲义', 999, 'outline', '[{\"title\":\"引入\"}]', " +
                    "'[]', 5000, 6000, 7000)",
            )
            assertEquals(
                "outline",
                db.queryStrings(
                    "SELECT status FROM decks WHERE title='大纲讲义'",
                ).single(),
            )
            assertEquals(
                999L,
                db.queryLong(
                    "SELECT sessionId FROM decks WHERE title='大纲讲义'",
                ),
            )
            assertEquals(
                7000L,
                db.queryLong(
                    "SELECT deletedAt FROM decks WHERE title='大纲讲义'",
                ),
            )
        } finally {
            helper.close()
        }
    }

    // v0.18 GOALS: 9 -> 10 只给 goals 加七列（Feed 表由协调合并）。
    @Test
    fun migration9to10AddsGoalColumnsWithDefaults() {
        val helper = openDb(9)
        try {
            val db = helper.writableDatabase
            // v9 的 goals 表（v3 建表形态）。
            db.execSQL(
                "CREATE TABLE goals (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "title TEXT NOT NULL, deadlineAt INTEGER NOT NULL, " +
                    "dailyMinutes INTEGER NOT NULL, " +
                    "createdAt INTEGER NOT NULL, archived INTEGER NOT NULL)",
            )
            db.execSQL(
                "INSERT INTO goals VALUES " +
                    "(1, '旧目标', 9000, 30, 1000, 0)",
            )

            PlenaraDatabase.MIGRATION_9_10.migrate(db)

            // 旧数据保留，新列默认值：学习分类、空清单、追踪中。
            assertEquals(
                "旧目标",
                db.queryStrings("SELECT title FROM goals").single(),
            )
            assertEquals(
                "学习",
                db.queryStrings("SELECT category FROM goals").single(),
            )
            assertEquals(
                "",
                db.queryStrings("SELECT notes FROM goals").single(),
            )
            assertEquals(
                "[]",
                db.queryStrings("SELECT subtasksJson FROM goals").single(),
            )
            assertEquals(
                "[]",
                db.queryStrings(
                    "SELECT linkedConceptsJson FROM goals",
                ).single(),
            )
            assertEquals(
                0L,
                db.queryLong("SELECT completedAt FROM goals"),
            )
            assertEquals(0L, db.queryLong("SELECT xpAwarded FROM goals"))
            // updatedAt 回填为 createdAt。
            assertEquals(1000L, db.queryLong("SELECT updatedAt FROM goals"))
        } finally {
            helper.close()
        }
    }

    // v0.18 FEED: 同一个 9 -> 10 步里建 feed_cards 表。
    @Test
    fun migration9to10CreatesFeedCardsTableWithDefaultsAndIndices() {
        val helper = openDb(9)
        try {
            val db = helper.writableDatabase
            // MIGRATION_9_10 同时给 goals 加列（GOALS 部分），
            // 这里建 v9 goals 表让整步可跑。
            db.execSQL(
                "CREATE TABLE goals (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "title TEXT NOT NULL, deadlineAt INTEGER NOT NULL, " +
                    "dailyMinutes INTEGER NOT NULL, " +
                    "createdAt INTEGER NOT NULL, archived INTEGER NOT NULL)",
            )
            db.execSQL(
                "INSERT INTO goals VALUES (1, '旧目标', 0, 20, 1000, 0)",
            )

            PlenaraDatabase.MIGRATION_9_10.migrate(db)

            assertTrue("feed_cards" in db.tableNames())
            assertTrue("index_feed_cards_createdAt" in db.indexNames())
            assertTrue("index_feed_cards_deletedAt" in db.indexNames())
            // 旧目标数据保留（同一步的 GOALS 部分不受影响）。
            assertEquals(
                "旧目标",
                db.queryStrings("SELECT title FROM goals").single(),
            )

            // 默认值：概念小讲、模型来源、未喜欢/未讨论/未看/活行。
            db.execSQL(
                "INSERT INTO feed_cards (title, createdAt) " +
                    "VALUES ('判别式小讲', 2000)",
            )
            assertEquals(
                "concept",
                db.queryStrings("SELECT type FROM feed_cards").single(),
            )
            assertEquals(
                "model",
                db.queryStrings("SELECT source FROM feed_cards").single(),
            )
            assertEquals(
                "",
                db.queryStrings("SELECT body FROM feed_cards").single(),
            )
            assertEquals(0L, db.queryLong("SELECT loved FROM feed_cards"))
            assertEquals(0L, db.queryLong("SELECT discussed FROM feed_cards"))
            assertEquals(0L, db.queryLong("SELECT seen FROM feed_cards"))
            assertEquals(0L, db.queryLong("SELECT deletedAt FROM feed_cards"))
        } finally {
            helper.close()
        }
    }

    // v0.19: 10 -> 11 quiz_attempts 复合主键（多题各一行）。
    @Test
    fun migration10to11WidensQuizAttemptPrimaryKey() {
        val helper = openDb(10)
        try {
            val db = helper.writableDatabase
            // v10 形态：messageId 单主键 + v7 的 concept/source 列。
            db.execSQL(
                "CREATE TABLE quiz_attempts (" +
                    "messageId INTEGER NOT NULL PRIMARY KEY, " +
                    "selectedIndex INTEGER NOT NULL, " +
                    "correct INTEGER NOT NULL, " +
                    "createdAt INTEGER NOT NULL, concept TEXT, " +
                    "source TEXT NOT NULL DEFAULT 'quiz')",
            )
            db.execSQL(
                "INSERT INTO quiz_attempts VALUES " +
                    "(10, 1, 1, 2700, '导数', 'quiz')",
            )
            db.execSQL(
                "INSERT INTO quiz_attempts VALUES " +
                    "(11, 0, 0, 2800, NULL, 'quiz-multiple')",
            )

            PlenaraDatabase.MIGRATION_10_11.migrate(db)

            // 旧行保留，身份回填 questionIndex=0 / contentHash=''。
            assertEquals(2L, db.queryLong("SELECT COUNT(*) FROM quiz_attempts"))
            assertEquals(
                1L,
                db.queryLong(
                    "SELECT selectedIndex FROM quiz_attempts " +
                        "WHERE messageId=10",
                ),
            )
            assertEquals(
                "导数",
                db.queryStrings(
                    "SELECT concept FROM quiz_attempts WHERE messageId=10",
                ).single(),
            )
            assertEquals(
                0L,
                db.queryLong(
                    "SELECT questionIndex FROM quiz_attempts " +
                        "WHERE messageId=11",
                ),
            )
            assertEquals(
                "",
                db.queryStrings(
                    "SELECT contentHash FROM quiz_attempts " +
                        "WHERE messageId=11",
                ).single(),
            )
            assertEquals(
                "quiz-multiple",
                db.queryStrings(
                    "SELECT source FROM quiz_attempts WHERE messageId=11",
                ).single(),
            )

            // 同一消息的第 2、3 题可各写一行（旧单主键做不到）。
            db.execSQL(
                "INSERT INTO quiz_attempts (messageId, selectedIndex, " +
                    "correct, createdAt, concept, source, " +
                    "questionIndex, contentHash) VALUES " +
                    "(10, 2, 0, 2900, '导数', 'quiz', 1, 'hash-b')",
            )
            db.execSQL(
                "INSERT INTO quiz_attempts (messageId, selectedIndex, " +
                    "correct, createdAt, concept, source, " +
                    "questionIndex, contentHash) VALUES " +
                    "(10, 0, 1, 3000, '极限', 'quiz-fill', 2, 'hash-c')",
            )
            assertEquals(
                3L,
                db.queryLong(
                    "SELECT COUNT(*) FROM quiz_attempts " +
                        "WHERE messageId=10",
                ),
            )
            // 复合主键仍防同题重复行。
            val duplicateRejected = runCatching {
                db.execSQL(
                    "INSERT INTO quiz_attempts (messageId, " +
                        "selectedIndex, correct, createdAt, " +
                        "questionIndex, contentHash) VALUES " +
                        "(10, 1, 1, 3100, 1, 'hash-b')",
                )
            }.isFailure
            assertTrue(duplicateRejected)
            // 临时表已清理。
            assertTrue("quiz_attempts_new" !in db.tableNames())
        } finally {
            helper.close()
        }
    }
}
