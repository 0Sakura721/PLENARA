package com.plenara.app

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.plenara.app.data.PlenaraDao
import com.plenara.app.data.PlenaraDatabase
import com.plenara.app.data.SessionEntity
import com.plenara.app.data.SettingsStore
import java.time.Duration
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * ViewModel 关键状态：草稿保存/恢复、发送防重入。
 *
 * 测不了的部分：真正流式生成中的防重入（isStreaming=true 时再 send）
 * 需要可控的 ChatClient，而 PlenaraViewModel 内部 `private val
 * chatClient = ChatClient()` 无注入点，且无网络要求下不能真发请求；
 * 这里测同一守卫的另一半——generationStarting 同步置位挡住连发、
 * 未配置模型时报错且不建会话、守卫在结束后释放。草稿的 UI 恢复
 * （输入框回填）在 Compose 层，这里测 VM 暴露的 sessions.draft。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ViewModelRobolectricTest {

    private lateinit var context: Context
    private lateinit var dao: PlenaraDao
    private lateinit var store: SettingsStore

    private val now = System.currentTimeMillis()

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        dao = PlenaraDatabase.get(context).dao()
        store = SettingsStore(context)
        dao.deleteAllMessages()
        dao.deleteAllSessions()
        store.resetAll()
    }

    /** 本类建的 VM；@After 取消其 scope，防 widget 循环/Eagerly 流
     *  收集泄漏进共享 sandbox 拖慢/污染后续测试类。 */
    private val viewModels = mutableListOf<PlenaraViewModel>()

    @After
    fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        viewModels.clear()
    }

    private fun newViewModel(): PlenaraViewModel =
        PlenaraViewModel(
            ApplicationProvider.getApplicationContext<Application>(),
        ).also { viewModels += it }

    private fun idleMain() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun advanceMain(millis: Long) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    private fun awaitCondition(description: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            idleMain()
            if (condition()) return
            Thread.sleep(15)
        }
        idleMain()
        if (!condition()) fail("等待超时：$description")
    }

    private fun settle(millis: Long = 300) {
        val deadline = System.currentTimeMillis() + millis
        while (System.currentTimeMillis() < deadline) {
            idleMain()
            Thread.sleep(15)
        }
        idleMain()
    }

    private suspend fun insertSession(title: String = "会话", draft: String = ""): Long =
        dao.insertSession(
            SessionEntity(
                title = title, createdAt = now, updatedAt = now, draft = draft,
            ),
        )

    private fun storedDraft(id: Long): String =
        runBlocking { dao.sessionById(id)!!.draft }

    // ---- 草稿 ----

    @Test
    fun draftAutosavesAfterDebounce() = runBlocking {
        val id = insertSession()
        val viewModel = newViewModel()

        viewModel.onDraftChanged(id, "写到一半")
        // 防抖窗口内尚未落库。
        assertEquals("", storedDraft(id))
        advanceMain(650)
        awaitCondition("草稿落库") { storedDraft(id) == "写到一半" }
    }

    @Test
    fun draftDebounceCoalescesToLatestText() = runBlocking {
        val id = insertSession()
        val viewModel = newViewModel()

        viewModel.onDraftChanged(id, "第一版")
        advanceMain(300)
        viewModel.onDraftChanged(id, "第二版")
        advanceMain(650)
        awaitCondition("最新草稿落库") { storedDraft(id) == "第二版" }
        // 旧防抖任务已被取消，不会回写覆盖。
        advanceMain(1000)
        settle()
        assertEquals("第二版", storedDraft(id))
    }

    @Test
    fun flushDraftWritesImmediatelyAndCancelsPending() = runBlocking {
        val id = insertSession()
        val viewModel = newViewModel()

        viewModel.onDraftChanged(id, "防抖中的旧文")
        viewModel.flushDraft(id, "立即保存的新文")
        awaitCondition("flush 落库") { storedDraft(id) == "立即保存的新文" }
        advanceMain(1000)
        settle()
        assertEquals("立即保存的新文", storedDraft(id))
    }

    @Test
    fun switchingSessionFlushesPreviousDraft() = runBlocking {
        val first = insertSession("一")
        val second = insertSession("二")
        val viewModel = newViewModel()

        viewModel.onDraftChanged(first, "一的草稿")
        // 防抖窗口内切到另一会话：旧草稿立即 flush，不丢最后输入。
        viewModel.onDraftChanged(second, "二的草稿")
        awaitCondition("旧会话草稿 flush") { storedDraft(first) == "一的草稿" }
        advanceMain(650)
        awaitCondition("新会话草稿落库") { storedDraft(second) == "二的草稿" }
    }

    @Test
    fun draftForNewSessionWithoutRowWritesNothing() = runBlocking {
        val id = insertSession()
        val viewModel = newViewModel()
        // sessionId=null（新会话尚无行）：不写库、不崩。
        viewModel.onDraftChanged(null, "无处安放")
        viewModel.flushDraft(null, "无处安放")
        advanceMain(1000)
        settle()
        assertEquals("", storedDraft(id))
    }

    @Test
    fun storedDraftExposedForRestoreAfterRecreate() = runBlocking {
        val id = insertSession(draft = "上次没发完的")
        // 模拟进程重建：新 ViewModel 从库里读回草稿。
        val viewModel = newViewModel()
        awaitCondition("sessions 加载") {
            viewModel.sessions.value.any { it.id == id }
        }
        assertEquals(
            "上次没发完的",
            viewModel.sessions.value.single { it.id == id }.draft,
        )
        viewModel.openSession(id)
        assertEquals(id, viewModel.currentSessionId.value)
    }

    // ---- 发送防重入 / 未配置 ----

    @Test
    fun sendWithoutConfiguredModelErrorsAndCreatesNoSession() = runBlocking {
        val viewModel = newViewModel()
        viewModel.send("你好")
        awaitCondition("未配置报错") { viewModel.error.value != null }
        assertTrue(viewModel.error.value!!.contains("还没有配置模型"))
        assertFalse(viewModel.isStreaming.value)
        assertTrue(dao.allSessionsOnce().isEmpty())
        assertTrue(dao.allMessagesOnce().isEmpty())
        assertNull(viewModel.currentSessionId.value)
    }

    @Test
    fun doubleSendIsBlockedByStartingGuardThenReleased() = runBlocking {
        val viewModel = newViewModel()
        // 连发两次：第一次同步置 generationStarting，第二次被挡。
        // （主 looper 暂停，第一次的协程还没跑，守卫已生效。）
        viewModel.send("第一条")
        viewModel.send("第二条")
        awaitCondition("未配置报错") { viewModel.error.value != null }
        settle()
        // 只处理了一次：无会话/消息产生，错误只有一份。
        assertTrue(dao.allSessionsOnce().isEmpty())
        assertTrue(dao.allMessagesOnce().isEmpty())

        // 结束后守卫释放：再次发送能重新走流程（再次报错而非被吞）。
        viewModel.dismissError()
        assertNull(viewModel.error.value)
        viewModel.send("第三条")
        awaitCondition("守卫释放后再次报错") { viewModel.error.value != null }
        assertTrue(viewModel.error.value!!.contains("还没有配置模型"))
    }

    @Test
    fun blankSendIsNoOp() = runBlocking {
        val viewModel = newViewModel()
        viewModel.send("   ")
        viewModel.send("")
        settle()
        assertNull(viewModel.error.value)
        assertFalse(viewModel.isStreaming.value)
        assertTrue(dao.allSessionsOnce().isEmpty())
    }

    @Test
    fun regenerateWithoutSessionIsNoOpAndGuardReleased() = runBlocking {
        val viewModel = newViewModel()
        viewModel.regenerate()
        settle()
        assertNull(viewModel.error.value)
        // 守卫未卡死：随后的 send 正常报错。
        viewModel.send("你好")
        awaitCondition("send 报错") { viewModel.error.value != null }
    }

    @Test
    fun newSessionAndOpenSessionState() = runBlocking {
        val id = insertSession()
        val viewModel = newViewModel()
        awaitCondition("sessions 加载") {
            viewModel.sessions.value.any { it.id == id }
        }
        viewModel.openSession(id)
        assertEquals(id, viewModel.currentSessionId.value)
        viewModel.newSession()
        assertNull(viewModel.currentSessionId.value)
        assertNull(viewModel.error.value)
    }

    // ---- prefs optimistic overlay（v0.18 回归） ----

    @Test
    fun earlyUpdatePrefsNeverMasksStoredPrefs() = runBlocking {
        // 先播种真实 prefs，再建 VM 并在 DataStore 首帧到达前
        // 立刻 updatePrefs（冷启动点按/动态生成先完成都会这样）。
        // 旧 overlay 把 transform 折在默认 prefs 上，真实字段
        // （密码/档案）被遮住直到 overlay 超时；新 overlay 必须
        // 折在最新 stored 之上，两者同时可见。
        store.update {
            it.copy(
                webdavEncryptedPassword = "STORED_SECRET",
                webdavUrl = "https://dav.example.com",
            )
        }
        val viewModel = newViewModel()
        viewModel.updatePrefs { it.copy(feedBrief = "早到的方针") }
        awaitCondition("stored prefs 与早到 transform 同时可见") {
            viewModel.prefs.value.webdavEncryptedPassword ==
                "STORED_SECRET" &&
                viewModel.prefs.value.feedBrief == "早到的方针"
        }
        assertEquals(
            "https://dav.example.com", viewModel.prefs.value.webdavUrl,
        )
    }
}
