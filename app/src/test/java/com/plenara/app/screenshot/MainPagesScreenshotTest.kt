package com.plenara.app.screenshot

import com.plenara.app.data.ConceptEvidenceCount
import com.plenara.app.ui.CoursesScreen
import com.plenara.app.ui.HomeScreen
import com.plenara.app.ui.ReviewScreen
import com.plenara.app.ui.SessionScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 学习舱 / 课程 / 问老师空状态 / 问老师消息流 / 复习，亮 + 深各一张。
 * 页面入口只收 ViewModel，故走真实 VM + DAO 播种（见基座注释）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class MainPagesScreenshotTest : ScreenshotTestBase() {

    @Test
    fun home_light() = home(dark = false)

    @Test
    fun home_dark() = home(dark = true)

    private fun home(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        render(prefs) {
            HomeScreen(
                viewModel = vm,
                onOpenSession = {},
                onStartReview = {},
                onOpenSettings = {},
                diagnosisLastSummary = "上次诊断：二次函数 · 答对 3/6",
                weeklyReport = fakeWeeklyReport(),
            )
        }
        // growth 是 WhileSubscribed，订阅后才回流；等假数据齐了再拍，
        // 避免拍到 XP=0 的首帧。
        awaitCondition("学习舱假数据回流") {
            vm.sessions.value.isNotEmpty() && vm.growth.value.xp > 0
        }
        capture("home", dark)
    }

    @Test
    fun courses_light() = courses(dark = false)

    @Test
    fun courses_dark() = courses(dark = true)

    private fun courses(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        render(prefs) {
            CoursesScreen(
                viewModel = vm,
                onOpenDeck = {},
                onAskTeacher = {},
                onOpenSession = {},
                onCreateCourse = {},
                onOpenSources = {},
                onOpenDeckLibrary = {},
                onOpenPbl = {},
                onStartReview = {},
            )
        }
        awaitCondition("课程页假数据回流") {
            vm.sessions.value.isNotEmpty() && vm.concepts.value.isNotEmpty()
        }
        capture("courses", dark)
    }

    @Test
    fun session_empty_light() = sessionEmpty(dark = false)

    @Test
    fun session_empty_dark() = sessionEmpty(dark = true)

    private fun sessionEmpty(dark: Boolean) {
        // 真空状态：不播种、无会话打开（currentSessionId=null）。
        val (vm, prefs) = prepare(dark, seedFull = false)
        render(prefs) {
            SessionScreen(viewModel = vm, onOpenSettings = {})
        }
        // 容错：找不到空状态文案只警告，仍截图（不让整例失败）。
        awaitConditionOrWarn("学习空状态文案出现", timeoutMs = 5_000) {
            nodeExists("你想真正搞懂什么？")
        }
        warnIfMissing("你想真正搞懂什么？", "学习空状态")
        capture("session_empty", dark)
    }

    @Test
    fun session_messages_light() = sessionMessages(dark = false)

    @Test
    fun session_messages_dark() = sessionMessages(dark = true)

    private fun sessionMessages(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        render(prefs) {
            SessionScreen(viewModel = vm, onOpenSettings = {})
        }
        // 打开播种的主会话（置顶会话），等消息流回流。
        // 假消息含 Markdown + 块公式 + 代码块 + plenara-quiz 卡（已答）。
        awaitCondition("会话列表回流") { vm.sessions.value.isNotEmpty() }
        val mainSession = vm.sessions.value.first { it.title == "二次函数与判别式" }
        vm.openSession(mainSession.id)
        awaitCondition("消息流回流") { vm.messages.value.size >= 2 }
        capture("session_messages", dark)
    }

    @Test
    fun review_light() = review(dark = false)

    @Test
    fun review_dark() = review(dark = true)

    private fun review(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        render(prefs) {
            ReviewScreen(
                viewModel = vm,
                evidenceCounts = mapOf(
                    "判别式" to ConceptEvidenceCount(
                        concept = "判别式", count = 5, lastAt = dayStart,
                    ),
                    "二次函数图像" to ConceptEvidenceCount(
                        concept = "二次函数图像", count = 2, lastAt = dayStart,
                    ),
                ),
            )
        }
        awaitCondition("复习页假数据回流") {
            vm.flashcards.value.isNotEmpty() && vm.concepts.value.isNotEmpty()
        }
        capture("review", dark)
    }
}
