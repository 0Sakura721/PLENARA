package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * BlockParser parses JSON via org.json. Robolectric supplies the real
 * org.json, so valid-JSON tests run here; malformed input must still
 * yield null / empty, never an exception. (Non-quiz valid-JSON tests
 * below remain @Ignore'd from before Robolectric was adopted.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BlockParserTest {

    // ---- malformed input tolerance (runs on JVM stub and device alike) ----

    @Test
    fun parseQuizMalformedReturnsNull() {
        assertNull(BlockParser.parseQuiz(""))
        assertNull(BlockParser.parseQuiz("   "))
        assertNull(BlockParser.parseQuiz("not json"))
        assertNull(BlockParser.parseQuiz("[]"))
        assertNull(BlockParser.parseQuiz("{}"))
        assertNull(BlockParser.parseQuiz("{\"question\":"))
    }

    @Test
    fun parseCardsMalformedReturnsEmpty() {
        assertTrue(BlockParser.parseCards("").isEmpty())
        assertTrue(BlockParser.parseCards("not json").isEmpty())
        assertTrue(BlockParser.parseCards("{}").isEmpty())
        assertTrue(BlockParser.parseCards("123").isEmpty())
    }

    @Test
    fun parsePlanMalformedReturnsNull() {
        assertNull(BlockParser.parsePlan(""))
        assertNull(BlockParser.parsePlan("not json"))
        assertNull(BlockParser.parsePlan("[]"))
        assertNull(BlockParser.parsePlan("{}"))
    }

    @Test
    fun parseDeckMalformedReturnsNull() {
        assertNull(BlockParser.parseDeck(""))
        assertNull(BlockParser.parseDeck("not json"))
        assertNull(BlockParser.parseDeck("[]"))
        assertNull(BlockParser.parseDeck("{}"))
    }

    @Test
    fun parseAudioMalformedReturnsNull() {
        assertNull(BlockParser.parseAudio(""))
        assertNull(BlockParser.parseAudio("not json"))
        assertNull(BlockParser.parseAudio("[]"))
        assertNull(BlockParser.parseAudio("{}"))
    }

    @Test
    fun parseTasksMalformedReturnsNull() {
        assertNull(BlockParser.parseTasks(""))
        assertNull(BlockParser.parseTasks("not json"))
        assertNull(BlockParser.parseTasks("[]"))
        assertNull(BlockParser.parseTasks("{}"))
    }

    // ---- valid JSON (needs real org.json; ignored on JVM stub) ----

    @Test
    fun parseQuizValid() {
        val quiz = BlockParser.parseQuiz(
            """{"question":" 1+1=? ","options":["1","2","3"],"answerIndex":1,"explanation":" 因为 ","concept":"加法"}""",
        )
        assertEquals(
            QuizData(
                "1+1=?", listOf("1", "2", "3"), 1, "因为", "加法",
                answerIndices = listOf(1),
            ),
            quiz,
        )
        assertEquals(QuizType.SINGLE, quiz?.type)
    }

    @Test
    fun parseQuizBlankOptionsAreDroppedAndAnswerReindexed() {
        val quiz = BlockParser.parseQuiz(
            """{"question":"q","options":[""," 甲 ","","乙"],"answerIndex":3}""",
        )
        assertEquals(listOf("甲", "乙"), quiz?.options)
        assertEquals(1, quiz?.answerIndex)
        assertEquals("", quiz?.explanation)
        assertNull(quiz?.concept)
    }

    @Test
    fun parseQuizRejectsTooFewOptionsOrBadAnswerIndex() {
        assertNull(
            BlockParser.parseQuiz(
                """{"question":"q","options":["only"],"answerIndex":0}""",
            ),
        )
        assertNull(
            BlockParser.parseQuiz(
                """{"question":"q","options":["a","b"],"answerIndex":5}""",
            ),
        )
        assertNull(
            BlockParser.parseQuiz(
                """{"question":"q","options":["a","b"]}""",
            ),
        )
        assertNull(
            BlockParser.parseQuiz(
                """{"question":"  ","options":["a","b"],"answerIndex":0}""",
            ),
        )
        // answer pointing at a blank (dropped) option is invalid
        assertNull(
            BlockParser.parseQuiz(
                """{"question":"q","options":["","b","c"],"answerIndex":0}""",
            ),
        )
    }

    @Test
    fun parseQuizConceptNullSentinelsBecomeNull() {
        val withStringNull = BlockParser.parseQuiz(
            """{"question":"q","options":["a","b"],"answerIndex":0,"concept":"null"}""",
        )
        assertNull(withStringNull?.concept)
        val withJsonNull = BlockParser.parseQuiz(
            """{"question":"q","options":["a","b"],"answerIndex":0,"concept":null}""",
        )
        assertNull(withJsonNull?.concept)
    }

    @Test
    fun parseQuizMultiple() {
        val quiz = BlockParser.parseQuiz(
            """{"type":"multiple","question":"哪些是质数？",""" +
                """"options":["2","4","5","9"],"answerIndices":[2,0,2],""" +
                """"explanation":"2 和 5","concept":"质数","maxScore":2}""",
        )
        assertEquals(QuizType.MULTIPLE, quiz?.type)
        assertEquals(listOf(0, 2), quiz?.answerIndices)
        assertEquals(0, quiz?.answerIndex)
        assertEquals(2.0, quiz?.maxScore ?: -1.0, 1e-9)
        assertEquals("AC", quiz?.canonicalAnswer)
    }

    @Test
    fun parseQuizMultipleReindexesBlankOptionsAndRejectsBadIndices() {
        val quiz = BlockParser.parseQuiz(
            """{"type":"multiple","question":"q","options":["","甲","乙","丙"],""" +
                """"answerIndices":[3,1]}""",
        )
        assertEquals(listOf("甲", "乙", "丙"), quiz?.options)
        assertEquals(listOf(0, 2), quiz?.answerIndices)
        // 答案指向空白选项 / 越界 / 缺答案 -> 整题作废
        assertNull(
            BlockParser.parseQuiz(
                """{"type":"multiple","question":"q","options":["","b","c"],""" +
                    """"answerIndices":[0,1]}""",
            ),
        )
        assertNull(
            BlockParser.parseQuiz(
                """{"type":"multiple","question":"q","options":["a","b"],""" +
                    """"answerIndices":[0,5]}""",
            ),
        )
        assertNull(
            BlockParser.parseQuiz(
                """{"type":"multiple","question":"q","options":["a","b"]}""",
            ),
        )
        // type=single 却给多个答案 -> 作废，不静默降级
        assertNull(
            BlockParser.parseQuiz(
                """{"type":"single","question":"q","options":["a","b","c"],""" +
                    """"answerIndices":[0,1]}""",
            ),
        )
    }

    @Test
    fun parseQuizTypeInferenceWithoutTypeField() {
        val multiple = BlockParser.parseQuiz(
            """{"question":"q","options":["a","b","c"],"answerIndices":[0,2]}""",
        )
        assertEquals(QuizType.MULTIPLE, multiple?.type)
        val fill = BlockParser.parseQuiz(
            """{"question":"水的化学式是____","answer":"H2O"}""",
        )
        assertEquals(QuizType.FILL, fill?.type)
        val short = BlockParser.parseQuiz(
            """{"question":"为什么？","referenceAnswer":"因为散射"}""",
        )
        assertEquals(QuizType.SHORT, short?.type)
        // 未知 type 按字段推断，不整题作废
        val typo = BlockParser.parseQuiz(
            """{"type":"multipel","question":"q","options":["a","b","c"],""" +
                """"answerIndices":[0,1]}""",
        )
        assertEquals(QuizType.MULTIPLE, typo?.type)
    }

    @Test
    fun parseQuizFillWithSynonyms() {
        val quiz = BlockParser.parseQuiz(
            """{"type":"fill","question":"水的化学式是____","answer":"H2O",""" +
                """"acceptedAnswers":["h2o","H₂O",""],"concept":"化学式"}""",
        )
        assertEquals(QuizType.FILL, quiz?.type)
        // 标准答案在前；归一化后重复的同义答案去重
        assertEquals(listOf("H2O", "H₂O"), quiz?.acceptedAnswers)
        assertEquals("H2O", quiz?.canonicalAnswer)
        assertEquals(-1, quiz?.answerIndex)
        assertTrue(quiz?.options?.isEmpty() == true)
        // answer 写成数组同样接受
        val arrayForm = BlockParser.parseQuiz(
            """{"type":"fill","question":"q____","answer":["甲","乙"]}""",
        )
        assertEquals(listOf("甲", "乙"), arrayForm?.acceptedAnswers)
        // 无任何答案 -> 作废
        assertNull(
            BlockParser.parseQuiz("""{"type":"fill","question":"q____"}"""),
        )
    }

    @Test
    fun parseQuizShortWithRubric() {
        val quiz = BlockParser.parseQuiz(
            """{"type":"short","question":"为什么天空是蓝色的？",""" +
                """"referenceAnswer":"蓝光散射更强","rubric":"提到波长", """ +
                """"concept":"瑞利散射","maxScore":10}""",
        )
        assertEquals(QuizType.SHORT, quiz?.type)
        assertEquals("蓝光散射更强", quiz?.referenceAnswer)
        assertEquals("提到波长", quiz?.rubric)
        assertEquals(10.0, quiz?.maxScore ?: -1.0, 1e-9)
        assertEquals(-1, quiz?.answerIndex)
        // 只有 rubric 也可批改；两者皆无 -> 作废
        assertEquals(
            QuizType.SHORT,
            BlockParser.parseQuiz(
                """{"type":"short","question":"q","rubric":"要点"}""",
            )?.type,
        )
        assertNull(
            BlockParser.parseQuiz("""{"type":"short","question":"q"}"""),
        )
    }

    @Test
    fun parseQuizMaxScoreSanitized() {
        val bad = BlockParser.parseQuiz(
            """{"question":"q","options":["a","b"],"answerIndex":0,"maxScore":0}""",
        )
        assertEquals(1.0, bad?.maxScore ?: -1.0, 1e-9)
        val huge = BlockParser.parseQuiz(
            """{"question":"q","options":["a","b"],"answerIndex":0,"maxScore":999}""",
        )
        assertEquals(1.0, huge?.maxScore ?: -1.0, 1e-9)
    }

    @Test
    fun parseShortGradeForms() {
        val ratio = BlockParser.parseShortGrade(
            """{"score":0.8,"correct":true,"feedback":"不错",""" +
                """"missingPoints":["没提分子"]}""",
        )
        assertEquals(0.8, ratio?.scoreRatio ?: -1.0, 1e-9)
        assertEquals(true, ratio?.correct)
        assertEquals("不错", ratio?.feedback)
        assertEquals(listOf("没提分子"), ratio?.missingPoints)

        // 百分制 + correct 缺省推导 + 围栏废话容忍
        val percent = BlockParser.parseShortGrade(
            "批改结果：```json\n{\"score\":40,\"comment\":\"要点缺失\"}\n```",
        )
        assertEquals(0.4, percent?.scoreRatio ?: -1.0, 1e-9)
        assertEquals(false, percent?.correct)
        assertEquals("要点缺失", percent?.feedback)

        // scoreRatio 字段名；超界钳制
        val clamped = BlockParser.parseShortGrade("""{"scoreRatio":1.5}""")
        assertEquals(1.0, clamped?.scoreRatio ?: -1.0, 1e-9)

        assertNull(BlockParser.parseShortGrade(""))
        assertNull(BlockParser.parseShortGrade("没有 JSON"))
        assertNull(BlockParser.parseShortGrade("""{"feedback":"没分数"}"""))
        assertNull(BlockParser.parseShortGrade("""{"score":"高"}"""))
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseCardsArrayAndObjectFormsSkipIncomplete() {
        val fromArray = BlockParser.parseCards(
            """[{"front":" f1 ","back":"b1","concept":"c1"},""" +
                """{"front":"","back":"b2"},{"front":"f3"},""" +
                """{"front":"f4","back":"b4"}]""",
        )
        assertEquals(
            listOf(CardData("f1", "b1", "c1"), CardData("f4", "b4", null)),
            fromArray,
        )
        val fromObject = BlockParser.parseCards(
            """{"cards":[{"front":"f","back":"b"}]}""",
        )
        assertEquals(listOf(CardData("f", "b", null)), fromObject)
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parsePlanAcceptsStringAndObjectSteps() {
        val plan = BlockParser.parsePlan(
            """{"title":" 计划 ","steps":[" 第一步 ",{"title":"第二步"},""" +
                """{"title":"  "},""]}""",
        )
        assertEquals(PlanData("计划", listOf("第一步", "第二步")), plan)
        assertNull(BlockParser.parsePlan("""{"title":"t","steps":[]}"""))
        assertNull(BlockParser.parsePlan("""{"title":"t","steps":[""," "]}"""))
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseDeckSkipsEmptySlides() {
        val deck = BlockParser.parseDeck(
            """{"title":"讲义","slides":[{"title":"s1","body":"b1","note":"n1"},""" +
                """{"title":"","body":""},{"title":"","body":"只有正文"}]}""",
        )
        assertEquals(
            DeckData(
                "讲义",
                listOf(
                    SlideData("s1", "b1", "n1"),
                    SlideData("", "只有正文", ""),
                ),
            ),
            deck,
        )
        assertNull(BlockParser.parseDeck("""{"title":"t","slides":[]}"""))
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseAudioLinesAndPlainScript() {
        val lines = BlockParser.parseAudio(
            """{"title":"音频","lines":[{"speaker":"老师","text":"你好"},""" +
                """{"text":"无说话人"},"纯文本行",{"speaker":"x","text":"  "}]}""",
        )
        assertEquals(
            AudioData(
                "音频",
                listOf(
                    AudioSegment("老师", "你好"),
                    AudioSegment("讲解", "无说话人"),
                    AudioSegment("讲解", "纯文本行"),
                ),
            ),
            lines,
        )

        // plain script is split on sentence ends and chunked two per segment
        val script = BlockParser.parseAudio(
            """{"title":"t","script":"第一句。第二句！第三句？"}""",
        )
        assertEquals(
            listOf(
                AudioSegment("讲解", "第一句。第二句！"),
                AudioSegment("讲解", "第三句？"),
            ),
            script?.segments,
        )
        assertNull(BlockParser.parseAudio("""{"title":"t","script":"  "}"""))
        assertNull(BlockParser.parseAudio("""{"title":"t","lines":[]}"""))
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseTasksClampsDaysAndDefaultsToIndex() {
        val tasks = BlockParser.parseTasks(
            """{"goal":" 目标 ","tasks":[{"title":"a","daysFromNow":-3},""" +
                """{"title":"b","daysFromNow":9999},{"title":"c"},"d",""]}""",
        )
        assertEquals(
            TasksData(
                "目标",
                listOf(
                    TaskData("a", 0),
                    TaskData("b", 365),
                    TaskData("c", 2),
                    TaskData("d", 3),
                ),
            ),
            tasks,
        )
        assertNull(BlockParser.parseTasks("""{"goal":"g","tasks":[]}"""))
    }
}
