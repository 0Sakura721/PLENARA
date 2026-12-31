package com.plenara.app.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TtsProtocol 纯 JVM 测试：端点归一、请求 JSON 构建与转义、自定义
 * （克隆）音色 ID 优先、配置校验、HTTP 错误中文映射、缓存文件名。
 * 网络执行层（TtsClient）不在此测。
 */
class TtsClientTest {

    private fun config(
        mode: String = TtsModelConfig.MODE_MODEL,
        baseUrl: String = "https://api.example.com/v1",
        model: String = "tts-1",
        voice: String = "alloy",
        customVoiceId: String = "",
    ) = TtsModelConfig(
        ttsMode = mode,
        ttsBaseUrl = baseUrl,
        ttsModel = model,
        ttsVoice = voice,
        ttsCustomVoiceId = customVoiceId,
        apiKey = "test-key",
    )

    @Test
    fun endpointNormalizesBaseUrls() {
        assertEquals(
            "https://api.example.com/v1/audio/speech",
            TtsProtocol.endpoint("https://api.example.com/v1"),
        )
        assertEquals(
            "https://api.example.com/v1/audio/speech",
            TtsProtocol.endpoint("https://api.example.com/v1/"),
        )
        assertEquals(
            "https://api.example.com/v1/audio/speech",
            TtsProtocol.endpoint("https://api.example.com/v1/audio/speech"),
        )
        assertEquals(
            "https://api.example.com/v1/audio/speech",
            TtsProtocol.endpoint(
                "https://api.example.com/v1/chat/completions",
            ),
        )
        assertEquals("", TtsProtocol.endpoint("  "))
    }

    @Test
    fun requestJsonHasRequiredFields() {
        val json = TtsProtocol.requestJson("tts-1", "alloy", "你好，世界")
        assertEquals(
            "{\"model\":\"tts-1\",\"voice\":\"alloy\"," +
                "\"input\":\"你好，世界\",\"response_format\":\"mp3\"}",
            json,
        )
    }

    @Test
    fun requestJsonEscapesStrings() {
        val json = TtsProtocol.requestJson(
            model = "m\"1",
            voice = "v\\2",
            input = "第一行\n第二行\t\"引号\"\u0001控制",
        )
        assertTrue(json.contains("\"model\":\"m\\\"1\""))
        assertTrue(json.contains("\"voice\":\"v\\\\2\""))
        assertTrue(json.contains("第一行\\n第二行\\t\\\"引号\\\""))
        assertTrue(json.contains("\\u0001"))
    }

    @Test
    fun requestJsonSpeedOnlyWhenNotDefault() {
        assertFalse(
            TtsProtocol.requestJson("m", "v", "x", speed = 1f)
                .contains("speed"),
        )
        assertTrue(
            TtsProtocol.requestJson("m", "v", "x", speed = 1.25f)
                .contains("\"speed\":1.25"),
        )
        // Out-of-range speeds are clamped to the provider range.
        assertTrue(
            TtsProtocol.requestJson("m", "v", "x", speed = 99f)
                .contains("\"speed\":4.0"),
        )
    }

    @Test
    fun customVoiceIdWinsOverPresetVoice() {
        // The cloning slot: a provider custom/cloned voice id is sent as
        // the voice field, taking precedence over the preset voice.
        assertEquals("alloy", config().effectiveVoice)
        assertEquals(
            "voice_clone_123",
            config(customVoiceId = " voice_clone_123 ").effectiveVoice,
        )
        assertEquals(
            "voice_clone_123",
            config(voice = "", customVoiceId = "voice_clone_123")
                .effectiveVoice,
        )
    }

    @Test
    fun isModelConfiguredRequiresModeAndFields() {
        assertTrue(config().isModelConfigured)
        assertFalse(
            config(mode = TtsModelConfig.MODE_SYSTEM).isModelConfigured,
        )
        assertFalse(config(baseUrl = "").isModelConfigured)
        assertFalse(config(model = " ").isModelConfigured)
        assertFalse(config(voice = "").isModelConfigured)
        assertTrue(
            config(voice = "", customVoiceId = "clone-1")
                .isModelConfigured,
        )
    }

    @Test
    fun validationProblemIsChineseAndSpecific() {
        assertNull(TtsProtocol.validationProblem(config(), "你好"))
        assertTrue(
            TtsProtocol.validationProblem(
                config(mode = TtsModelConfig.MODE_SYSTEM),
                "你好",
            )!!.contains("未启用"),
        )
        assertTrue(
            TtsProtocol.validationProblem(config(baseUrl = ""), "你好")!!
                .contains("接口地址"),
        )
        assertTrue(
            TtsProtocol.validationProblem(config(voice = ""), "你好")!!
                .contains("音色"),
        )
        assertTrue(
            TtsProtocol.validationProblem(config(), "  ")!!.contains("为空"),
        )
        assertTrue(
            TtsProtocol.validationProblem(
                config(),
                "字".repeat(TtsProtocol.MAX_INPUT_CHARS + 1),
            )!!.contains("过长"),
        )
    }

    @Test
    fun providerErrorMessageExtractsJsonMessage() {
        assertEquals(
            "Invalid voice",
            TtsProtocol.providerErrorMessage(
                "{\"error\":{\"message\":\"Invalid voice\",\"type\":\"x\"}}",
            ),
        )
        assertEquals(
            "音色 \"clone\" 不存在",
            TtsProtocol.providerErrorMessage(
                "{\"error\":{\"message\":\"音色 \\\"clone\\\" 不存在\"}}",
            ),
        )
        assertNull(TtsProtocol.providerErrorMessage("not json"))
        assertNull(TtsProtocol.providerErrorMessage("{\"error\":{}}"))
    }

    @Test
    fun httpErrorMappingCoversCommonCodes() {
        assertTrue(
            TtsProtocol.httpErrorMessage(401, "").contains("鉴权"),
        )
        assertTrue(
            TtsProtocol.httpErrorMessage(404, "").contains("不存在"),
        )
        assertTrue(
            TtsProtocol.httpErrorMessage(429, "").contains("频繁"),
        )
        assertTrue(
            TtsProtocol.httpErrorMessage(503, "").contains("暂时不可用"),
        )
        val withDetail = TtsProtocol.httpErrorMessage(
            400,
            "{\"error\":{\"message\":\"voice not found\"}}",
        )
        assertTrue(withDetail.contains("参数不正确"))
        assertTrue(withDetail.contains("voice not found"))
    }

    @Test
    fun cacheFileNameIsStableAndConfigSensitive() {
        val a = TtsProtocol.cacheFileName(config(), "你好")
        assertEquals(a, TtsProtocol.cacheFileName(config(), "你好"))
        assertTrue(a.startsWith("tts-") && a.endsWith(".mp3"))
        assertNotEquals(a, TtsProtocol.cacheFileName(config(), "再见"))
        assertNotEquals(
            a,
            TtsProtocol.cacheFileName(config(voice = "echo"), "你好"),
        )
        assertNotEquals(
            a,
            TtsProtocol.cacheFileName(
                config(customVoiceId = "clone-1"),
                "你好",
            ),
        )
        // API key rotation must not invalidate cached audio.
        assertEquals(
            a,
            TtsProtocol.cacheFileName(
                config().copy(apiKey = "another-key"),
                "你好",
            ),
        )
    }
}
