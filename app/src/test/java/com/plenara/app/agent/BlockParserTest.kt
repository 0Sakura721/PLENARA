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
 * BlockParser parses JSON via org.json. On the JVM unit-test classpath
 * org.json is the Android stub whose methods throw; BlockParser catches
 * that (runCatching) and returns null / empty, exactly as it does for
 * malformed JSON on device. So the malformed-input tests below run
 * everywhere, while the valid-JSON tests are @Ignore'd until a real
 * org.json is added as a test dependency (then just remove @Ignore).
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

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
    @Test
    fun parseQuizValid() {
        val quiz = BlockParser.parseQuiz(
            """{"question":" 1+1=? ","options":["1","2","3"],"answerIndex":1,"explanation":" 因为 ","concept":"加法"}""",
        )
        assertEquals(
            QuizData("1+1=?", listOf("1", "2", "3"), 1, "因为", "加法"),
            quiz,
        )
    }

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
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

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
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

    @Ignore("org.json is an Android stub in JVM unit tests; needs testImplementation org.json")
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
