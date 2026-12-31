package com.plenara.app.agent

import androidx.work.BackoffPolicy
import androidx.work.NetworkType
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.HeaderEntry
import com.plenara.app.data.KeyEntry
import com.plenara.app.data.ProviderProfile
import com.plenara.app.data.appPreferencesFromJson
import com.plenara.app.data.toJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v0.19: 新偏好字段往返/清洗/导出剥离、课堂恢复编解码、
 * Feed 周期 Worker 的纯调度逻辑（org.json 与 WorkSpec 需
 * Robolectric 的真实 android-all）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FeedWorkerClassroomResumeTest {

    // ---- Preferences v0.19 ----

    @Test
    fun newPrefsDefaults() {
        val prefs = AppPreferences()
        assertTrue(prefs.feedPeriodicEnabled)
        assertEquals(12, prefs.feedPeriodicHours)
        assertEquals("", prefs.classroomResumeJson)
        assertEquals("zh", prefs.language)
        assertEquals("system", prefs.ttsMode)
        assertEquals("", prefs.ttsBaseUrl)
        assertEquals("", prefs.ttsModel)
        assertEquals("", prefs.ttsVoice)
        assertEquals("", prefs.ttsCustomVoiceId)
        assertTrue(prefs.classmateVoiceEnabled)
    }

    @Test
    fun newPrefsJsonRoundTrip() {
        val resume = ClassroomResumeCodec.encode(
            ClassroomResume(
                deckKey = "deck:7",
                segmentIndex = 3,
                phase = ClassroomPhase.LECTURE.name,
            ),
        )
        val prefs = AppPreferences(
            feedPeriodicEnabled = false,
            feedPeriodicHours = 24,
            classroomResumeJson = resume,
            language = "en",
            ttsMode = "model",
            ttsBaseUrl = "https://tts.example.com/v1",
            ttsModel = "tts-1",
            ttsVoice = "alloy",
            ttsCustomVoiceId = "voice-abc",
            classmateVoiceEnabled = false,
        )
        val restored = appPreferencesFromJson(prefs.toJson())
        assertFalse(restored.feedPeriodicEnabled)
        assertEquals(24, restored.feedPeriodicHours)
        assertEquals(resume, restored.classroomResumeJson)
        assertEquals("en", restored.language)
        assertEquals("model", restored.ttsMode)
        assertEquals("https://tts.example.com/v1", restored.ttsBaseUrl)
        assertEquals("tts-1", restored.ttsModel)
        assertEquals("alloy", restored.ttsVoice)
        assertEquals("voice-abc", restored.ttsCustomVoiceId)
        assertFalse(restored.classmateVoiceEnabled)
    }

    @Test
    fun newPrefsCleaningOnReadAndWrite() {
        val restored = appPreferencesFromJson(
            AppPreferences(
                feedPeriodicHours = 10_000,
                classroomResumeJson = "不是 JSON",
                language = "  ",
                ttsMode = "  Model ",
                // Pasted URL carrying credentials must never persist.
                ttsBaseUrl =
                    "https://user:secret@tts.example.com/v1/?key=abc#x",
                ttsModel = "  tts-1  ",
            ).toJson(),
        )
        assertEquals(168, restored.feedPeriodicHours)
        assertEquals("", restored.classroomResumeJson)
        assertEquals("zh", restored.language)
        assertEquals("model", restored.ttsMode)
        assertEquals("https://tts.example.com/v1", restored.ttsBaseUrl)
        assertEquals("tts-1", restored.ttsModel)
        // Old payloads without the fields fall back to defaults.
        val legacy = appPreferencesFromJson("{}")
        assertTrue(legacy.feedPeriodicEnabled)
        assertEquals(12, legacy.feedPeriodicHours)
        assertEquals("zh", legacy.language)
        assertTrue(legacy.classmateVoiceEnabled)
    }

    @Test
    fun forExportStripsSecretsAndResumeKeepsTtsSettings() {
        val prefs = AppPreferences(
            profiles = listOf(
                ProviderProfile(
                    id = "p1",
                    name = "配置",
                    baseUrl = "https://api.deepseek.com",
                    model = "deepseek-flash",
                    encryptedKey = "enc-main",
                    customHeaders = listOf(
                        HeaderEntry("Authorization", "Bearer x"),
                    ),
                    keyPool = listOf(
                        KeyEntry(id = "k1", encryptedKey = "enc-pool"),
                    ),
                ),
            ),
            searchEncryptedKey = "enc-search",
            backupEncryptedPassword = "enc-backup",
            webdavEncryptedPassword = "enc-webdav",
            appLockPinHash = "hash",
            classroomResumeJson = ClassroomResumeCodec.encode(
                ClassroomResume(deckKey = "deck:1", segmentIndex = 2),
            ),
            language = "en",
            ttsMode = "model",
            ttsBaseUrl = "https://tts.example.com/v1",
            ttsModel = "tts-1",
            ttsVoice = "alloy",
            ttsCustomVoiceId = "voice-abc",
            feedPeriodicEnabled = false,
            feedPeriodicHours = 6,
        )
        val exported = prefs.forExport()
        assertEquals("", exported.profiles.single().encryptedKey)
        assertEquals(
            "",
            exported.profiles.single().keyPool.single().encryptedKey,
        )
        assertEquals(
            "",
            exported.profiles.single().customHeaders.single().value,
        )
        assertEquals("", exported.searchEncryptedKey)
        assertEquals("", exported.backupEncryptedPassword)
        assertEquals("", exported.webdavEncryptedPassword)
        assertEquals("", exported.appLockPinHash)
        assertEquals("", exported.classroomResumeJson)
        // Non-secret v0.19 settings survive the export.
        assertEquals("en", exported.language)
        assertEquals("model", exported.ttsMode)
        assertEquals("https://tts.example.com/v1", exported.ttsBaseUrl)
        assertEquals("tts-1", exported.ttsModel)
        assertEquals("voice-abc", exported.ttsCustomVoiceId)
        assertFalse(exported.feedPeriodicEnabled)
        assertEquals(6, exported.feedPeriodicHours)
        // The exported JSON carries none of the secret values.
        val json = exported.toJson()
        listOf(
            "enc-main", "enc-pool", "enc-search",
            "enc-backup", "enc-webdav", "Bearer x",
        ).forEach { assertFalse(it, json.contains(it)) }
    }

    // ---- Classroom resume codec ----

    private fun deck(pages: Int = 4) = DeckData(
        title = "等差数列",
        slides = (1..pages).map {
            SlideData("第${it}节", "正文$it", "备注$it")
        },
    )

    @Test
    fun resumeEncodeDecodeRoundTrip() {
        val resume = ClassroomResume(
            deckKey = "deck:42",
            deckTitle = "等差数列",
            segmentIndex = 4,
            slideIndex = 2,
            phase = ClassroomPhase.INTERACTION.name,
            lectureStep = 1,
            quizIndex = 2,
            answers = listOf(
                ClassroomAnswer("问一", "答一", "点评一"),
            ),
            outcomes = listOf(
                ClassroomQuizOutcome("题一", true, 1.0, "通项公式"),
                ClassroomQuizOutcome("题二", false, 0.0, null),
            ),
            classmateLines = listOf("小满" to "为什么公差不变？"),
            elapsedMs = 12 * 60_000L,
            updatedAt = 1_700_000_000_000L,
        )
        val decoded = ClassroomResumeCodec.decode(
            ClassroomResumeCodec.encode(resume),
        )
        assertEquals(resume, decoded)
        assertTrue(decoded!!.hasProgress)
    }

    @Test
    fun resumeDecodeTolerant() {
        assertNull(ClassroomResumeCodec.decode(""))
        assertNull(ClassroomResumeCodec.decode("不是 JSON"))
        assertNull(ClassroomResumeCodec.decode("{}"))
        assertNull(
            ClassroomResumeCodec.decode("""{"segmentIndex":3}"""),
        )
        // Bad entries are skipped, counts capped, phase validated.
        val decoded = ClassroomResumeCodec.decode(
            """
            {"deckKey":"hash:x","segmentIndex":-5,"phase":"NOPE",
             "answers":[{"q":"问","a":"答"},42,{"q":"","a":""}],
             "outcomes":[{"q":"题","correct":true,"ratio":9}],
             "elapsedMs":-1}
            """.trimIndent(),
        )!!
        assertEquals(0, decoded.segmentIndex)
        assertEquals(ClassroomPhase.INTRO.name, decoded.phase)
        assertEquals(1, decoded.answers.size)
        assertEquals(1.0, decoded.outcomes.single().scoreRatio, 0.0)
        assertEquals(0L, decoded.elapsedMs)
    }

    @Test
    fun deckKeyStableAndContentSensitive() {
        assertEquals("deck:9", ClassroomResumeCodec.deckKey(deck(), 9L))
        val a = ClassroomResumeCodec.deckKey(deck())
        assertEquals(a, ClassroomResumeCodec.deckKey(deck()))
        assertTrue(a.startsWith("hash:"))
        // Edited content must not falsely resume.
        val edited = deck().copy(
            slides = deck().slides.mapIndexed { index, slide ->
                if (index == 0) slide.copy(body = "改过的正文") else slide
            },
        )
        assertNotEquals(a, ClassroomResumeCodec.deckKey(edited))
    }

    @Test
    fun resumeSegmentIndexExactDriftAndClamp() {
        val plan = Classroom.plan(deck(4))
        fun resume(segment: Int, phase: ClassroomPhase, slide: Int) =
            ClassroomResume(
                deckKey = "deck:1",
                segmentIndex = segment,
                slideIndex = slide,
                phase = phase.name,
            )
        // Exact index with matching phase.
        assertEquals(
            2,
            ClassroomResumeCodec.resumeSegmentIndex(
                resume(2, plan[2].phase, plan[2].slideIndex), plan,
            ),
        )
        // Index drifted: fall back to phase + slide.
        val interaction = plan.indexOfFirst {
            it.phase == ClassroomPhase.INTERACTION
        }
        assertEquals(
            interaction,
            ClassroomResumeCodec.resumeSegmentIndex(
                resume(0, ClassroomPhase.INTERACTION, 1), plan,
            ),
        )
        // Past the end clamps to the summary segment.
        assertEquals(
            plan.lastIndex,
            ClassroomResumeCodec.resumeSegmentIndex(
                resume(99, ClassroomPhase.SUMMARY, -1), plan,
            ),
        )
        assertNull(
            ClassroomResumeCodec.resumeSegmentIndex(
                resume(0, ClassroomPhase.INTRO, -1), emptyList(),
            ),
        )
    }

    // ---- Feed periodic scheduling (pure parts) ----

    @Test
    fun feedPeriodicDecideMatrix() {
        val now = 100L * 3_600_000L
        assertEquals(
            FeedPeriodic.Decision.SKIP_DISABLED,
            FeedPeriodic.decide(false, true, 0L, now, 12),
        )
        assertEquals(
            FeedPeriodic.Decision.SKIP_NO_MODEL,
            FeedPeriodic.decide(true, false, 0L, now, 12),
        )
        // Never generated: run.
        assertEquals(
            FeedPeriodic.Decision.RUN,
            FeedPeriodic.decide(true, true, 0L, now, 12),
        )
        // Generated 6h ago on a 12h cadence: still fresh.
        assertEquals(
            FeedPeriodic.Decision.SKIP_FRESH,
            FeedPeriodic.decide(
                true, true, now - 6 * 3_600_000L, now, 12,
            ),
        )
        // Generated 10h ago (>= 3/4 of 12h): run.
        assertEquals(
            FeedPeriodic.Decision.RUN,
            FeedPeriodic.decide(
                true, true, now - 10 * 3_600_000L, now, 12,
            ),
        )
    }

    @Test
    fun feedPeriodicClampRetryAndRequestSpec() {
        assertEquals(1, FeedPeriodic.clampHours(0))
        assertEquals(12, FeedPeriodic.clampHours(12))
        assertEquals(168, FeedPeriodic.clampHours(10_000))
        assertTrue(FeedPeriodic.shouldRetry(0))
        assertTrue(FeedPeriodic.shouldRetry(FeedPeriodic.MAX_RETRIES - 1))
        assertFalse(FeedPeriodic.shouldRetry(FeedPeriodic.MAX_RETRIES))

        val spec = FeedPeriodic.buildRequest(12).workSpec
        assertEquals(12L * 3_600_000L, spec.intervalDuration)
        assertEquals(
            NetworkType.CONNECTED,
            spec.constraints.requiredNetworkType,
        )
        assertTrue(spec.constraints.requiresBatteryNotLow())
        assertEquals(BackoffPolicy.EXPONENTIAL, spec.backoffPolicy)
        assertEquals(
            FeedPeriodic.BACKOFF_MINUTES * 60_000L,
            spec.backoffDelayDuration,
        )
        assertEquals(
            FeedWorker::class.java.name,
            spec.workerClassName,
        )
        // Out-of-range intervals clamp instead of throwing.
        assertEquals(
            168L * 3_600_000L,
            FeedPeriodic.buildRequest(10_000).workSpec.intervalDuration,
        )
    }
}
