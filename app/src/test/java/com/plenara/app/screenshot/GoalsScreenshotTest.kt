package com.plenara.app.screenshot

import com.plenara.app.agent.Goals
import com.plenara.app.data.GoalEntity
import com.plenara.app.ui.GoalsScreen
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v0.18 目标页截图：追踪中（含子任务/关联概念进度）+ 创建分类 +
 * 已完成，亮 + 深各一张。基座已播种 2 个旧目标，这里再补
 * 带子任务的考试目标与一个已完成习惯目标。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class GoalsScreenshotTest : ScreenshotTestBase() {

    @Test
    fun goals_light() = goals(dark = false)

    @Test
    fun goals_dark() = goals(dark = true)

    private fun goals(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        val dayMs = 86_400_000L
        runBlocking {
            dao.insertGoal(
                GoalEntity(
                    title = "期末数学冲到 120 分",
                    deadlineAt = dayStart + 18 * dayMs,
                    dailyMinutes = 45,
                    createdAt = dayStart - 5 * dayMs,
                    category = "考试",
                    notes = "重点补二次函数与判别式，错题每周清一次。",
                    subtasksJson = Goals.subtasksToJson(
                        listOf(
                            Goals.Subtask(
                                "s1", "整理二次函数错题",
                                done = true, xpAwarded = true,
                            ),
                            Goals.Subtask(
                                "s2", "判别式专项 20 题",
                                done = true, xpAwarded = true,
                            ),
                            Goals.Subtask("s3", "做一套模拟卷并复盘"),
                            Goals.Subtask("s4", "考前过一遍公式清单"),
                        ),
                    ),
                    linkedConceptsJson = Goals.linkedConceptsToJson(
                        listOf("判别式", "二次函数图像"),
                    ),
                    updatedAt = dayStart,
                ),
            )
            dao.insertGoal(
                GoalEntity(
                    title = "每天背 20 个单词",
                    createdAt = dayStart - 20 * dayMs,
                    category = "习惯",
                    subtasksJson = Goals.subtasksToJson(
                        listOf(
                            Goals.Subtask(
                                "h1", "坚持满 14 天",
                                done = true, xpAwarded = true,
                            ),
                        ),
                    ),
                    completedAt = dayStart - dayMs,
                    xpAwarded = true,
                    updatedAt = dayStart - dayMs,
                ),
            )
        }
        render(prefs) {
            GoalsScreen(viewModel = vm, onBack = {})
        }
        awaitCondition("目标假数据回流") {
            vm.goals.value.size >= 4 &&
                vm.goals.value.any { it.category == "考试" }
        }
        capture("goals", dark)
    }
}
