package com.plenara.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.plenara.app.agent.DataPolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Room 内存库 DAO（DB v8 回收站 / 证据 / 草稿 / 自动过期）+ DataPolicy
 * 启动维护。固定时间戳、无网络；每例一个全新内存库。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlenaraDaoRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: PlenaraDatabase
    private lateinit var dao: PlenaraDao

    private val now = 1_700_000_000_000L
    private val day = 86_400_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PlenaraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.dao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun session(
        title: String = "会话",
        updatedAt: Long = now,
        deletedAt: Long = 0,
        autoDeleteDays: Int = 0,
        draft: String = "",
    ) = SessionEntity(
        title = title,
        createdAt = now - day,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        autoDeleteDays = autoDeleteDays,
        draft = draft,
    )

    private fun source(title: String = "资料", deletedAt: Long = 0) = SourceEntity(
        title = title,
        content = "内容",
        createdAt = now - day,
        updatedAt = now,
        deletedAt = deletedAt,
    )

    private fun wrong(question: String = "错题", deletedAt: Long = 0) =
        WrongAnswerEntity(
            question = question,
            optionsJson = """["A","B"]""",
            selectedIndex = 0,
            answerIndex = 1,
            createdAt = now - day,
            deletedAt = deletedAt,
        )

    private fun card(front: String = "卡", deletedAt: Long = 0) = FlashcardEntity(
        front = front,
        back = "背",
        createdAt = now - day,
        nextReviewAt = now,
        deletedAt = deletedAt,
    )

    // ---- 回收站软删 / 恢复 ----

    @Test
    fun softDeleteAndRestoreSession() = runBlocking {
        val id = dao.insertSession(session())
        assertEquals(listOf(id), dao.observeSessions().first().map { it.id })
        assertTrue(dao.observeTrashSessions().first().isEmpty())

        assertEquals(1, dao.softDeleteSession(id, now))
        assertTrue(dao.observeSessions().first().isEmpty())
        val trashed = dao.observeTrashSessions().first()
        assertEquals(listOf(id), trashed.map { it.id })
        assertEquals(now, trashed.single().deletedAt)
        // By-id 查找不过滤（回收站预览/恢复靠它）。
        assertEquals(now, dao.sessionById(id)!!.deletedAt)
        // 重复软删不刷新 deletedAt（WHERE deletedAt = 0）。
        assertEquals(0, dao.softDeleteSession(id, now + day))
        assertEquals(now, dao.sessionById(id)!!.deletedAt)

        assertEquals(1, dao.restoreSession(id))
        assertEquals(0L, dao.sessionById(id)!!.deletedAt)
        assertEquals(listOf(id), dao.observeSessions().first().map { it.id })
        assertTrue(dao.observeTrashSessions().first().isEmpty())
    }

    @Test
    fun softDeleteAndRestoreSourceWrongCard() = runBlocking {
        val sourceId = dao.insertSource(source())
        val wrongId = dao.insertWrongAnswer(wrong())
        val cardId = dao.insertCard(card())

        assertEquals(1, dao.softDeleteSource(sourceId, now))
        assertEquals(1, dao.softDeleteWrong(wrongId, now))
        assertEquals(1, dao.softDeleteCard(cardId, now))
        assertEquals(0, dao.softDeleteSource(sourceId, now + 1))

        assertTrue(dao.observeSources().first().isEmpty())
        assertTrue(dao.observeWrongAnswers().first().isEmpty())
        assertTrue(dao.observeFlashcards().first().isEmpty())
        assertEquals(listOf(sourceId), dao.observeTrashSources().first().map { it.id })
        assertEquals(listOf(wrongId), dao.observeTrashWrong().first().map { it.id })
        assertEquals(listOf(cardId), dao.observeTrashCards().first().map { it.id })
        assertEquals(3, dao.countTrash())
        assertEquals(1, dao.countTrashSources())
        assertEquals(1, dao.countTrashWrong())
        assertEquals(1, dao.countTrashCards())
        assertEquals(0, dao.countTrashSessions())
        // 软删行不进活行计数 / 按题面查找。
        assertEquals(0, dao.countLiveSources())
        assertNull(dao.openWrongByQuestion("错题"))
        assertNull(dao.cardByFront("卡"))

        assertEquals(1, dao.restoreSource(sourceId))
        assertEquals(1, dao.restoreWrong(wrongId))
        assertEquals(1, dao.restoreCard(cardId))
        assertEquals(0, dao.countTrash())
        assertEquals(listOf(sourceId), dao.observeSources().first().map { it.id })
        assertEquals(wrongId, dao.openWrongByQuestion("错题")!!.id)
        assertEquals(cardId, dao.cardByFront("卡")!!.id)
    }

    @Test
    fun trashOrderingNewestDeletedFirst() = runBlocking {
        val older = dao.insertSession(session("旧删", deletedAt = now - day))
        val newer = dao.insertSession(session("新删", deletedAt = now))
        assertEquals(
            listOf(newer, older),
            dao.observeTrashSessions().first().map { it.id },
        )
    }

    // ---- 到期清理 purgeExpiredTrash* ----

    @Test
    fun purgeExpiredTrashBoundaryAndLiveRowsKept() = runBlocking {
        val cutoff = now
        // deletedAt == cutoff 到期（<=），cutoff+1 未到期，0 为活行。
        val expiredSession = dao.insertSession(session("到期", deletedAt = cutoff))
        val freshTrash = dao.insertSession(session("未到期", deletedAt = cutoff + 1))
        val live = dao.insertSession(session("活行"))
        dao.insertMessage(
            MessageEntity(
                sessionId = expiredSession, role = "user",
                content = "随会话级联删除", createdAt = now,
            ),
        )
        dao.insertMessage(
            MessageEntity(
                sessionId = live, role = "user",
                content = "保留", createdAt = now,
            ),
        )
        val expiredSource = dao.insertSource(source("到期资料", deletedAt = cutoff - day))
        dao.insertSource(source("活资料"))
        dao.insertWrongAnswer(wrong("到期错题", deletedAt = cutoff))
        dao.insertWrongAnswer(wrong("活错题"))
        dao.insertCard(card("到期卡", deletedAt = cutoff - 1))
        dao.insertCard(card("活卡"))

        assertEquals(1, dao.purgeExpiredTrashSessions(cutoff))
        assertEquals(1, dao.purgeExpiredTrashSources(cutoff))
        assertEquals(1, dao.purgeExpiredTrashWrong(cutoff))
        assertEquals(1, dao.purgeExpiredTrashCards(cutoff))

        assertNull(dao.sessionById(expiredSession))
        assertEquals(cutoff + 1, dao.sessionById(freshTrash)!!.deletedAt)
        assertEquals(0L, dao.sessionById(live)!!.deletedAt)
        // FK CASCADE：到期会话的消息一并消失，活会话消息保留。
        assertTrue(dao.messagesOnce(expiredSession).isEmpty())
        assertEquals(1, dao.messagesOnce(live).size)
        assertEquals(listOf("活资料"), dao.allSourcesOnce().map { it.title })
        assertEquals(listOf("活错题"), dao.allWrongOnce().map { it.question })
        assertEquals(listOf("活卡"), dao.allCardsOnce().map { it.front })
        assertNull(dao.allSourcesOnce().firstOrNull { it.id == expiredSource })

        // 再次清理无到期行，返回 0 且不误删未到期回收站行。
        assertEquals(0, dao.purgeExpiredTrashSessions(cutoff))
        assertEquals(1, dao.countTrash())
    }

    @Test
    fun purgeWithMaxCutoffEmptiesTrashOnly() = runBlocking {
        dao.insertSession(session("活"))
        dao.insertSession(session("删", deletedAt = now))
        dao.insertSource(source("删资料", deletedAt = now))
        // ViewModel.emptyTrash 的用法：cutoff = Long.MAX_VALUE。
        assertEquals(1, dao.purgeExpiredTrashSessions(Long.MAX_VALUE))
        assertEquals(1, dao.purgeExpiredTrashSources(Long.MAX_VALUE))
        assertEquals(listOf("活"), dao.allSessionsOnce().map { it.title })
        assertEquals(0, dao.countTrash())
    }

    // ---- 证据写入与查询 ----

    @Test
    fun evidenceInsertAndQueries() = runBlocking {
        fun evidence(
            concept: String,
            at: Long,
            kind: String = "quiz",
            confidence: Double = 0.8,
            masteryAfter: Double = 0.6,
        ) = ConceptEvidenceEntity(
            concept = concept,
            evidence = "证据@$at",
            confidence = confidence,
            masteryAfter = masteryAfter,
            createdAt = at,
            kind = kind,
            weight = 0.5,
        )

        val first = dao.insertEvidence(evidence("函数", now - 2 * day))
        val second = dao.insertEvidence(evidence("函数", now - day, kind = "variant"))
        dao.insertEvidence(evidence("极限", now - day))
        val third = dao.insertEvidence(evidence("函数", now, kind = "review"))
        assertTrue(first < second && second < third)

        // evidenceFor 正序（旧→新），observeEvidence 倒序（新→旧）。
        assertEquals(
            listOf(first, second, third),
            dao.evidenceFor("函数").map { it.id },
        )
        assertEquals(
            listOf(third, second, first),
            dao.observeEvidence("函数").first().map { it.id },
        )
        assertEquals(listOf("quiz", "variant", "review"), dao.evidenceFor("函数").map { it.kind })
        assertEquals(0.5, dao.evidenceFor("函数").first().weight, 1e-9)

        assertEquals(3, dao.evidenceCountFor("函数"))
        assertEquals(1, dao.evidenceCountFor("极限"))
        assertEquals(0, dao.evidenceCountFor("不存在"))

        // evidenceSince 含边界（createdAt >= since），跨概念正序。
        assertEquals(3, dao.evidenceSince(now - day).size)
        assertEquals(1, dao.evidenceSince(now).size)
        assertEquals(4, dao.evidenceSince(now - 2 * day).size)
        assertTrue(dao.evidenceSince(now + 1).isEmpty())

        val counts = dao.observeEvidenceCounts().first().associateBy { it.concept }
        assertEquals(3, counts.getValue("函数").count)
        assertEquals(now, counts.getValue("函数").lastAt)
        assertEquals(1, counts.getValue("极限").count)

        assertEquals(4, dao.allEvidenceOnce().size)
    }

    // ---- 会话草稿 updateSessionDraft ----

    @Test
    fun updateSessionDraftRoundTrip() = runBlocking {
        val id = dao.insertSession(session(updatedAt = now - day))
        assertEquals("", dao.sessionById(id)!!.draft)

        assertEquals(1, dao.updateSessionDraft(id, "写到一半的草稿"))
        val stored = dao.sessionById(id)!!
        assertEquals("写到一半的草稿", stored.draft)
        // 草稿保存不刷新 updatedAt（不打乱会话排序/自动过期计时）。
        assertEquals(now - day, stored.updatedAt)

        assertEquals(1, dao.updateSessionDraft(id, ""))
        assertEquals("", dao.sessionById(id)!!.draft)

        // 不存在的会话返回 0，不抛异常。
        assertEquals(0, dao.updateSessionDraft(id + 999, "x"))
    }

    // ---- 自动过期 sessionsDueAutoDelete ----

    @Test
    fun sessionsDueAutoDeleteBoundaryAndExclusions() = runBlocking {
        // updatedAt + 7 天 == now 恰好到期（<=）。
        val dueExact = dao.insertSession(
            session("恰好到期", updatedAt = now - 7 * day, autoDeleteDays = 7),
        )
        val dueOld = dao.insertSession(
            session("早就到期", updatedAt = now - 30 * day, autoDeleteDays = 1),
        )
        // 差 1ms 未到期。
        dao.insertSession(
            session("差1ms", updatedAt = now - 7 * day + 1, autoDeleteDays = 7),
        )
        // autoDeleteDays = 0 永不过期。
        dao.insertSession(session("关闭", updatedAt = now - 365 * day, autoDeleteDays = 0))
        // 已在回收站的不重复处理。
        dao.insertSession(
            session(
                "已删", updatedAt = now - 30 * day,
                autoDeleteDays = 1, deletedAt = now - day,
            ),
        )
        // 未闲置够久。
        dao.insertSession(session("活跃", updatedAt = now, autoDeleteDays = 1))

        val due = dao.sessionsDueAutoDelete(now)
        // 按 updatedAt 升序。
        assertEquals(listOf(dueOld, dueExact), due.map { it.id })
        // 1ms 之前恰好到期的那个还不算。
        assertEquals(listOf(dueOld), dao.sessionsDueAutoDelete(now - 1).map { it.id })
    }

    @Test
    fun setSessionAutoDeletePersists() = runBlocking {
        val id = dao.insertSession(session())
        assertEquals(1, dao.setSessionAutoDelete(id, 30))
        assertEquals(30, dao.sessionById(id)!!.autoDeleteDays)
        assertEquals(0, dao.setSessionAutoDelete(id + 999, 7))
    }

    // ---- 导出用 allXOnce 含回收站行（过滤在 ViewModel） ----

    @Test
    fun allOnceIncludesTrashRows() = runBlocking {
        dao.insertSession(session("活"))
        dao.insertSession(session("删", deletedAt = now))
        dao.insertSource(source("删资料", deletedAt = now))
        dao.insertWrongAnswer(wrong("删错题", deletedAt = now))
        dao.insertCard(card("删卡", deletedAt = now))
        assertEquals(2, dao.allSessionsOnce().size)
        assertEquals(1, dao.allSourcesOnce().size)
        assertEquals(1, dao.allWrongOnce().size)
        assertEquals(1, dao.allCardsOnce().size)
        // 活行观察流则过滤。
        assertEquals(1, dao.observeSessions().first().size)
    }

    @Test
    fun embeddingsOfTrashedSourceExcluded() = runBlocking {
        val liveSource = dao.insertSource(source("活资料"))
        val trashedSource = dao.insertSource(source("删资料", deletedAt = now))
        dao.insertEmbeddings(
            listOf(
                SourceEmbeddingEntity(
                    sourceId = liveSource, chunkIndex = 0,
                    chunkText = "a", vectorJson = "[0.1]", model = "m",
                    createdAt = now,
                ),
                SourceEmbeddingEntity(
                    sourceId = trashedSource, chunkIndex = 0,
                    chunkText = "b", vectorJson = "[0.2]", model = "m",
                    createdAt = now,
                ),
            ),
        )
        val rows = dao.embeddingsForSources(listOf(liveSource, trashedSource))
        assertEquals(listOf(liveSource), rows.map { it.sourceId })
        assertEquals(2, dao.countEmbeddings())
    }

    // ---- DataPolicy 启动维护（回收站保留 + 自动过期） ----

    @Test
    fun dataPolicyPurgesExpiredTrashAndSoftExpiresSessions() = runBlocking {
        val realNow = System.currentTimeMillis()
        dao.insertSession(session("过期回收站", deletedAt = realNow - 40 * day))
        val freshTrash = dao.insertSession(
            session("新回收站", deletedAt = realNow - day),
        )
        val idle = dao.insertSession(
            session("闲置", updatedAt = realNow - 8 * day, autoDeleteDays = 7),
        )
        val active = dao.insertSession(
            session("活跃", updatedAt = realNow, autoDeleteDays = 7),
        )

        val summary = DataPolicy.runStartupMaintenance(
            context, dao,
            AppPreferences(trashRetentionDays = 30, autoDeleteHard = false),
        )
        assertTrue(summary.contains("回收站"))
        assertTrue(summary.contains("移入回收站"))
        assertEquals(listOf(freshTrash, idle), dao.observeTrashSessions().first()
            .map { it.id }.sorted())
        assertTrue(dao.sessionById(idle)!!.deletedAt > 0)
        assertEquals(0L, dao.sessionById(active)!!.deletedAt)
    }

    @Test
    fun dataPolicyHardDeleteAndRetentionOff() = runBlocking {
        val realNow = System.currentTimeMillis()
        val oldTrash = dao.insertSession(
            session("旧回收站", deletedAt = realNow - 365 * day),
        )
        val idle = dao.insertSession(
            session("闲置", updatedAt = realNow - 8 * day, autoDeleteDays = 7),
        )

        // retention = 0 永不清理回收站；autoDeleteHard 直接硬删。
        val summary = DataPolicy.runStartupMaintenance(
            context, dao,
            AppPreferences(trashRetentionDays = 0, autoDeleteHard = true),
        )
        assertTrue(summary.contains("删除"))
        assertNull(dao.sessionById(idle))
        assertEquals(realNow - 365 * day, dao.sessionById(oldTrash)!!.deletedAt)
    }

    @Test
    fun dataPolicyNothingToDoReturnsEmpty() = runBlocking {
        dao.insertSession(session("活跃", updatedAt = System.currentTimeMillis()))
        val summary = DataPolicy.runStartupMaintenance(
            context, dao, AppPreferences(),
        )
        assertEquals("", summary)
    }
}
