package com.plenara.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.plenara.app.ui.AppLockSettingsContent
import com.plenara.app.ui.DataPolicyRulesSettingsContent
import com.plenara.app.ui.DiagnosisEntryCard
import com.plenara.app.ui.DiagnosisResultCard
import com.plenara.app.ui.PIconKind
import com.plenara.app.ui.SettingsSection
import com.plenara.app.ui.StorageUsageSettingsContent
import com.plenara.app.ui.TrashSettingsContent
import com.plenara.app.ui.WeeklyReportDetail
import com.plenara.app.agent.PlotData
import com.plenara.app.agent.PlotFunction
import com.plenara.app.agent.PlotParam
import com.plenara.app.agent.PlotPoint
import com.plenara.app.ui.PlotCard
import com.plenara.app.agent.BoardItem
import com.plenara.app.agent.BoardKind
import com.plenara.app.agent.SimParam
import com.plenara.app.agent.SimSpec
import com.plenara.app.ui.SimCard
import com.plenara.app.ui.Whiteboard
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 诊断卡 / 周报 / 回收站 / 存储用量 / 应用锁，亮 + 深各一张。
 *
 * 诊断卡与周报详情是无状态组件，直接传假数据；回收站 / 存储用量 /
 * 应用锁在生产里是「资料与数据」详情页深处的分区（第 20-22 区），
 * 无页面级入口，故渲染其 internal 子组件并套真实 SettingsSection
 * 外框还原上下文（不抽取、不改生产代码）。应用锁的 PIN 解锁遮罩
 * （PlenaraApp 内部 private AppLockOverlay）无入口，拍设置区
 * 「已启用」状态，见交付说明。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class DataCardsScreenshotTest : ScreenshotTestBase() {

    @Test
    fun diagnosis_light() = diagnosis(dark = false)

    @Test
    fun diagnosis_dark() = diagnosis(dark = true)

    private fun diagnosis(dark: Boolean) {
        render(fakePrefs(dark)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                DiagnosisEntryCard(
                    topic = "二次函数",
                    onTopicChange = {},
                    onStart = {},
                    modeLabel = "手动",
                    lastResultSummary = "上次诊断：答对 3/6，图像概念空白",
                )
                DiagnosisResultCard(
                    result = fakeDiagnosisResult(),
                    onStartLearning = {},
                    onRetest = {},
                )
            }
        }
        capture("diagnosis", dark)
    }

    @Test
    fun weekly_report_light() = weeklyReport(dark = false)

    @Test
    fun weekly_report_dark() = weeklyReport(dark = true)

    private fun weeklyReport(dark: Boolean) {
        render(fakePrefs(dark)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                WeeklyReportDetail(
                    report = fakeWeeklyReport(),
                    onSaveToNotes = {},
                    onShare = {},
                )
            }
        }
        capture("weekly_report", dark)
    }

    @Test
    fun trash_light() = trash(dark = false)

    @Test
    fun trash_dark() = trash(dark = true)

    private fun trash(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        render(prefs) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                SettingsSection(
                    title = "回收站",
                    icon = PIconKind.Database,
                    collapsible = true,
                    motionLevel = "off",
                ) {
                    TrashSettingsContent(viewModel = vm, prefs = prefs)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        // 回收站四类流是 WhileSubscribed，等播种的已删项回流。
        awaitCondition("回收站假数据回流") {
            vm.trashSessions.value.isNotEmpty() &&
                vm.trashSources.value.isNotEmpty() &&
                vm.trashWrong.value.isNotEmpty() &&
                vm.trashCards.value.isNotEmpty()
        }
        capture("trash", dark)
    }

    @Test
    fun storage_light() = storage(dark = false)

    @Test
    fun storage_dark() = storage(dark = true)

    private fun storage(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        // 测试侧修复 storage 的 IllegalState/超时：生产
        // StorageUsageSettingsContent 靠 LaunchedEffect(Unit) 触发
        // refreshStorage，扫描期间显示无限动画的
        // CircularProgressIndicator；旧时钟策略（autoAdvance=false
        // + capture 里 waitForIdle）下这会卡死/抛错。生产分类 key
        // 是固定五项（cache/generated/images/database/other），
        // 无重复 key；状态机有 loading 守卫。故改为渲染前先显式
        // 触发扫描并等它完成（非致命），首帧即有分类数据；渲染后
        // LaunchedEffect 会再刷新一次（分类保留、仅 loading 置位），
        // 再非致命等它落定，超时也照常截图（capture 不再
        // waitForIdle，转圈不会卡住抓图）。
        vm.refreshStorage()
        awaitConditionOrWarn("存储预扫描完成", timeoutMs = 10_000) {
            val state = vm.storageState.value
            !state.loading && state.categories.isNotEmpty()
        }
        render(prefs) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                SettingsSection(
                    title = "存储用量",
                    icon = PIconKind.Chart,
                    collapsible = true,
                    motionLevel = "off",
                ) {
                    StorageUsageSettingsContent(viewModel = vm, prefs = prefs)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        // 等渲染后 LaunchedEffect 触发的二次扫描落定再拍（非致命：
        // 超时只警告仍截图）。各分类字节数是沙盒真实占用，量级
        // 稳定、数值不作断言。
        awaitConditionOrWarn("存储扫描完成", timeoutMs = 10_000) {
            val state = vm.storageState.value
            !state.loading && state.categories.isNotEmpty()
        }
        warnIfMissing("存储用量", "存储用量")
        capture("storage", dark)
    }

    @Test
    fun app_lock_light() = appLock(dark = false)

    @Test
    fun app_lock_dark() = appLock(dark = true)

    private fun appLock(dark: Boolean) {
        val (vm, prefs) = prepare(dark, appLockEnabled = true)
        render(prefs) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                SettingsSection(
                    title = "应用锁与数据制度",
                    icon = PIconKind.Shield,
                    collapsible = true,
                    motionLevel = "off",
                ) {
                    DataPolicyRulesSettingsContent(
                        viewModel = vm,
                        prefs = prefs,
                    )
                    Spacer(Modifier.height(20.dp))
                    AppLockSettingsContent(viewModel = vm, prefs = prefs)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        // 与生产分区一致地包含数据制度，再滚到应用锁区入镜
        // （容错滚动：找不到只警告，仍截图）。
        scrollToText("应用锁已启用")
        capture("app_lock", dark)
    }

    @Test
    fun plot_card_light() = plotCard(dark = false)

    @Test
    fun plot_card_dark() = plotCard(dark = true)

    private fun plotCard(dark: Boolean) {
        render(fakePrefs(dark)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                PlotCard(
                    plot = PlotData(
                        title = "二次函数",
                        xMin = -5.0, xMax = 5.0, yMin = null, yMax = null,
                        functions = listOf(
                            PlotFunction("a*x^2+b*x+c", "f(x)"),
                            PlotFunction("2*x+1", "切线"),
                        ),
                        points = listOf(PlotPoint(0.0, 1.0, "截距")),
                        segments = emptyList(),
                        params = listOf(
                            PlotParam("a", -2.0, 2.0, 1.0, 0.1),
                            PlotParam("b", -3.0, 3.0, 0.0, 0.1),
                            PlotParam("c", -3.0, 3.0, 1.0, 0.1),
                        ),
                    ),
                )
            }
        }
        capture("plot_card", dark)
    }

    @Test
    fun sim_card_light() = simCard(dark = false)

    @Test
    fun sim_card_dark() = simCard(dark = true)

    private fun simCard(dark: Boolean) {
        render(fakePrefs(dark)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                SimCard(
                    spec = SimSpec(
                        title = "斜抛运动",
                        kind = "projectile",
                        params = listOf(
                            SimParam("v0", "初速度", 1.0, 50.0, 20.0, 0.5, "m/s"),
                            SimParam("angle", "抛射角", 0.0, 90.0, 45.0, 1.0, "°"),
                            SimParam("g", "重力加速度", 1.0, 25.0, 9.8, 0.1, "m/s²"),
                        ),
                        note = "拖角度看射程变化",
                    ),
                )
            }
        }
        capture("sim_card", dark)
    }

    @Test
    fun whiteboard_light() = whiteboard(dark = false)

    @Test
    fun whiteboard_dark() = whiteboard(dark = true)

    private fun whiteboard(dark: Boolean) {
        render(fakePrefs(dark)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Whiteboard(
                    items = listOf(
                        BoardItem(
                            BoardKind.TEXT, "斜抛：水平匀速，竖直匀加速",
                            0.06f, 0.08f,
                        ),
                        BoardItem(
                            BoardKind.FORMULA, "R = v_0^2 sin 2\\theta / g",
                            0.06f, 0.3f,
                        ),
                        BoardItem(
                            BoardKind.SHAPE, "", 0.08f, 0.55f, 0.5f, 0.85f,
                            shape = "rect",
                        ),
                        BoardItem(
                            BoardKind.ARROW, "速度方向", 0.55f, 0.8f, 0.9f, 0.55f,
                        ),
                    ),
                )
            }
        }
        capture("whiteboard", dark)
    }
}
