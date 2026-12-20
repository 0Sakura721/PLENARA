package com.plenara.app

import com.plenara.app.agent.ActionPlayer
import com.plenara.app.agent.ActionPlayerState
import com.plenara.app.agent.BoardKind
import com.plenara.app.agent.ClassAction
import com.plenara.app.agent.ClassActionParser
import com.plenara.app.agent.Classroom
import com.plenara.app.agent.SlideData
import com.plenara.app.agent.SlideScriptStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 老师操作界面 (v0.17.0 Block B): plenara-actions protocol parsing
 * tolerance and the ActionPlayer playback state machine. Robolectric
 * supplies the real org.json (mirrors PlotTest); the player itself is
 * pure Kotlin.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClassActionsTest {

    private fun say(text: String) = ClassAction.Say(text)

    // ---- protocol: happy path ----

    @Test
    fun parsesFullActionScriptInOrder() {
        val actions = ClassActionParser.parseArray(
            """
            [
              {"type":"spotlight","element":1},
              {"type":"say","text":"先看这个定义。"},
              {"type":"laser","x":0.62,"y":0.35},
              {"type":"board","kind":"formula",
               "text":"a_n=a_1+(n-1)d","x":0.06,"y":0.08},
              {"type":"board","kind":"arrow","x":0.3,"y":0.3,
               "x2":0.55,"y2":0.3},
              {"type":"sim","spec":{"title":"斜抛运动",
               "kind":"projectile","params":[
                 {"name":"angle","label":"角度","min":5,"max":85,
                  "value":45,"step":1,"unit":"°"}]}},
              {"type":"setParam","name":"angle","value":60},
              {"type":"plot","spec":{"title":"二次函数",
               "functions":[{"expr":"x^2","label":"抛物线"}]}},
              {"type":"ask","question":"角度再大一点，射程会怎样？"},
              {"type":"pause","seconds":2},
              {"type":"highlight","element":2},
              {"type":"clearBoard"},
              {"type":"closeSim"}
            ]
            """.trimIndent(),
        )
        assertEquals(13, actions.size)
        assertEquals(ClassAction.Spotlight(1), actions[0])
        assertEquals(say("先看这个定义。"), actions[1])
        val laser = actions[2] as ClassAction.Laser
        assertEquals(0.62f, laser.x, 0.001f)
        assertEquals(0.35f, laser.y, 0.001f)
        val formula = (actions[3] as ClassAction.Board).item
        assertEquals(BoardKind.FORMULA, formula.kind)
        assertEquals("a_n=a_1+(n-1)d", formula.text)
        val arrow = (actions[4] as ClassAction.Board).item
        assertEquals(BoardKind.ARROW, arrow.kind)
        assertEquals(0.55f, arrow.x2, 0.001f)
        val sim = actions[5] as ClassAction.Sim
        assertEquals("斜抛运动", sim.spec.title)
        assertEquals("projectile", sim.spec.kind)
        assertTrue(sim.spec.params.any { it.name == "angle" })
        assertEquals(
            ClassAction.SetParam("angle", 60.0),
            actions[6],
        )
        val plot = actions[7] as ClassAction.Plot
        assertEquals("二次函数", plot.spec.title)
        assertEquals(1, plot.spec.functions.size)
        assertEquals(
            ClassAction.Ask("角度再大一点，射程会怎样？"),
            actions[8],
        )
        assertEquals(ClassAction.Pause(2.0), actions[9])
        assertEquals(ClassAction.Highlight(2), actions[10])
        assertEquals(ClassAction.ClearBoard, actions[11])
        assertEquals(ClassAction.CloseSim, actions[12])
    }

    @Test
    fun extractStripsBlockAndKeepsCleanText() {
        val raw = """
            这一页讲等差数列的通项。
            ```plenara-actions
            [{"type":"say","text":"看公式。"},{"type":"pause","seconds":1}]
            ```
            讲完记得做练习。
        """.trimIndent()
        val extracted = ClassActionParser.extract(raw)
        assertEquals(2, extracted.actions.size)
        assertFalse(extracted.cleanText.contains("plenara-actions"))
        assertFalse(extracted.cleanText.contains("\"type\""))
        assertTrue(extracted.cleanText.contains("等差数列"))
        assertTrue(extracted.cleanText.contains("做练习"))
    }

    @Test
    fun extractWithoutBlockIsIdentity() {
        val raw = "普通讲授词，没有动作块。"
        val extracted = ClassActionParser.extract(raw)
        assertEquals(raw, extracted.cleanText)
        assertTrue(extracted.actions.isEmpty())
    }

    @Test
    fun extractMergesMultipleBlocks() {
        val raw = "甲\n```plenara-actions\n" +
            "[{\"type\":\"say\",\"text\":\"一\"}]\n```\n乙\n" +
            "```plenara-actions\n" +
            "[{\"type\":\"say\",\"text\":\"二\"}]\n```"
        val extracted = ClassActionParser.extract(raw)
        assertEquals(
            listOf(say("一"), say("二")),
            extracted.actions,
        )
    }

    // ---- protocol: tolerance ----

    @Test
    fun invalidActionsAreDroppedIndividually() {
        val actions = ClassActionParser.parseArray(
            """
            [
              {"type":"dance","text":"未知动作"},
              {"type":"say","text":"   "},
              {"type":"say"},
              {"type":"laser","x":0.5},
              {"type":"spotlight"},
              {"type":"board","kind":"text","text":""},
              {"type":"board","kind":"formula"},
              {"type":"setParam","name":"angle"},
              {"type":"setParam","value":3},
              {"type":"ask","question":""},
              {"type":"sim","spec":{"kind":"no-such-kind"}},
              {"type":"plot","spec":{"title":"空图像"}},
              "not-an-object",
              42,
              null,
              {"type":"say","text":"活下来的"}
            ]
            """.trimIndent(),
        )
        assertEquals(listOf(say("活下来的")), actions)
    }

    @Test
    fun garbageInputNeverCrashes() {
        assertTrue(ClassActionParser.parseArray("").isEmpty())
        assertTrue(ClassActionParser.parseArray("不是 JSON").isEmpty())
        assertTrue(ClassActionParser.parseArray("[{").isEmpty())
        assertTrue(ClassActionParser.parseArray("{}").isEmpty())
        assertTrue(
            ClassActionParser.extract(
                "```plenara-actions\n[{坏掉的\n```",
            ).actions.isEmpty(),
        )
    }

    @Test
    fun numbersAreClamped() {
        val actions = ClassActionParser.parseArray(
            """
            [
              {"type":"laser","x":2.5,"y":-1},
              {"type":"spotlight","element":999},
              {"type":"highlight","element":-3},
              {"type":"pause","seconds":99},
              {"type":"pause","seconds":0},
              {"type":"board","kind":"text","text":"边","x":7,"y":-2}
            ]
            """.trimIndent(),
        )
        val laser = actions[0] as ClassAction.Laser
        assertEquals(1f, laser.x, 0.001f)
        assertEquals(0f, laser.y, 0.001f)
        assertEquals(ClassAction.Spotlight(63), actions[1])
        assertEquals(ClassAction.Highlight(0), actions[2])
        assertEquals(ClassAction.Pause(15.0), actions[3])
        assertEquals(ClassAction.Pause(0.2), actions[4])
        val board = (actions[5] as ClassAction.Board).item
        assertEquals(1f, board.x, 0.001f)
        assertEquals(0f, board.y, 0.001f)
    }

    @Test
    fun aliasesAndShorthandFormsParse() {
        val actions = ClassActionParser.parseArray(
            """
            [
              {"type":"set_param","param":"v0","value":"30"},
              {"type":"focus","focus":2},
              {"type":"board","kind":"circle","x":0.2,"y":0.2},
              {"type":"board","kind":"shape","text":"rect",
               "x":0.1,"y":0.1},
              {"type":"board","kind":"shape","shape":"circle",
               "text":"顶点","x":0.1,"y":0.1},
              {"type":"wait"},
              {"type":"sim","title":"单摆","kind":"pendulum"}
            ]
            """.trimIndent(),
        )
        assertEquals(7, actions.size)
        assertEquals(ClassAction.SetParam("v0", 30.0), actions[0])
        assertEquals(ClassAction.Spotlight(2), actions[1])
        val circle = (actions[2] as ClassAction.Board).item
        assertEquals(BoardKind.SHAPE, circle.kind)
        assertEquals("circle", circle.shape)
        val rect = (actions[3] as ClassAction.Board).item
        assertEquals("rect", rect.shape)
        assertEquals("", rect.text)
        val labelled = (actions[4] as ClassAction.Board).item
        assertEquals("circle", labelled.shape)
        assertEquals("顶点", labelled.text)
        assertEquals(ClassAction.Pause(1.5), actions[5])
        val sim = actions[6] as ClassAction.Sim
        assertEquals("pendulum", sim.spec.kind)
    }

    @Test
    fun wrapperAndSingleObjectFormsParse() {
        val wrapped = ClassActionParser.parseArray(
            "{\"actions\":[{\"type\":\"say\",\"text\":\"包\"}]}",
        )
        assertEquals(listOf(say("包")), wrapped)
        val single = ClassActionParser.parseArray(
            "{\"type\":\"say\",\"text\":\"单个\"}",
        )
        assertEquals(listOf(say("单个")), single)
    }

    @Test
    fun actionCountIsCapped() {
        val body = (1..100).joinToString(",", "[", "]") {
            "{\"type\":\"say\",\"text\":\"第$it\"}"
        }
        assertEquals(64, ClassActionParser.parseArray(body).size)
    }

    @Test
    fun boardDefaultsGiveArrowAndShapeAnEndpoint() {
        val actions = ClassActionParser.parseArray(
            """
            [
              {"type":"board","kind":"arrow","x":0.2,"y":0.4},
              {"type":"board","kind":"shape","x":0.2,"y":0.4}
            ]
            """.trimIndent(),
        )
        val arrow = (actions[0] as ClassAction.Board).item
        assertTrue(arrow.x2 > arrow.x)
        assertEquals(arrow.y, arrow.y2, 0.001f)
        val shape = (actions[1] as ClassAction.Board).item
        assertTrue(shape.x2 > shape.x)
        assertTrue(shape.y2 > shape.y)
    }

    // ---- classroom integration helpers ----

    @Test
    fun slideActionsComeFromNoteAndSanitizeStripsThem() {
        val slide = SlideData(
            title = "通项公式",
            body = "定义段落",
            note = "讲授词。\n```plenara-actions\n" +
                "[{\"type\":\"say\",\"text\":\"看公式\"}]\n```",
            script = listOf(
                SlideScriptStep(0, "聚光标题"),
                SlideScriptStep(
                    1,
                    "讲定义\n```plenara-actions\n" +
                        "[{\"type\":\"pause\",\"seconds\":1}]\n```",
                ),
            ),
        )
        assertEquals(
            listOf(say("看公式")),
            Classroom.slideActions(slide),
        )
        val clean = Classroom.sanitizedSlide(slide)
        assertFalse(clean.note.contains("plenara-actions"))
        assertTrue(clean.note.contains("讲授词"))
        assertFalse(clean.script[1].say.contains("plenara-actions"))
        assertTrue(clean.script[1].say.contains("讲定义"))
    }

    @Test
    fun slideWithoutActionsStaysLegacy() {
        val slide = SlideData("标题", "正文", "备注")
        assertTrue(Classroom.slideActions(slide).isEmpty())
        assertTrue(Classroom.slideActions(null).isEmpty())
        assertEquals(slide, Classroom.sanitizedSlide(slide))
    }

    @Test
    fun protocolPromptDocumentsTheBlock() {
        val prompt = Classroom.actionsProtocolPrompt()
        assertTrue(prompt.contains("plenara-actions"))
        assertTrue(prompt.contains("setParam"))
        assertTrue(prompt.contains("spotlight"))
        assertTrue(prompt.contains("note"))
    }

    // ---- playback state machine ----

    @Test
    fun loadAdvanceAndFinish() {
        val player = ActionPlayer()
        assertEquals(ActionPlayerState.IDLE, player.state)
        assertNull(player.current())

        player.load(listOf(say("一"), say("二")))
        assertEquals(ActionPlayerState.PLAYING, player.state)
        assertEquals(say("一"), player.current())
        assertEquals(2, player.remaining)
        assertEquals(0f, player.progress(), 0.001f)

        assertEquals(say("二"), player.advance())
        assertEquals(1, player.index)
        assertNull(player.advance())
        assertEquals(ActionPlayerState.FINISHED, player.state)
        assertTrue(player.isFinished)
        assertFalse(player.isActive)
        assertNull(player.current())
        assertEquals(1f, player.progress(), 0.001f)
    }

    @Test
    fun loadEmptyAndPaused() {
        val player = ActionPlayer()
        player.load(emptyList())
        assertEquals(ActionPlayerState.IDLE, player.state)
        player.load(listOf(say("一")), autoplay = false)
        assertEquals(ActionPlayerState.PAUSED, player.state)
        assertEquals(say("一"), player.current())
        // A late completion callback while paused must not advance.
        assertEquals(say("一"), player.advance())
        assertEquals(0, player.index)
        assertEquals(say("一"), player.resume())
        assertEquals(ActionPlayerState.PLAYING, player.state)
    }

    @Test
    fun pauseAndResumePreservePosition() {
        val player = ActionPlayer()
        player.load(listOf(say("一"), say("二"), say("三")))
        player.advance()
        player.pause()
        assertEquals(ActionPlayerState.PAUSED, player.state)
        assertEquals(say("二"), player.current())
        assertEquals(say("二"), player.advance())
        player.resume()
        assertEquals(ActionPlayerState.PLAYING, player.state)
        assertEquals(say("三"), player.advance())
    }

    @Test
    fun interruptAndResumePreservePosition() {
        val player = ActionPlayer()
        player.load(listOf(say("一"), say("二"), say("三")))
        player.advance()
        player.interrupt()
        assertEquals(ActionPlayerState.INTERRUPTED, player.state)
        assertEquals(1, player.index)
        assertEquals(say("二"), player.current())
        // Stale advance during the detour is ignored.
        assertEquals(say("二"), player.advance())
        assertEquals(say("二"), player.resume())
        assertEquals(ActionPlayerState.PLAYING, player.state)
        assertEquals(say("三"), player.advance())
    }

    @Test
    fun skipFromEveryLiveState() {
        val player = ActionPlayer()
        player.load(
            listOf(say("一"), say("二"), say("三"), say("四")),
        )
        assertEquals(say("二"), player.skip())
        player.pause()
        assertEquals(say("三"), player.skip())
        assertEquals(ActionPlayerState.PAUSED, player.state)
        player.interrupt()
        assertEquals(say("四"), player.skip())
        assertEquals(ActionPlayerState.INTERRUPTED, player.state)
        assertNull(player.skip())
        assertEquals(ActionPlayerState.FINISHED, player.state)
        assertNull(player.skip())
    }

    @Test
    fun askWaitsForAnswerThenResumes() {
        val player = ActionPlayer()
        player.load(
            listOf(
                say("讲"),
                ClassAction.Ask("为什么？"),
                say("继续"),
            ),
        )
        // awaitAnswer only engages on an ask action.
        player.awaitAnswer()
        assertEquals(ActionPlayerState.PLAYING, player.state)
        player.advance()
        player.awaitAnswer()
        assertEquals(
            ActionPlayerState.AWAITING_ANSWER,
            player.state,
        )
        assertEquals(1, player.index)
        // Advance callbacks cannot consume an unanswered ask.
        assertEquals(ClassAction.Ask("为什么？"), player.advance())
        assertEquals(say("继续"), player.answerGiven())
        assertEquals(ActionPlayerState.PLAYING, player.state)
        assertNull(player.advance())
        assertEquals(ActionPlayerState.FINISHED, player.state)
    }

    @Test
    fun skippingAnAskAbandonsTheQuestion() {
        val player = ActionPlayer()
        player.load(
            listOf(ClassAction.Ask("问"), say("下一句")),
        )
        player.awaitAnswer()
        assertEquals(say("下一句"), player.skip())
        assertEquals(ActionPlayerState.PLAYING, player.state)
    }

    @Test
    fun interruptDuringAskReturnsToAwaiting() {
        val player = ActionPlayer()
        player.load(
            listOf(ClassAction.Ask("问"), say("下一句")),
        )
        player.awaitAnswer()
        player.interrupt()
        assertEquals(ActionPlayerState.INTERRUPTED, player.state)
        player.resume()
        assertEquals(
            ActionPlayerState.AWAITING_ANSWER,
            player.state,
        )
        assertEquals(say("下一句"), player.answerGiven())
    }

    @Test
    fun answerGivenOutsideAskIsNoOp() {
        val player = ActionPlayer()
        player.load(listOf(say("一"), say("二")))
        assertEquals(say("一"), player.answerGiven())
        assertEquals(0, player.index)
        assertEquals(ActionPlayerState.PLAYING, player.state)
    }

    @Test
    fun insertNextPlaysDemoBeforeQueueContinues() {
        val player = ActionPlayer()
        player.load(listOf(say("一"), say("二")))
        player.interrupt()
        player.insertNext(
            listOf(ClassAction.ClearBoard, say("演示")),
        )
        assertEquals(4, player.size)
        player.resume()
        assertEquals(ClassAction.ClearBoard, player.advance())
        assertEquals(say("演示"), player.advance())
        assertEquals(say("二"), player.advance())
        assertNull(player.advance())
    }

    @Test
    fun insertNextOnIdleLoadsPaused() {
        val player = ActionPlayer()
        player.insertNext(listOf(say("演示")))
        assertEquals(ActionPlayerState.PAUSED, player.state)
        assertEquals(say("演示"), player.current())
        player.load(listOf(say("一")))
        player.advance()
        assertEquals(ActionPlayerState.FINISHED, player.state)
        player.insertNext(listOf(say("再演示")))
        assertEquals(ActionPlayerState.PAUSED, player.state)
        assertEquals(say("再演示"), player.current())
    }

    @Test
    fun clearDropsQueue() {
        val player = ActionPlayer()
        player.load(listOf(say("一"), say("二")))
        player.clear()
        assertEquals(ActionPlayerState.IDLE, player.state)
        assertEquals(0, player.size)
        assertNull(player.current())
        assertFalse(player.isActive)
    }
}
