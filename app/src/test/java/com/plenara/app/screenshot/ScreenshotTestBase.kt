package com.plenara.app.screenshot

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.plenara.app.PlenaraViewModel
import com.plenara.app.agent.ConceptDiagnosis
import com.plenara.app.agent.ConceptVerdict
import com.plenara.app.agent.DiagnosisResult
import com.plenara.app.agent.ForgettingRisk
import com.plenara.app.agent.Growth
import com.plenara.app.agent.LearningPathStep
import com.plenara.app.agent.WeeklyReportData
import com.plenara.app.agent.WeeklyStats
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.ConceptEntity
import com.plenara.app.data.FlashcardEntity
import com.plenara.app.data.GoalEntity
import com.plenara.app.data.GoalTaskEntity
import com.plenara.app.data.GrowthEntity
import com.plenara.app.data.MessageEntity
import com.plenara.app.data.PlenaraDao
import com.plenara.app.data.PlenaraDatabase
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.QuizAttemptEntity
import com.plenara.app.data.SessionEntity
import com.plenara.app.data.SettingsStore
import com.plenara.app.data.SourceEntity
import com.plenara.app.data.WrongAnswerEntity
import com.plenara.app.data.WrongStates
import com.plenara.app.ui.LocalMotionLevel
import com.plenara.app.ui.LocalPageVisible
import com.plenara.app.ui.PlenaraTheme
import com.plenara.app.ui.ProvideAdaptive
import java.io.File
import java.util.Calendar
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.robolectric.Shadows

/**
 * Compose 截图测试基座（Robolectric NATIVE graphics）。
 *
 * 策略（不改生产代码）：多数页面入口只收 [PlenaraViewModel]（无无状态
 * 页面级入口），故在 Robolectric 里构造真实 ViewModel，假数据经 DAO
 * 播种进真实 Room 库、假偏好经 [SettingsStore] 写进真实 DataStore，
 * 再渲染真实 Screen。诊断卡 / 周报详情是无状态组件，直接传假数据。
 *
 * 确定性：
 * - prefs.motionLevel="off" 且 LocalMotionLevel="off"（入场/无限动画全关）；
 * - compose 主时钟 autoAdvance=true（框架默认）；节点查询/点击
 *   全部 runCatching 容错（见 nodeExists/clickText），隐式同步
 *   超时只降级为警告，不让整例失败；
 * - 抓图不用 captureToImage：它先 forceRedraw 注册帧提交/onDraw
 *   回调并等一个帧驱动的绘制 pass（2000ms 超时），而 Robolectric
 *   没有帧循环、绘制 pass 永不发生（Compose 源码
 *   RobolectricIdlingStrategy 注明 "Draw passes don't happen"），
 *   故每张必 ComposeTimeout，与 autoAdvance/动画门控无关——这正是
 *   CI 26 张全败的根因。改走 decorView.draw(Canvas) 同步绘制
 *   （NATIVE graphics 真实栅格化），见 capture 注释；
 * - 假数据时间锚定「今天 00:00 + 固定偏移」（到期/连续天数/相对标签
 *   不随运行时刻漂移；今日页问候语与日期行仍是墙钟，见交付说明）；
 * - 无网络（假 profile 的 encryptedKey 是不可解密的占位串，KeystoreCrypto
 *   解密失败返回 null；从不触发发送/拉模型/查余额）、无异步图片
 *   （消息无附件、widgetsEnabled=false 不走 WebView）。
 *
 * 每张截图一个 @Test；每个测试先清库 + 重写 prefs，失败互不影响。
 * PNG 落到 System.getProperty("plenara.screenshots.dir")
 * ?: "build/screenshots"（相对 app 模块工作目录，即 workflow 上传的
 * app/build/screenshots；workflow 与 build.gradle.kts 均未设置该
 * 系统属性）。为防工作目录不是 app 模块，capture 同时镜像一份到
 * build/screenshots（及工作目录为仓库根时的 app/build/screenshots），
 * 文件名 页面_主题.png。
 *
 * 节点交互一律走 clickText / scrollToText / warnIfMissing：找不到
 * 文本只 println 警告并继续截图，不让整例失败（截图的目的是出图，
 * 文本断言不是本套件的职责）。
 */
abstract class ScreenshotTestBase {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var viewModel: PlenaraViewModel? = null

    protected val app: Application
        get() = ApplicationProvider.getApplicationContext()

    protected val dao: PlenaraDao
        get() = PlenaraDatabase.get(app).dao()

    @After
    fun tearDownViewModel() {
        // ViewModel 未进 ViewModelStore，必须手动取消 viewModelScope：
        // 反射调 onCleared() 并不会取消 scope（scope 取消在
        // ViewModel.clear() 里，onCleared 只是回调），旧写法下每个
        // 截图 VM 的 Eagerly 流收集 + widget 60s 循环全部泄漏在共享
        // sandbox 里，后续用例每次写库/写 prefs 都要喂全部遗留 VM，
        // 主 looper 与 Room 执行器越积越堵（mine 的 growth 等待
        // 超时即疑似此因）。直接 cancel scope，与
        // ExportImportRobolectricTest 的 tearDown 一致。
        viewModel?.viewModelScope?.cancel()
        viewModel = null
    }

    /** 固定假偏好：主题由 [dark] 决定，其余全部钉死。 */
    protected fun fakePrefs(
        dark: Boolean,
        appLockEnabled: Boolean = false,
        feedBrief: String = "",
    ): AppPreferences = AppPreferences(
        themeMode = if (dark) "dark" else "light",
        useDynamicColor = false,
        motionLevel = "off",
        onboardingDone = true,
        chatBackground = "plain",
        widgetsEnabled = false,
        autoTts = false,
        hapticsEnabled = false,
        updateCheckEnabled = false,
        profiles = listOf(FAKE_PROFILE),
        activeProfileId = FAKE_PROFILE.id,
        appLockEnabled = appLockEnabled,
        // 占位哈希：只让 UI 显示「已启用」，从不尝试解锁/校验。
        appLockPinHash = if (appLockEnabled) "screenshot-fake-hash" else "",
        appLockBiometric = appLockEnabled,
        // 截图永不触发动态自动生成（假 profile 不发真实请求）；
        // brief 经 prepare 同步写入，不走 VM updatePrefs 的异步
        // 合并 flush——那个延迟写曾跨用例/跨 sandbox 落地，
        // 覆盖后续用例刚播种的 prefs（v0.18 回归）。
        feedAutoGenerate = false,
        feedBrief = feedBrief,
    )

    /**
     * 清库 + （可选）播种 + 写假 prefs + 构造真实 ViewModel，
     * 并等 prefs 流把假偏好送达（DataStore 是真实 IO 线程）。
     * 返回 (viewModel, prefs)；prefs 同时用于 PlenaraTheme，
     * 保证主题与页面内部读到的偏好一致。
     */
    protected fun prepare(
        dark: Boolean,
        seedFull: Boolean = true,
        appLockEnabled: Boolean = false,
        feedBrief: String = "",
    ): Pair<PlenaraViewModel, AppPreferences> {
        val prefs = fakePrefs(dark, appLockEnabled, feedBrief)
        runBlocking {
            clearAll()
            if (seedFull) seedFull()
            SettingsStore(app).update { prefs }
        }
        val vm = PlenaraViewModel(app)
        viewModel = vm
        awaitCondition("假 prefs 到达 ViewModel", pumpCompose = false) {
            vm.prefs.value.themeMode == prefs.themeMode &&
                vm.prefs.value.motionLevel == "off" &&
                vm.prefs.value.profiles.isNotEmpty()
        }
        return vm to prefs
    }

    private suspend fun clearAll() {
        val d = dao
        d.deleteAllMessages()
        d.deleteAllSessions()
        d.deleteAllConcepts()
        d.deleteAllCards()
        d.deleteAllPlanStates()
        d.deleteAllQuizAttempts()
        d.deleteAllSources()
        d.deleteAllWrongAnswers()
        d.deleteAllGoals()
        d.deleteAllGoalTasks()
        d.deleteAllGrowth()
        d.deleteAllEmbeddings()
        d.deleteAllLongMemory()
        d.deleteAllEvidence()
        d.deleteAllReminders()
        d.deleteAllDiagnosisRecords()
        d.deleteAllWeeklyReports()
        d.deleteAllDecks()
        d.deleteAllFeedCards()
    }

    /** 在真实主题 + 关动画 + 自适应容器里渲染页面。 */
    protected fun render(prefs: AppPreferences, content: @Composable () -> Unit) {
        // autoAdvance=true（见类注释）：暂停时钟 + 待处理帧会让一切
        // 内部 waitForIdle（setContent/performClick/performScrollTo/
        // 断言）超时。无限动画在 autoAdvance 时被框架策略取消，
        // 有限动画在等待 idle 时被虚拟时钟跑完，均不卡死。
        composeRule.mainClock.autoAdvance = true
        // setContent 内部等待 idle 若仍超时（异常的持续重组等），
        // 内容通常已组合；警告后继续，靠后续 settle + capture 出图，
        // 不让整例在渲染阶段就失败。
        runCatching {
            composeRule.setContent {
                PlenaraTheme(prefs) {
                    CompositionLocalProvider(
                        LocalMotionLevel provides "off",
                        LocalPageVisible provides true,
                    ) {
                        ProvideAdaptive {
                            Surface(
                                modifier = Modifier.fillMaxSize(),
                                color = MaterialTheme.colorScheme.background,
                            ) {
                                content()
                            }
                        }
                    }
                }
            }
        }.onFailure { e ->
            println("警告：setContent 未能等到 idle（${e.javaClass.simpleName}: ${e.message}），继续截图")
        }
        settle(500)
    }

    /**
     * 推进 compose 虚拟时钟。autoAdvance=true 时个别版本对手动推进
     * 有限制（抛 IllegalState），故失败时临时暂停时钟推进再恢复；
     * 任何失败只警告，不让整例失败。
     */
    protected fun advanceClock(milliseconds: Long) {
        runCatching { composeRule.mainClock.advanceTimeBy(milliseconds) }
            .onFailure {
                runCatching {
                    composeRule.mainClock.autoAdvance = false
                    try {
                        composeRule.mainClock.advanceTimeBy(milliseconds)
                    } finally {
                        composeRule.mainClock.autoAdvance = true
                    }
                }.onFailure { e ->
                    println("警告：推进时钟失败（${e.javaClass.simpleName}: ${e.message}）")
                }
            }
        idleMain()
    }

    /** 推进时钟 + 泵主 Looper + 短暂真实等待，让异步回流落地。 */
    protected fun settle(milliseconds: Long = 500) {
        advanceClock(milliseconds)
        idleMain()
        Thread.sleep(50)
        idleMain()
        advanceClock(100)
        idleMain()
    }

    /**
     * 等异步状态（Room/DataStore 的真实 IO 线程 + Main 上的 StateFlow）
     * 到达目标值。轮询时泵主 Looper；setContent 之后同时推进 compose
     * 时钟，让 LaunchedEffect / 重组有机会跑。
     */
    protected fun awaitCondition(
        description: String,
        pumpCompose: Boolean = true,
        timeoutMs: Long = 15_000,
        fatal: Boolean = true,
        condition: () -> Boolean,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            idleMain()
            if (pumpCompose) advanceClock(50)
            // condition 本身可能抛（节点查询的内部 idle 等待等），
            // 视为未满足继续轮询，不直接失败。
            if (runCatching { condition() }.getOrDefault(false)) return true
            Thread.sleep(20)
        }
        idleMain()
        if (runCatching { condition() }.getOrDefault(false)) return true
        if (fatal) {
            fail("等待超时：$description")
        } else {
            println("警告：等待超时（继续截图）：$description")
        }
        return false
    }

    /** 非致命等待：超时只警告，仍继续截图。 */
    protected fun awaitConditionOrWarn(
        description: String,
        timeoutMs: Long = 10_000,
        condition: () -> Boolean,
    ): Boolean = awaitCondition(
        description,
        timeoutMs = timeoutMs,
        fatal = false,
        condition = condition,
    )

    // ------------------------------------------------------------------
    // 节点交互容错：找不到文本只警告 + 继续截图，绝不让整例失败。
    // ------------------------------------------------------------------

    /**
     * ui-test-junit4（BOM 2024.12）无 runWithoutImplicitWait API，
     * 直接执行块：隐式同步超时由调用方 runCatching 降级为警告，
     * 截图主路径（decorView 同步绘制）不依赖节点同步。
     */
    private fun <T> withoutImplicitWait(block: () -> T): T = block()

    /** 文本节点是否存在（合并树优先，未合并树兜底）；查询异常视为不存在。 */
    protected fun nodeExists(text: String): Boolean =
        // fetchSemanticsNodes 带隐式同步等待，Robolectric 下可能
        // 超时；外层 runCatching 把超时降级为「不存在」，靠
        // settle/轮询泵送后重试。
        runCatching {
            withoutImplicitWait {
                composeRule.onAllNodesWithText(text)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }.getOrDefault(false) ||
            runCatching {
                withoutImplicitWait {
                    composeRule.onAllNodesWithText(text, useUnmergedTree = true)
                        .fetchSemanticsNodes().isNotEmpty()
                }
            }.getOrDefault(false)

    /** 断言的容错替代：找不到只警告，返回是否存在。 */
    protected fun warnIfMissing(text: String, context: String): Boolean {
        val exists = nodeExists(text)
        if (!exists) {
            println("警告：$context 未找到文本节点「$text」，仍继续截图")
        }
        return exists
    }

    /**
     * 等文本节点出现；仍没有则上滑查找（LazyColumn 离屏项未组合时
     * 语义树里不存在，滑入视口才组合）。返回是否找到。
     */
    private fun awaitNode(text: String): Boolean {
        if (awaitConditionOrWarn("文本节点出现：「$text」", timeoutMs = 5_000) {
                nodeExists(text)
            }
        ) {
            return true
        }
        repeat(6) {
            runCatching {
                withoutImplicitWait {
                    composeRule.onRoot().performTouchInput { swipeUp() }
                }
            }.onFailure { e ->
                println("警告：上滑查找「$text」失败（${e.javaClass.simpleName}: ${e.message}）")
            }
            settle(300)
            if (nodeExists(text)) return true
        }
        println("警告：上滑后仍未找到文本节点「$text」")
        return false
    }

    /** 容错点击文本节点（首个匹配）；失败只警告。 */
    protected fun clickText(text: String): Boolean {
        if (!awaitNode(text)) return false
        val clicked = runCatching {
            withoutImplicitWait {
                composeRule.onAllNodesWithText(text)[0].performClick()
            }
        }.recoverCatching {
            withoutImplicitWait {
                composeRule.onAllNodesWithText(text, useUnmergedTree = true)[0]
                    .performClick()
            }
        }.onFailure { e ->
            println("警告：点击「$text」失败（${e.javaClass.simpleName}: ${e.message}），继续截图")
        }.isSuccess
        settle(500)
        return clicked
    }

    /** 容错滚动到文本节点（首个匹配）；失败只警告。 */
    protected fun scrollToText(text: String): Boolean {
        if (!awaitNode(text)) return false
        val scrolled = runCatching {
            withoutImplicitWait {
                composeRule.onAllNodesWithText(text)[0].performScrollTo()
            }
        }.recoverCatching {
            withoutImplicitWait {
                composeRule.onAllNodesWithText(text, useUnmergedTree = true)[0]
                    .performScrollTo()
            }
        }.onFailure { e ->
            println("警告：滚动到「$text」失败（${e.javaClass.simpleName}: ${e.message}），继续截图")
        }.isSuccess
        settle(500)
        return scrolled
    }

    protected fun idleMain() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    /** 同步绘制 Activity 的 decorView 到位图（见 capture 注释）。 */
    private fun drawDecorView(): Bitmap {
        val decor = composeRule.activity.window.decorView
        if (decor.width <= 0 || decor.height <= 0) {
            // Robolectric 下窗口可能尚未 measure/layout：按显示
            // 指标（qualifiers w411dp-h891dp）手动量测布局一次，
            // 否则 draw 只会得到 0 尺寸/空白。
            val metrics = decor.resources.displayMetrics
            val width = metrics.widthPixels.coerceAtLeast(1)
            val height = metrics.heightPixels.coerceAtLeast(1)
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        }
        check(decor.width > 0 && decor.height > 0) {
            "decorView 尺寸为 0：${decor.width}x${decor.height}"
        }
        val bitmap = Bitmap.createBitmap(
            decor.width, decor.height, Bitmap.Config.ARGB_8888,
        )
        decor.draw(Canvas(bitmap))
        return bitmap
    }

    /** 抽样统计与左上角背景色不同的像素数，防空白图假绿。 */
    private fun sampledNonBackgroundPixels(bitmap: Bitmap): Int {
        val background = bitmap.getPixel(0, 0)
        val stepX = (bitmap.width / 64).coerceAtLeast(1)
        val stepY = (bitmap.height / 64).coerceAtLeast(1)
        var count = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                if (bitmap.getPixel(x, y) != background) count++
                x += stepX
            }
            y += stepY
        }
        return count
    }

    /**
     * 固定推进时钟后同步绘制 decorView 存 PNG，并断言位图非空、
     * 非纯色（真渲染出内容，而非空白图凑绿）。
     *
     * 不用 captureToImage：它内部先 forceRedraw——注册帧提交/
     * onDraw 回调并等一个帧驱动的绘制 pass（默认 2000ms 超时抛
     * ComposeTimeoutException）；Robolectric 没有帧循环、绘制
     * pass 永不发生（Compose 源码 RobolectricIdlingStrategy
     * 注明 "Draw passes don't happen"），故在 Robolectric 下
     * 每张必超时，与 autoAdvance、动画门控、waitForIdle 均无关。
     * 这正是 CI 26 张截图全败的根因（无状态的诊断卡/周报也败，
     * 排除 VM/DataStore 因素）。改走 View.draw(Canvas)：当前
     * 线程同步绘制，NATIVE graphics 模式真实栅格化，不等帧。
     */
    protected fun capture(page: String, dark: Boolean) {
        advanceClock(1_500)
        idleMain()
        Thread.sleep(100)
        idleMain()
        advanceClock(200)
        idleMain()
        val bitmap = runCatching { drawDecorView() }
            .recoverCatching { e ->
                println(
                    "警告：首次抓图失败（${e.javaClass.simpleName}: ${e.message}），" +
                        "settle 后重试：$page",
                )
                settle(500)
                drawDecorView()
            }.getOrThrow()
        assertTrue("截图位图为空：$page", bitmap.width > 0 && bitmap.height > 0)
        assertTrue(
            "截图为纯色空白图（未真渲染）：$page ${bitmap.width}x${bitmap.height}",
            sampledNonBackgroundPixels(bitmap) > 20,
        )
        // 主目录：系统属性（workflow/build.gradle.kts 均未设置）或
        // build/screenshots（相对 app 模块 = workflow 上传的
        // app/build/screenshots）。镜像一份到 build/screenshots，
        // 工作目录为仓库根时再镜像 app/build/screenshots，保证
        // workflow 的上传路径下一定有图。
        val primary = File(
            System.getProperty("plenara.screenshots.dir") ?: "build/screenshots",
        )
        val dirs = linkedSetOf(primary, File("build/screenshots"))
        if (File("app").isDirectory) dirs += File("app/build/screenshots")
        val fileName = "${page}_${if (dark) "dark" else "light"}.png"
        var written = 0
        for (dir in dirs) {
            runCatching {
                dir.mkdirs()
                val file = File(dir, fileName)
                file.outputStream().use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        "PNG 编码失败：${file.path}"
                    }
                }
                check(file.length() > 0) { "PNG 文件为空：${file.path}" }
                written++
                println(
                    "截图已保存：${file.absolutePath} " +
                        "(${bitmap.width}x${bitmap.height})",
                )
            }.onFailure { e ->
                println(
                    "警告：截图写入 ${dir.path} 失败" +
                        "（${e.javaClass.simpleName}: ${e.message}）",
                )
            }
        }
        assertTrue("截图未能写入任何目录：$page（尝试 ${dirs.map { it.path }}）", written > 0)
    }

    // ------------------------------------------------------------------
    // 假数据播种（时间锚定今天 00:00，见类注释）
    // ------------------------------------------------------------------

    /** 今天 00:00（本地时区）。 */
    protected val dayStart: Long
        get() = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private suspend fun seedFull() {
        val d = dao
        val day = dayStart
        val hour = 3_600_000L
        val dayMs = 24 * hour

        // 会话：3 个在用（1 置顶）+ 1 个回收站。
        val mainSessionId = d.insertSession(
            SessionEntity(
                title = "二次函数与判别式",
                createdAt = day - 2 * dayMs + 9 * hour,
                updatedAt = day + 9 * hour + 32 * 60_000L,
                pinned = true,
            ),
        )
        val englishSessionId = d.insertSession(
            SessionEntity(
                title = "定语从句练习",
                createdAt = day - dayMs + 20 * hour,
                updatedAt = day - dayMs + 20 * hour + 15 * 60_000L,
            ),
        )
        d.insertSession(
            SessionEntity(
                title = "牛顿第二定律",
                createdAt = day - 3 * dayMs + 8 * hour,
                updatedAt = day - 3 * dayMs + 8 * hour + 40 * 60_000L,
            ),
        )
        d.insertSession(
            SessionEntity(
                title = "旧草稿：文言文翻译",
                createdAt = day - 6 * dayMs,
                updatedAt = day - 5 * dayMs,
                deletedAt = day - 2 * dayMs + 10 * hour,
            ),
        )

        // 主会话消息流：用户提问 + 含公式/代码块/quiz 卡的助手回复。
        d.insertMessage(
            MessageEntity(
                sessionId = mainSessionId,
                role = "user",
                content = "判别式 Δ 到底决定了什么？给我一个能算的例子。",
                createdAt = day + 9 * hour + 30 * 60_000L,
            ),
        )
        val assistantId = d.insertMessage(
            MessageEntity(
                sessionId = mainSessionId,
                role = "assistant",
                content = ASSISTANT_MESSAGE,
                createdAt = day + 9 * hour + 32 * 60_000L,
                modelName = "deepseek-flash",
                promptTokens = 512,
                completionTokens = 256,
            ),
        )
        // quiz 已答对，卡片呈已答状态（含解析）。
        d.upsertQuizAttempt(
            QuizAttemptEntity(
                messageId = assistantId,
                selectedIndex = 1,
                correct = true,
                createdAt = day + 9 * hour + 35 * 60_000L,
                concept = "判别式",
            ),
        )
        // 前几天各一条消息：喂连续天数 / 活跃度图。
        d.insertMessage(
            MessageEntity(
                sessionId = englishSessionId,
                role = "user",
                content = "which 和 that 引导定语从句有什么区别？",
                createdAt = day - dayMs + 20 * hour,
            ),
        )
        d.insertMessage(
            MessageEntity(
                sessionId = englishSessionId,
                role = "assistant",
                content = "先看先行词：指人多用 who/that，指物用 which/that；" +
                    "非限制性定语从句不能用 that。",
                createdAt = day - dayMs + 20 * hour + 2 * 60_000L,
                modelName = "deepseek-flash",
                promptTokens = 384,
                completionTokens = 192,
            ),
        )
        d.insertMessage(
            MessageEntity(
                sessionId = mainSessionId,
                role = "user",
                content = "先复习一下配方法。",
                createdAt = day - 2 * dayMs + 9 * hour,
            ),
        )

        // 概念：掌握度分布 + 到期/未到期混合。
        listOf(
            ConceptEntity(
                name = "判别式", mastery = 0.82,
                lastReviewedAt = day - dayMs, nextReviewAt = day + 2 * dayMs,
                updatedAt = day, createdAt = day - 6 * dayMs,
                relationsJson = "[\"二次函数图像\",\"求根公式\"]",
            ),
            ConceptEntity(
                name = "二次函数图像", mastery = 0.64,
                misconception = "容易把开口方向和 a 的符号弄反",
                lastReviewedAt = day - 3 * dayMs, nextReviewAt = day - hour,
                updatedAt = day - dayMs, createdAt = day - 6 * dayMs,
            ),
            ConceptEntity(
                name = "求根公式", mastery = 0.45,
                lastReviewedAt = day - 4 * dayMs, nextReviewAt = day - 2 * hour,
                updatedAt = day - 2 * dayMs, createdAt = day - 5 * dayMs,
            ),
            ConceptEntity(
                name = "定语从句", mastery = 0.71,
                lastReviewedAt = day - dayMs, nextReviewAt = day + 3 * dayMs,
                updatedAt = day - dayMs, createdAt = day - 4 * dayMs,
            ),
            ConceptEntity(
                name = "牛顿第二定律", mastery = 0.30,
                lastReviewedAt = day - 5 * dayMs, nextReviewAt = day - 3 * hour,
                updatedAt = day - 3 * dayMs, createdAt = day - 7 * dayMs,
            ),
            ConceptEntity(
                name = "配方法", mastery = 0.92,
                lastReviewedAt = day - 2 * dayMs, nextReviewAt = day + 6 * dayMs,
                updatedAt = day - 2 * dayMs, createdAt = day - 8 * dayMs,
            ),
        ).forEach { d.upsertConcept(it) }

        // 闪卡：3 张到期 + 2 张未到期 + 1 张回收站。
        listOf(
            FlashcardEntity(
                front = "判别式 Δ 的公式是？", back = "Δ = b² − 4ac",
                concept = "判别式", createdAt = day - 5 * dayMs,
                nextReviewAt = day - 2 * hour, repetitions = 3,
                stability = 6.0, difficulty = 4.0, fsrsState = 1,
            ),
            FlashcardEntity(
                front = "Δ > 0 时二次方程有几个实根？", back = "两个不相等的实根",
                concept = "判别式", createdAt = day - 5 * dayMs,
                nextReviewAt = day - hour, repetitions = 2,
                stability = 4.0, difficulty = 5.0, fsrsState = 1,
            ),
            FlashcardEntity(
                front = "F = ma 中 a 的方向与什么相同？", back = "与合外力 F 的方向相同",
                concept = "牛顿第二定律", createdAt = day - 4 * dayMs,
                nextReviewAt = day - 30 * 60_000L, repetitions = 1,
                stability = 2.0, difficulty = 6.0, fsrsState = 1,
            ),
            FlashcardEntity(
                front = "非限制性定语从句能用 that 引导吗？", back = "不能，用 which / who",
                concept = "定语从句", createdAt = day - 3 * dayMs,
                nextReviewAt = day + 2 * dayMs, repetitions = 4,
                stability = 9.0, difficulty = 3.0, fsrsState = 1,
            ),
            FlashcardEntity(
                front = "顶点式 y = a(x−h)²+k 的顶点是？", back = "(h, k)",
                concept = "二次函数图像", createdAt = day - 2 * dayMs,
                nextReviewAt = day + 4 * dayMs, repetitions = 2,
                stability = 5.0, difficulty = 4.5, fsrsState = 1,
            ),
            FlashcardEntity(
                front = "旧卡：三角函数诱导公式", back = "奇变偶不变，符号看象限",
                concept = "三角函数", createdAt = day - 9 * dayMs,
                nextReviewAt = day - dayMs,
                deletedAt = day - dayMs + 12 * hour,
            ),
        ).forEach { d.insertCard(it) }

        // 错题：待攻克 / 变式中 / 已攻克各一 + 1 道回收站。
        listOf(
            WrongAnswerEntity(
                question = "方程 x² − 4x + 4 = 0 的根的情况是？",
                optionsJson = "[\"两个不等实根\",\"两个相等实根\",\"无实根\",\"无法判断\"]",
                selectedIndex = 0, answerIndex = 1,
                explanation = "Δ = 16 − 16 = 0，两个相等实根。",
                concept = "判别式", createdAt = day - 2 * dayMs,
                state = WrongStates.PENDING,
            ),
            WrongAnswerEntity(
                question = "y = −2x² + 3 的开口方向与顶点是？",
                optionsJson = "[\"向上，(0,3)\",\"向下，(0,3)\",\"向下，(3,0)\",\"向上，(3,0)\"]",
                selectedIndex = 0, answerIndex = 1,
                explanation = "a = −2 < 0 开口向下，顶点 (0, 3)。",
                concept = "二次函数图像", createdAt = day - 3 * dayMs,
                state = WrongStates.VARIANT, variantCount = 1,
            ),
            WrongAnswerEntity(
                question = "which 引导的非限制性定语从句指代什么？",
                optionsJson = "[\"先行词\",\"整个主句\",\"谓语动词\",\"宾语\"]",
                selectedIndex = 2, answerIndex = 1,
                explanation = "which 可指代整个主句内容。",
                concept = "定语从句", createdAt = day - 5 * dayMs,
                mastered = true, state = WrongStates.CONQUERED,
                conqueredAt = day - dayMs, variantCount = 2,
                variantCorrectCount = 2,
            ),
            WrongAnswerEntity(
                question = "旧错题：被动语态结构",
                optionsJson = "[\"be + 过去分词\",\"have + 过去分词\"]",
                selectedIndex = 1, answerIndex = 0,
                explanation = "被动语态是 be + 过去分词。",
                concept = "被动语态", createdAt = day - 8 * dayMs,
                deletedAt = day - 3 * dayMs,
            ),
        ).forEach { d.insertWrongAnswer(it) }

        // 目标 + 今日任务。
        val goalId = d.insertGoal(
            GoalEntity(
                title = "两周攻克二次函数",
                deadlineAt = day + 14 * dayMs,
                dailyMinutes = 30,
                createdAt = day - 3 * dayMs,
            ),
        )
        d.insertGoal(
            GoalEntity(
                title = "英语定语从句专项",
                deadlineAt = day + 21 * dayMs,
                dailyMinutes = 20,
                createdAt = day - 2 * dayMs,
            ),
        )
        val todayKey = Growth.todayKey()
        listOf(
            GoalTaskEntity(
                goalId = goalId, title = "复习判别式并做 5 道变式题",
                dateKey = todayKey, done = true, xpAwarded = true,
                createdAt = day - dayMs,
            ),
            GoalTaskEntity(
                goalId = goalId, title = "整理二次函数图像错题",
                dateKey = todayKey, done = false,
                createdAt = day - dayMs,
            ),
            GoalTaskEntity(
                goalId = goalId, title = "预习一元二次不等式",
                dateKey = todayKey, done = false,
                createdAt = day - dayMs,
            ),
        ).forEach { d.insertGoalTask(it) }

        // 资料：2 份在用 + 1 份回收站。
        d.insertSource(
            SourceEntity(
                title = "二次函数讲义（节选）",
                content = "判别式 Δ = b² − 4ac 决定二次方程实根的个数……",
                createdAt = day - 4 * dayMs, updatedAt = day - 4 * dayMs,
                origin = "文件",
            ),
        )
        d.insertSource(
            SourceEntity(
                title = "定语从句笔记",
                content = "关系代词 which / who / that 的选用规则……",
                createdAt = day - 2 * dayMs, updatedAt = day - dayMs,
                origin = "粘贴",
            ),
        )
        d.insertSource(
            SourceEntity(
                title = "过期资料：旧课表",
                content = "（已删除的示例资料）",
                createdAt = day - 10 * dayMs, updatedAt = day - 10 * dayMs,
                origin = "粘贴", deletedAt = day - 4 * dayMs,
            ),
        )

        // 成长：等级/XP/连续天数/徽章（badgesJson 为 id -> 解锁时刻）。
        d.upsertGrowth(
            GrowthEntity(
                xp = 1280,
                streakDays = 6,
                freezeCount = 1,
                lastActiveDateKey = todayKey,
                badgesJson = "{\"first_steps\":${day - 6 * dayMs}," +
                    "\"first_quiz\":${day - 5 * dayMs}}",
                totalQuizCorrect = 42,
                totalReviews = 87,
                totalTasksDone = 15,
            ),
        )
    }

    companion object {
        /**
         * 假模型配置。encryptedKey 是不可解密的占位串：hasKey 为 true
         * （UI 显示「已就绪」），KeystoreCrypto.decrypt 失败返回 null，
         * 掩码显示为空；测试从不触发任何网络请求。
         */
        val FAKE_PROFILE = ProviderProfile(
            id = "screenshot-profile",
            name = "深度求索 Flash",
            baseUrl = "https://api.deepseek.com",
            model = "deepseek-flash",
            encryptedKey = "screenshot:fake",
            providerId = "deepseek",
        )

        /** 助手假消息：Markdown + 块公式 + 代码块 + plenara-quiz 卡。 */
        val ASSISTANT_MESSAGE: String = listOf(
            "判别式决定实根个数。先看公式：",
            "",
            "\$\$\\Delta = b^2 - 4ac\$\$",
            "",
            "用代码验证 \$x^2 - 5x + 6 = 0\$：",
            "",
            "```python",
            "a, b, c = 1, -5, 6",
            "print(b*b - 4*a*c)  # 1 > 0，两个不等实根",
            "```",
            "",
            "来测一下：",
            "",
            "```plenara-quiz",
            "{\"question\":\"方程 x² − 5x + 6 = 0 的根的情况是？\"," +
                "\"options\":[\"两个相等实根\",\"两个不等实根\",\"无实根\",\"一个实根\"]," +
                "\"answerIndex\":1," +
                "\"explanation\":\"Δ = 25 − 24 = 1 > 0，两个不等实根。\"," +
                "\"concept\":\"判别式\"}",
            "```",
        ).joinToString("\n")

        /** 诊断结果卡假数据（无状态组件直传）。 */
        fun fakeDiagnosisResult(): DiagnosisResult = DiagnosisResult(
            topic = "二次函数",
            concepts = listOf(
                ConceptDiagnosis(
                    concept = "配方法", verdict = ConceptVerdict.MASTERED,
                    correct = 2, total = 2, masteryEstimate = 0.92,
                ),
                ConceptDiagnosis(
                    concept = "判别式", verdict = ConceptVerdict.SHAKY,
                    correct = 1, total = 2, masteryEstimate = 0.55,
                ),
                ConceptDiagnosis(
                    concept = "二次函数图像", verdict = ConceptVerdict.GAP,
                    correct = 0, total = 2, masteryEstimate = 0.18,
                ),
            ),
            path = listOf(
                LearningPathStep(
                    concept = "配方法", action = "跳过",
                    reason = "诊断全对，直接进入判别式。",
                ),
                LearningPathStep(
                    concept = "判别式", action = "重点补齐",
                    reason = "会算 Δ，但与根个数的对应还不稳。",
                ),
                LearningPathStep(
                    concept = "二次函数图像", action = "从零学",
                    reason = "开口方向与顶点概念空白，先补图像直觉。",
                ),
            ),
            correctCount = 3,
            totalCount = 6,
            summary = "配方法已掌握，判别式不稳，图像概念空白。",
        )

        /** 周报假数据（无状态组件直传；日期键固定，不随运行日漂移）。 */
        fun fakeWeeklyReport(): WeeklyReportData = WeeklyReportData(
            stats = WeeklyStats(
                weekStartKey = "2026-12-14",
                weekEndKey = "2026-12-20",
                activeDays = 5,
                studyMinutesApprox = 186,
                messageCount = 64,
                quizTotal = 18,
                quizCorrect = 14,
                reviewCount = 87,
                newConcepts = listOf("判别式", "定语从句"),
                conqueredCount = 3,
                wrongPending = 2,
                forgettingRisks = listOf(
                    ForgettingRisk(
                        concept = "牛顿第二定律", mastery = 0.30,
                        retention = 0.42, daysSinceLearned = 7,
                        overdue = true,
                    ),
                    ForgettingRisk(
                        concept = "求根公式", mastery = 0.45,
                        retention = 0.58, daysSinceLearned = 5,
                        overdue = true,
                    ),
                ),
                streakDays = 6,
                xpGained = 320,
            ),
            headline = "判别式攻克在即，物理概念需要抢救",
            bodyMarkdown = "本周活跃 5 天，答题正确率 78%。",
            suggestions = listOf(
                "先复习牛顿第二定律，再开新主题。",
                "判别式做 5 道变式题巩固对应关系。",
            ),
        )
    }
}
