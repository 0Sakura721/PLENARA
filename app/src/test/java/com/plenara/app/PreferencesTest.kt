package com.plenara.app

import com.plenara.app.data.AppPreferences
import com.plenara.app.data.ModelSlot
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.SourceFolder
import com.plenara.app.data.TutorProfile
import com.plenara.app.data.appPreferencesFromJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Preferences 纯 JVM 部分：默认值/activeProfile 回退/畸形 JSON 容错。
 * toJson 与 appPreferencesFromJson 的有效 JSON 路径（字段钳制、枚举兜底、
 * 迁移种子）内部走 org.json，JVM 单测里是 android stub，跳过；
 * 畸形输入返回全默认值在真机与 JVM 均成立。
 */
class PreferencesTest {

    private fun profile(id: String, encryptedKey: String = "") = ProviderProfile(
        id = id,
        name = "配置$id",
        baseUrl = "https://api.deepseek.com",
        model = "deepseek-flash",
        encryptedKey = encryptedKey,
    )

    @Test
    fun defaults_keyFields() {
        val prefs = AppPreferences()
        assertEquals("system", prefs.themeMode)
        assertEquals("manual", prefs.diagnosisMode)
        assertEquals("high", prefs.deepSeekThinking)
        assertEquals(8, prefs.agentToolRounds)
        assertEquals(30, prefs.trashRetentionDays)
        assertEquals(0, prefs.maxTokens)
        assertEquals("[]", prefs.customToolsJson)
        assertEquals("[]", prefs.mcpServersJson)
        assertTrue(prefs.profiles.isEmpty())
        assertEquals(6, prefs.quickPrompts.size)
        assertTrue(prefs.weeklyReportMondayHint)
        assertFalse(prefs.appLockEnabled)
        assertFalse(prefs.backupEncryptEnabled)
    }

    @Test
    fun fromJson_malformedFallsBackToDefaults() {
        assertEquals(AppPreferences(), appPreferencesFromJson(""))
        assertEquals(AppPreferences(), appPreferencesFromJson("不是 JSON"))
        assertEquals(AppPreferences(), appPreferencesFromJson("{坏掉"))
        assertEquals(AppPreferences(), appPreferencesFromJson("[1,2,3]"))
    }

    @Test
    fun activeProfile_matchStaleAndEmpty() {
        assertNull(AppPreferences().activeProfile())
        val prefs = AppPreferences(
            profiles = listOf(profile("a"), profile("b")),
            activeProfileId = "b",
        )
        assertEquals("b", prefs.activeProfile()!!.id)
        // id 已失效时回退到第一个配置，而不是返回 null。
        assertEquals("a", prefs.copy(activeProfileId = "已删除").activeProfile()!!.id)
        assertEquals("a", prefs.copy(activeProfileId = "").activeProfile()!!.id)
    }

    @Test
    fun providerProfile_hasKeyAndDefaults() {
        assertFalse(profile("a").hasKey)
        assertFalse(profile("a", encryptedKey = "   ").hasKey)
        assertTrue(profile("a", encryptedKey = "enc:xyz").hasKey)
        val p = profile("a")
        assertEquals("deepseek", p.providerId)
        assertEquals("fallback", p.multiModelMode)
        assertTrue(p.visionEnabled)
        assertFalse(p.toolCallEnabled)
        assertTrue(p.keyPool.isEmpty())
    }

    @Test
    fun defaultTutors_rosterAndEnabledCount() {
        val tutors = TutorProfile.DEFAULT_TUTORS
        assertEquals(listOf("lead", "critic", "examples", "examiner"), tutors.map { it.id })
        assertEquals(3, tutors.count { it.enabled })
        assertFalse(tutors.first { it.id == "examiner" }.enabled)
        assertTrue(tutors.all { it.name.isNotBlank() && it.prompt.isNotBlank() })
        // 默认偏好直接引用同一份名册。
        assertEquals(tutors, AppPreferences().tutors)
    }

    @Test
    fun copy_doesNotMutateOriginal() {
        val prefs = AppPreferences()
        val changed = prefs.copy(themeMode = "dark", agentToolRounds = 3)
        assertEquals("dark", changed.themeMode)
        assertEquals("system", prefs.themeMode)
        assertEquals(8, prefs.agentToolRounds)
        // 其余字段保持默认。
        assertEquals(prefs.copy(themeMode = "dark", agentToolRounds = 3), changed)
    }

    @Test
    fun modelSlots_defaultFollowActiveAndResolve() {
        val prefs = AppPreferences(
            profiles = listOf(profile("a"), profile("b")),
            activeProfileId = "a",
        )
        // 默认四槽位皆空 = 跟随当前配置。
        for (slot in ModelSlot.entries) {
            assertEquals("", prefs.modelSlotProfileId(slot))
            assertEquals("a", prefs.profileForSlot(slot)!!.id)
        }
        val slotted = prefs
            .withModelSlot(ModelSlot.OUTLINE, "b")
            .withModelSlot(ModelSlot.QUIZ, " 已删除 ")
        assertEquals("b", slotted.profileForSlot(ModelSlot.OUTLINE)!!.id)
        // 槽位指向已删除配置时回退当前配置，不返回 null。
        assertEquals("a", slotted.profileForSlot(ModelSlot.QUIZ)!!.id)
        assertEquals("a", slotted.profileForSlot(ModelSlot.TTS)!!.id)
        // 清空槽位恢复跟随。
        assertEquals(
            "a",
            slotted.withModelSlot(ModelSlot.OUTLINE, "")
                .profileForSlot(ModelSlot.OUTLINE)!!.id,
        )
        assertEquals(
            listOf("outline", "content", "quiz", "tts"),
            ModelSlot.entries.map { it.key },
        )
    }

    @Test
    fun sourceFolders_assignMoveAndRemove() {
        val folder = SourceFolder(id = "f1", name = "生物")
        val prefs = AppPreferences(sourceFolders = listOf(folder))
        assertNull(prefs.sourceFolderOf(7L))
        val assigned = prefs.withSourceInFolder(7L, "f1")
        assertEquals(folder, assigned.sourceFolderOf(7L))
        // 未知文件夹 / null 都回到未分组。
        assertNull(assigned.withSourceInFolder(7L, "不存在").sourceFolderOf(7L))
        assertNull(assigned.withSourceInFolder(7L, null).sourceFolderOf(7L))
        // 删文件夹后资料变未分组，文件夹列表同步移除。
        val removed = assigned.withoutSourceFolder("f1")
        assertTrue(removed.sourceFolders.isEmpty())
        assertTrue(removed.sourceFolderBySourceId.isEmpty())
    }

    @Test
    fun followupSuggestions_defaultOnAndToggleable() {
        assertTrue(AppPreferences().followupSuggestionsEnabled)
        assertFalse(
            AppPreferences().copy(followupSuggestionsEnabled = false)
                .followupSuggestionsEnabled,
        )
    }
}
