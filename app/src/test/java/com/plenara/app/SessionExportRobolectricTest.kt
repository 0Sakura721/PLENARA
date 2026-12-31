package com.plenara.app

import com.plenara.app.ui.renderPlenaraBlocksForExport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Session Markdown export must render plenara-* blocks as readable text
 * and never leak raw block JSON (needs real org.json, hence Robolectric).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionExportRobolectricTest {

    @Test
    fun deckQuizCardsAudioBecomeReadable() {
        val markdown = """
            # 会话

            ## COGNARA

            开场白。

            ```plenara-deck
            {"title":"导数入门","slides":[{"title":"定义","body":"变化率","note":"先举例"}]}
            ```

            ```plenara-quiz
            {"question":"导数表示什么？","options":["变化率","面积"],"answerIndex":0,"explanation":"瞬时变化率","concept":"导数"}
            ```

            ```plenara-cards
            [{"front":"导数定义？","back":"极限","concept":"导数"}]
            ```

            ```plenara-audio
            {"title":"讲解","lines":[{"speaker":"老师","text":"我们开始"}]}
            ```
        """.trimIndent()
        val exported = renderPlenaraBlocksForExport(markdown)
        assertTrue(exported.contains("### 讲义：导数入门"))
        assertTrue(exported.contains("#### 1. 定义"))
        assertTrue(exported.contains("> 备注：先举例"))
        assertTrue(exported.contains("### 测验"))
        assertTrue(exported.contains("答案：A. 变化率"))
        assertTrue(exported.contains("解析：瞬时变化率"))
        assertTrue(exported.contains("### 闪卡（共 1 张）"))
        assertTrue(exported.contains("正面：导数定义？"))
        assertTrue(exported.contains("### 音频讲解：讲解"))
        assertTrue(exported.contains("**老师**：我们开始"))
        assertFalse(exported.contains("plenara-deck"))
        assertFalse(exported.contains("\"slides\""))
        assertFalse(exported.contains("answerIndex"))
    }

    @Test
    fun multiQuestionQuizExportsEveryQuestion() {
        val markdown = """
            ```plenara-quiz
            {"questions":[
              {"question":"第一题？","options":["甲","乙"],"answerIndex":0,"explanation":"析一"},
              {"question":"第二题？","type":"multiple","options":["甲","乙","丙"],"answerIndices":[0,2],"explanation":"析二"},
              {"question":"第三题填空","type":"fill","acceptedAnswers":["42"],"explanation":"析三"}
            ]}
            ```
        """.trimIndent()
        val exported = renderPlenaraBlocksForExport(markdown)
        assertTrue(exported.contains("### 测验（共 3 题）"))
        assertTrue(exported.contains("#### 第 1 题"))
        assertTrue(exported.contains("第一题？"))
        assertTrue(exported.contains("答案：A. 甲"))
        assertTrue(exported.contains("#### 第 2 题"))
        assertTrue(exported.contains("题型：多选"))
        assertTrue(exported.contains("答案：AC. 甲；丙"))
        assertTrue(exported.contains("#### 第 3 题"))
        assertTrue(exported.contains("答案：42"))
        assertFalse(exported.contains("answerIndices"))
    }

    @Test
    fun malformedAndUnknownBlocksLeaveNoRawJson() {
        val markdown = """
            ```plenara-deck
            {"title":"坏块","slides":[
            ```

            ```plenara-unknown
            {"secretField":"不要出现"}
            ```

            ```plenara-memory
            {"concepts":[{"name":"导数","mastery":0.5}]}
            ```
        """.trimIndent()
        val exported = renderPlenaraBlocksForExport(markdown)
        assertTrue(exported.contains("内容无法解析"))
        assertFalse(exported.contains("坏块"))
        assertFalse(exported.contains("secretField"))
        assertFalse(exported.contains("mastery"))
    }

    @Test
    fun plainMarkdownAndCodeFencesPassThrough() {
        val markdown = "# 标题\n\n```kotlin\nval x = 1\n```\n"
        assertTrue(renderPlenaraBlocksForExport(markdown) == markdown)
    }
}
