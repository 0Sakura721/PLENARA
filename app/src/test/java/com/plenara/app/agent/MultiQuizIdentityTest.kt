package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v0.19 multi-question-per-message: one block may carry several
 * questions, and every question gets a composite identity
 * (messageId + questionIndex + content hash) so attempts,
 * snapshots, dedupe and Compose state stay independent — even
 * for two identical questions in the same message.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiQuizIdentityTest {

    private val singleJson =
        """{"question":"1+1=?","options":["1","2"],"answerIndex":1}"""

    @Test
    fun parseQuizzesSingleObjectIsOneQuestion() {
        val quizzes = BlockParser.parseQuizzes(singleJson)
        assertEquals(1, quizzes.size)
        assertEquals("1+1=?", quizzes[0].question)
        // Legacy entry point still parses the same block.
        assertEquals(quizzes[0], BlockParser.parseQuiz(singleJson))
    }

    @Test
    fun parseQuizzesQuestionsWrapperKeepsOrderAndTypes() {
        val quizzes = BlockParser.parseQuizzes(
            """{"questions":[""" +
                """{"question":"q1","options":["a","b"],"answerIndex":0},""" +
                """{"type":"fill","question":"水的化学式是____","answer":"H2O"},""" +
                """{"type":"multiple","question":"q3","options":["a","b","c"],""" +
                """"answerIndices":[0,2]}]}""",
        )
        assertEquals(3, quizzes.size)
        assertEquals(QuizType.SINGLE, quizzes[0].type)
        assertEquals(QuizType.FILL, quizzes[1].type)
        assertEquals(QuizType.MULTIPLE, quizzes[2].type)
    }

    @Test
    fun parseQuizzesBareArrayAndMalformedEntriesSkipped() {
        val quizzes = BlockParser.parseQuizzes(
            """[{"question":"q1","options":["a","b"],"answerIndex":1},""" +
                """{"question":""},42,""" +
                """{"question":"q2","options":["a","b"],"answerIndex":0}]""",
        )
        assertEquals(listOf("q1", "q2"), quizzes.map { it.question })
        assertTrue(BlockParser.parseQuizzes("").isEmpty())
        assertTrue(BlockParser.parseQuizzes("not json").isEmpty())
        assertTrue(BlockParser.parseQuizzes("""{"questions":[]}""").isEmpty())
        assertTrue(BlockParser.parseQuizzes("{}").isEmpty())
    }

    @Test
    fun parseQuizzesCapsBlockSize() {
        val many = (1..30).joinToString(",", "[", "]") { i ->
            """{"question":"q$i","options":["a","b"],"answerIndex":0}"""
        }
        assertEquals(
            BlockParser.MAX_QUIZZES_PER_BLOCK,
            BlockParser.parseQuizzes(many).size,
        )
    }

    @Test
    fun identicalQuestionsInOneMessageGetDistinctIdentities() {
        val quizzes = BlockParser.parseQuizzes("[$singleJson,$singleJson]")
        assertEquals(2, quizzes.size)
        val first = QuizIdentity.of(messageId = 7L, questionIndex = 0, quizzes[0])
        val second = QuizIdentity.of(messageId = 7L, questionIndex = 1, quizzes[1])
        // Same content hash, different index -> different key.
        assertEquals(first.contentHash, second.contentHash)
        assertNotEquals(first.key, second.key)
        // Same question in another message is another identity.
        val otherMessage = QuizIdentity.of(8L, 0, quizzes[0])
        assertNotEquals(first.key, otherMessage.key)
    }

    @Test
    fun contentHashTracksAnswerRelevantContentOnly() {
        val base = QuizData(
            question = "1+1=?",
            options = listOf("1", "2"),
            answerIndex = 1,
            explanation = "因为",
            concept = "加法",
            answerIndices = listOf(1),
        )
        // Explanation/concept/maxScore edits keep the identity, so
        // a recorded attempt is not orphaned by a typo fix.
        assertEquals(
            base.contentHash(),
            base.copy(
                explanation = "改过的解析",
                concept = "算术",
                maxScore = 5.0,
            ).contentHash(),
        )
        // Question/options/answer changes are a different question.
        assertNotEquals(
            base.contentHash(),
            base.copy(question = "2+2=?").contentHash(),
        )
        assertNotEquals(
            base.contentHash(),
            base.copy(options = listOf("2", "1")).contentHash(),
        )
        assertNotEquals(
            base.contentHash(),
            base.copy(answerIndex = 0, answerIndices = listOf(0))
                .contentHash(),
        )
        // Field boundaries matter: ("ab","c") != ("a","bc").
        val abC = base.copy(question = "ab", options = listOf("c", "d"))
        val aBc = base.copy(question = "a", options = listOf("bc", "d"))
        assertNotEquals(abC.contentHash(), aBc.contentHash())
        // Deterministic and fixed-width hex.
        assertEquals(base.contentHash(), base.copy().contentHash())
        assertEquals(16, base.contentHash().length)
    }

    @Test
    fun identityKeyRoundTrips() {
        val identity = QuizIdentity.of(
            messageId = -123L,
            questionIndex = 3,
            quiz = BlockParser.parseQuizzes(singleJson)[0],
        )
        assertEquals(identity, QuizIdentity.parseKey(identity.key))
        assertNull(QuizIdentity.parseKey(""))
        assertNull(QuizIdentity.parseKey("7"))
        assertNull(QuizIdentity.parseKey("7:0"))
        assertNull(QuizIdentity.parseKey("7:-1:abc"))
        assertNull(QuizIdentity.parseKey("x:0:abc"))
        assertNull(QuizIdentity.parseKey("7:0:"))
        // Legacy bare-messageId snapshot keys are not identities.
        assertNull(QuizIdentity.parseKey("7"))
    }

    @Test
    fun eachQuestionGradesIndependently() {
        val quizzes = BlockParser.parseQuizzes(
            """{"questions":[""" +
                """{"question":"q1","options":["a","b"],"answerIndex":0,""" +
                """"concept":"概念甲"},""" +
                """{"question":"q2","options":["a","b"],"answerIndex":1,""" +
                """"concept":"概念乙"}]}""",
        )
        val first = QuizGrader.gradeSingle(quizzes[0], selected = 0)
        val second = QuizGrader.gradeSingle(quizzes[1], selected = 0)
        assertTrue(first.correct)
        assertEquals("概念甲", first.concept)
        assertEquals(false, second.correct)
        assertEquals("概念乙", second.concept)
        assertEquals(1.0, first.scoreRatio, 1e-9)
        assertEquals(0.0, second.scoreRatio, 1e-9)
    }
}
