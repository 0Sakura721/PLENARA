package com.plenara.app.screenshot

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.plenara.app.ui.SettingsScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 我的 / 设置五分类列表 / 设置详情（外观与动效）/ 模型配置，亮 + 深各一张。
 *
 * 「我的」即 SettingsScreen 首页（资料头 + 模型状态 + 五分类导航 +
 * 成长区）；五分类列表与它同页，故滚动到分类区再拍，避免两张重复。
 * 详情与模型配置经真实点击分类行进入（分类状态是页面内部
 * rememberSaveable，无外部入口可直达）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class SettingsPagesScreenshotTest : ScreenshotTestBase() {

    @Test
    fun mine_light() = mine(dark = false)

    @Test
    fun mine_dark() = mine(dark = true)

    private fun mine(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        render(prefs) { SettingsScreen(viewModel = vm) }
        awaitCondition("我的页成长数据回流") { vm.growth.value.xp > 0 }
        capture("mine", dark)
    }

    @Test
    fun settings_categories_light() = categories(dark = false)

    @Test
    fun settings_categories_dark() = categories(dark = true)

    private fun categories(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        render(prefs) { SettingsScreen(viewModel = vm) }
        awaitCondition("设置页成长数据回流") { vm.growth.value.xp > 0 }
        // 滚到五分类列表（模型与 Agent / 学习偏好 / 外观与动效 /
        // 资料与数据 / 关于）完整入镜。
        composeRule.onNodeWithText("关于").performScrollTo()
        composeRule.mainClock.advanceTimeBy(500)
        idleMain()
        capture("settings_categories", dark)
    }

    @Test
    fun settings_detail_light() = detail(dark = false)

    @Test
    fun settings_detail_dark() = detail(dark = true)

    private fun detail(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        render(prefs) { SettingsScreen(viewModel = vm) }
        awaitCondition("设置页成长数据回流") { vm.growth.value.xp > 0 }
        // 设置详情一例：外观与动效（动效强度/风格预设/聊天背景…）。
        composeRule.onNodeWithText("外观与动效").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        idleMain()
        composeRule.onNodeWithText("动效强度").assertExists()
        capture("settings_detail", dark)
    }

    @Test
    fun model_config_light() = modelConfig(dark = false)

    @Test
    fun model_config_dark() = modelConfig(dark = true)

    private fun modelConfig(dark: Boolean) {
        val (vm, prefs) = prepare(dark)
        render(prefs) { SettingsScreen(viewModel = vm) }
        awaitCondition("设置页成长数据回流") { vm.growth.value.xp > 0 }
        // 模型配置在「模型与 Agent」详情首区（ModelConfigSection）。
        composeRule.onNodeWithText("模型与 Agent").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        idleMain()
        composeRule.onNodeWithText("配置名称").assertExists()
        capture("model_config", dark)
    }
}
