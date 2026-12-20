package com.plenara.app.screenshot

import com.plenara.app.data.FeedCardEntity
import com.plenara.app.ui.FeedScreen
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v0.18 动态页截图（亮 + 深）：真实 ViewModel + DAO 播种卡片。
 * 关掉打开自动更新，避免假 profile 触发真实模型请求；
 * brief 写一条真实方针，卡片含模型卡 + 本地卡 + 新卡角标。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class FeedScreenshotTest : ScreenshotTestBase() {

    @Test
    fun feed_light() = feed(dark = false)

    @Test
    fun feed_dark() = feed(dark = true)

    private fun feed(dark: Boolean) {
        // brief/关自动生成经 prepare 同步写入 prefs，不用
        // vm.updatePrefs：其 180ms 合并 flush 是异步延迟写，
        // 可能在本例结束后才落地，覆盖后续用例播种的 prefs
        // （v0.18 ExportImport prefs 加载超时回归）。
        val (vm, prefs) = prepare(
            dark,
            feedBrief = "多推能动手的实验和错题变式，冷知识偶尔来一条。",
        )
        val now = System.currentTimeMillis()
        runBlocking {
            dao.deleteAllFeedCards()
            dao.insertFeedCard(
                FeedCardEntity(
                    type = "experiment",
                    title = "拖一拖：单摆周期只和摆长有关吗",
                    body = "把摆长从 0.5m 拉到 2m，周期大约变成几倍？" +
                        "先预测，再打开实验验证 \$T=2\\pi\\sqrt{L/g}\$。",
                    topic = "单摆",
                    why = "你最近在学简谐运动，实验比公式更记得住。",
                    actionPrompt = "给我单摆实验",
                    source = "model",
                    loved = true,
                    seen = true,
                    createdAt = now - 3_600_000L,
                ),
            )
            dao.insertFeedCard(
                FeedCardEntity(
                    type = "review",
                    title = "有 5 项复习到期了",
                    body = "按遗忘曲线，这些内容现在复习收益最高。" +
                        "包括：判别式大于零说明什么？；韦达定理。",
                    topic = "判别式",
                    why = "本地数据：到期复习共 5 项。",
                    actionPrompt = "带我复习",
                    source = "local",
                    seen = true,
                    createdAt = now - 7_200_000L,
                ),
            )
        }
        awaitCondition("动态方针到达 ViewModel") {
            vm.prefs.value.feedBrief.isNotBlank() &&
                !vm.prefs.value.feedAutoGenerate
        }
        render(prefs) {
            FeedScreen(
                viewModel = vm,
                onBack = {},
                onStartCard = {},
                onDiscussCard = {},
            )
        }
        awaitCondition("动态卡片回流") { vm.feedCards.value.size >= 2 }
        // 打开后插入一张未看卡，保留「新」角标入镜
        // （markFeedSeen 只在打开/离开时跑）。
        runBlocking {
            dao.insertFeedCard(
                FeedCardEntity(
                    type = "daily_quiz",
                    title = "今日一题：判别式的符号",
                    body = "二次方程 \$x^2-4x+3=0\$ 的判别式是多少？" +
                        "它说明根的情况如何？先自己算，再点立即开始对答案。",
                    topic = "判别式",
                    why = "判别式掌握度 42%，且昨天错过同类题。",
                    actionPrompt = "出题考我判别式",
                    source = "model",
                    seen = false,
                    createdAt = now,
                ),
            )
        }
        awaitCondition("新卡回流") { vm.feedCards.value.size >= 3 }
        capture("feed", dark)
    }
}
