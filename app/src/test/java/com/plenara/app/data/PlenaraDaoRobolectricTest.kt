package com.plenara.app.data

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.plenara.app.agent.DataPolicy
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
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

    /**
     * observe*().first() 的抗挂死版：runBlocking 占住主线程时，若 Room
     * Flow 的发射链路有任何一环要经主 looper 投递，裸 first() 会死锁
     * 到 CI 任务超时、连带整套用例。这里在后台收集、主线程轮询泵送
     * idle 并设上限，超时只挂当前用例且报错可定位。
     */
    private fun <T> Flow<T>.firstPumped(): T {
        // 哨兵区分「尚未发射」与「发射了 null」：旧写法用
        // AtomicReference<T?> + ?.let，null 发射会被当成未发射
        // 一直等到超时，掩盖真实值。
        val pending = Any()
        val result = AtomicReference<Any?>(pending)
        val error = AtomicReference<Throwable?>()
        val job = CoroutineScope(Dispatchers.Default).launch {
            try {
                result.set(first())
            } catch (e: Throwable) {
                error.set(e)
            }
        }
        try {
            val deadline = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                error.get()?.let { throw it }
                val value = result.get()
                if (value !== pending) {
                    @Suppress("UNCHECKED_CAST")
                    return value as T
                }
                Thread.sleep(10)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            error.get()?.let { throw it }
            val value = result.get()
            if (value !== pending) {
                @Suppress("UNCHECKED_CAST")
                return value as T
            }
            fail("等待 observe Flow 首个发射超时（15s）")
            error("unreachable")
        } finally {
            job.cancel()
        }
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
        assertEquals(listOf(id), dao.observeSessions().firstPumped().map { it.id })
        assertTrue(dao.observeTrashSessions().firstPumped().isEmpty())

        assertEquals(1, dao.softDeleteSession(id, now))
        assertTrue(dao.observeSessions().firstPumped().isEmpty())
        val trashed = dao.observeTrashSessions().firstPumped()
        assertEquals(listOf(id), trashed.map { it.id })
        assertEquals(now, trashed.single().deletedAt)
        // By-id 查找不过滤（回收站预览/恢复靠它）。
        assertEquals(now, dao.sessionById(id)!!.deletedAt)
        // 重复软删不刷新 deletedAt（WHERE deletedAt = 0）。
        assertEquals(0, dao.softDeleteSession(id, now + day))
        assertEquals(now, dao.sessionById(id)!!.deletedAt)

        assertEquals(1, dao.restoreSession(id))
        assertEquals(0L, dao.sessionById(id)!!.deletedAt)
        assertEquals(listOf(id), dao.observeSessions().firstPumped().map { it.id })
        assertTrue(dao.observeTrashSessions().firstPumped().isEmpty())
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

        assertTrue(dao.observeSources().firstPumped().isEmpty())
        assertTrue(dao.observeWrongAnswers().firstPumped().isEmpty())
        assertTrue(dao.observeFlashcards().firstPumped().isEmpty())
        assertEquals(listOf(sourceId), dao.observeTrashSources().firstPumped().map { it.id })
        assertEquals(listOf(wrongId), dao.observeTrashWrong().firstPumped().map { it.id })
        assertEquals(listOf(cardId), dao.observeTrashCards().firstPumped().map { it.id })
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
        assertEquals(listOf(sourceId), dao.observeSources().firstPumped().map { it.id })
        assertEquals(wrongId, dao.openWrongByQuestion("错题")!!.id)
        assertEquals(cardId, dao.cardByFront("卡")!!.id)
    }

    @Test
    fun trashOrderingNewestDeletedFirst() = runBlocking {
        val older = dao.insertSession(session("旧删", deletedAt = now - day))
        val newer = dao.insertSession(session("新删", deletedAt = now))
        assertEquals(
            listOf(newer, older),
            dao.observeTrashSessions().firstPumped().map { it.id },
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
            dao.observeEvidence("函数").firstPumped().map { it.id },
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

        val counts = dao.observeEvidenceCounts().firstPumped().associateBy { it.concept }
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
        assertEquals(1, dao.observeSessions().firstPumped().size)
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
            AppPreferences(
                trashRetentionDays = 30, autoDeleteHard = false,
                // 显式关缓存清理：同 sandbox 其他用例可能留下旧缓存文件，
                // 不能让 summary 断言依赖默认值/文件系统状态。
                cacheAutoCleanDays = 0,
            ),
        )
        assertTrue(summary.contains("回收站"))
        assertTrue(summary.contains("移入回收站"))
        assertEquals(listOf(freshTrash, idle), dao.observeTrashSessions().firstPumped()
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
            AppPreferences(
                trashRetentionDays = 0, autoDeleteHard = true,
                cacheAutoCleanDays = 0,
            ),
        )
        assertTrue(summary.contains("删除"))
        assertNull(dao.sessionById(idle))
        assertEquals(realNow - 365 * day, dao.sessionById(oldTrash)!!.deletedAt)
    }

    // ---- DB v9: decks （讲义库，大纲先行 / 软删） ----

    private fun deck(
        title: String = "讲义",
        sessionId: Long? = null,
        status: String = DeckStatus.OUTLINE,
        outlineJson: String = """[{"title":"引入","goal":"激发兴趣"}]""",
        pagesJson: String = "[]",
        updatedAt: Long = now,
        deletedAt: Long = 0,
    ) = DeckEntity(
        title = title,
        sessionId = sessionId,
        status = status,
        outlineJson = outlineJson,
        pagesJson = pagesJson,
        createdAt = now - day,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
    )

    @Test
    fun deckOutlineFirstLifecycleAndPageRewrite() = runBlocking {
        val sessionId = dao.insertSession(session())
        // 大纲先行：只有大纲、页面为空时先落库。
        val id = dao.insertDeck(deck(sessionId = sessionId))
        val outlineOnly = dao.deckById(id)!!
        assertEquals(DeckStatus.OUTLINE, outlineOnly.status)
        assertEquals("[]", outlineOnly.pagesJson)
        assertEquals(sessionId, outlineOnly.sessionId)
        assertEquals(
            listOf(id),
            dao.observeDecksForSession(sessionId).firstPumped().map { it.id },
        )
        assertTrue(dao.observeDecksForSession(sessionId + 99).firstPumped().isEmpty())

        // 逐页填充 / 单页重生成 / 重排都整表回写 pagesJson + status。
        val pages = """[{"title":"引入","body":"正文","note":"备注"}]"""
        assertEquals(
            1,
            dao.updateDeckPages(id, pages, DeckStatus.READY, now + 1000),
        )
        val ready = dao.deckById(id)!!
        assertEquals(pages, ready.pagesJson)
        assertEquals(DeckStatus.READY, ready.status)
        assertEquals(now + 1000, ready.updatedAt)
        // 大纲保留（重生成单页仍靠它定位）。
        assertEquals(outlineOnly.outlineJson, ready.outlineJson)

        // 大纲改写与状态单独更新。
        val newOutline = """[{"title":"新大纲"}]"""
        assertEquals(
            1,
            dao.updateDeckOutline(id, newOutline, DeckStatus.GENERATING, now + 2000),
        )
        assertEquals(newOutline, dao.deckById(id)!!.outlineJson)
        assertEquals(1, dao.setDeckStatus(id, DeckStatus.FAILED, now + 3000))
        assertEquals(DeckStatus.FAILED, dao.deckById(id)!!.status)
        assertEquals(1, dao.renameDeck(id, "新标题", now + 4000))
        assertEquals("新标题", dao.deckById(id)!!.title)

        // 不存在的 id 更新 0 行，不抛错。
        assertEquals(0, dao.updateDeckPages(9999, "[]", DeckStatus.READY, now))
        assertEquals(0, dao.setDeckStatus(9999, DeckStatus.READY, now))
    }

    @Test
    fun deckSoftDeleteRestorePurgeAndCounts() = runBlocking {
        val live = dao.insertDeck(deck("活讲义", updatedAt = now))
        val older = dao.insertDeck(deck("旧讲义", updatedAt = now - day))
        // 讲义库按 updatedAt 倒序。
        assertEquals(
            listOf(live, older),
            dao.observeDecks().firstPumped().map { it.id },
        )
        assertEquals(2, dao.countLiveDecks())
        assertEquals(0, dao.countTrashDecks())

        assertEquals(1, dao.softDeleteDeck(live, now))
        // 重复软删不刷新 deletedAt。
        assertEquals(0, dao.softDeleteDeck(live, now + day))
        assertEquals(now, dao.deckById(live)!!.deletedAt)
        assertEquals(listOf(older), dao.observeDecks().firstPumped().map { it.id })
        assertEquals(
            listOf(live),
            dao.observeTrashDecks().firstPumped().map { it.id },
        )
        assertEquals(1, dao.countLiveDecks())
        assertEquals(1, dao.countTrashDecks())
        // 回收站总数包含讲义。
        assertEquals(1, dao.countTrash())

        assertEquals(1, dao.restoreDeck(live))
        assertEquals(0L, dao.deckById(live)!!.deletedAt)
        assertEquals(0, dao.countTrash())

        // 到期清理只删回收站里到期的，活行保留。
        assertEquals(1, dao.softDeleteDeck(live, now - 40 * day))
        assertEquals(1, dao.softDeleteDeck(older, now))
        assertEquals(1, dao.purgeExpiredTrashDecks(now - 30 * day))
        assertNull(dao.deckById(live))
        assertEquals(now, dao.deckById(older)!!.deletedAt)

        // 硬删（回收站彻底删除路径）。
        dao.deleteDeck(older)
        assertNull(dao.deckById(older))
        assertTrue(dao.allDecksOnce().isEmpty())
    }

    @Test
    fun deckSurvivesOriginSessionDeleteAndExportRoundTrip() = runBlocking {
        val sessionId = dao.insertSession(session())
        val id = dao.insertDeck(
            deck(
                sessionId = sessionId,
                status = DeckStatus.READY,
                pagesJson = """[{"title":"页","body":"体","note":""}]""",
            ),
        )
        // sessionId 无外键：硬删来源会话不带走讲义资产。
        dao.deleteSession(sessionId)
        assertEquals(id, dao.deckById(id)!!.id)
        assertEquals(sessionId, dao.deckById(id)!!.sessionId)

        // 导出/导入：allDecksOnce 含回收站行，insertDeckWithId 原样回填。
        val trashed = dao.insertDeck(deck("回收站讲义", deletedAt = now))
        val exported = dao.allDecksOnce()
        assertEquals(listOf(id, trashed), exported.map { it.id })
        dao.deleteAllDecks()
        assertTrue(dao.allDecksOnce().isEmpty())
        exported.forEach { dao.insertDeckWithId(it) }
        assertEquals(exported, dao.allDecksOnce())
    }

    @Test
    fun dataPolicyNothingToDoReturnsEmpty() = runBlocking {
        dao.insertSession(session("活跃", updatedAt = System.currentTimeMillis()))
        val summary = DataPolicy.runStartupMaintenance(
            context, dao,
            AppPreferences(
                trashRetentionDays = 30, autoDeleteHard = false,
                cacheAutoCleanDays = 0,
            ),
        )
        assertEquals("", summary)
    }
}
