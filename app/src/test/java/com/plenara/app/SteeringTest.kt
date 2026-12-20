package com.plenara.app

import com.plenara.app.agent.LessonSteering
import com.plenara.app.agent.LessonSteeringState
import com.plenara.app.agent.SteeringKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SteeringTest {

    @Test
    fun quickInstructionAppliesToRemainingViaPromptBlock() {
        var state = LessonSteeringState()
        assertEquals("", LessonSteering.promptBlock(state))

        state = LessonSteering.add(
            state, SteeringKind.SIMPLER, currentSection = 1,
        )
        assertEquals(1, state.pendingInstructions.size)
        val block = LessonSteering.promptBlock(state)
        assertTrue(block.contains("中途引导"))
        assertTrue(block.contains(SteeringKind.SIMPLER.directive))

        state = LessonSteering.markApplied(state, sectionIndex = 2)
        assertTrue(state.pendingInstructions.isEmpty())
        assertEquals(2, state.instructions[0].appliedFromSection)
        // Still in every later prompt: steering is sticky, not one-shot.
        assertTrue(
            LessonSteering.promptBlock(state)
                .contains(SteeringKind.SIMPLER.directive),
        )
        // markApplied does not move an already-applied instruction.
        state = LessonSteering.markApplied(state, sectionIndex = 5)
        assertEquals(2, state.instructions[0].appliedFromSection)
    }

    @Test
    fun sameQuickKindDedupesAndReArms() {
        var state = LessonSteering.add(
            LessonSteeringState(), SteeringKind.MORE_EXAMPLES,
            currentSection = 0,
        )
        state = LessonSteering.markApplied(state, sectionIndex = 1)
        state = LessonSteering.add(
            state, SteeringKind.MORE_EXAMPLES, currentSection = 3,
        )
        assertEquals(1, state.instructions.size)
        assertEquals(1, state.pendingInstructions.size)
        assertEquals(3, state.instructions[0].submittedAtSection)

        state = LessonSteering.add(
            state, SteeringKind.DIFFERENT_ANGLE, currentSection = 3,
        )
        assertEquals(2, state.instructions.size)
    }

    @Test
    fun freeTextTrimmedCappedAndBlankIgnored() {
        var state = LessonSteeringState()
        state = LessonSteering.add(state, SteeringKind.FREE_TEXT, "   ")
        assertTrue(state.instructions.isEmpty())

        state = LessonSteering.add(
            state, SteeringKind.FREE_TEXT, "  多讲推导过程  ",
            currentSection = 0,
        )
        assertEquals("多讲推导过程", state.instructions[0].displayText)
        assertTrue(
            LessonSteering.promptBlock(state).contains("多讲推导过程"),
        )

        state = LessonSteering.add(
            state, SteeringKind.FREE_TEXT, "长".repeat(500),
        )
        assertEquals(
            LessonSteering.MAX_TEXT_CHARS,
            state.instructions[1].text.length,
        )
    }

    @Test
    fun instructionCapDropsOldest() {
        var state = LessonSteeringState()
        repeat(LessonSteering.MAX_INSTRUCTIONS + 3) { i ->
            state = LessonSteering.add(
                state, SteeringKind.FREE_TEXT, "引导$i",
            )
        }
        assertEquals(
            LessonSteering.MAX_INSTRUCTIONS, state.instructions.size,
        )
        assertEquals("引导3", state.instructions.first().displayText)
    }

    @Test
    fun skipIsOneShotAndRecorded() {
        var state = LessonSteering.add(
            LessonSteeringState(), SteeringKind.SKIP_SECTION,
            currentSection = 1,
        )
        // Repeated taps do not stack multiple skips.
        state = LessonSteering.add(state, SteeringKind.SKIP_SECTION)
        assertTrue(state.skipPending)
        assertTrue(state.instructions.isEmpty())
        assertEquals("", LessonSteering.promptBlock(state))

        val (skipFirst, afterFirst) =
            LessonSteering.consumeSkip(state, sectionIndex = 2)
        assertTrue(skipFirst)
        assertFalse(afterFirst.skipPending)
        assertEquals(listOf(2), afterFirst.skippedSections)

        val (skipSecond, afterSecond) =
            LessonSteering.consumeSkip(afterFirst, sectionIndex = 3)
        assertFalse(skipSecond)
        assertEquals(listOf(2), afterSecond.skippedSections)
    }

    @Test
    fun finishTurnsUnappliedSteeringIntoFollowUp() {
        var state = LessonSteering.add(
            LessonSteeringState(), SteeringKind.SIMPLER,
            currentSection = 0,
        )
        state = LessonSteering.markApplied(state, sectionIndex = 1)
        // Submitted during the last section: never applied.
        state = LessonSteering.add(
            state, SteeringKind.FREE_TEXT, "加一道综合题",
            currentSection = 5,
        )
        state = LessonSteering.add(state, SteeringKind.SKIP_SECTION)

        val finished = LessonSteering.finish(state)
        assertFalse(finished.skipPending)
        val followUp = finished.followUp
        assertTrue(followUp != null)
        assertTrue(followUp!!.contains("加一道综合题"))
        assertTrue(followUp.contains("跳过本节"))
        // The applied instruction is not part of the follow-up.
        assertFalse(followUp.contains("更简单"))
    }

    @Test
    fun finishWithEverythingAppliedHasNoFollowUp() {
        var state = LessonSteering.add(
            LessonSteeringState(), SteeringKind.MORE_EXAMPLES,
        )
        state = LessonSteering.markApplied(state, sectionIndex = 1)
        assertNull(LessonSteering.finish(state).followUp)
        assertNull(LessonSteering.finish(LessonSteeringState()).followUp)
    }

    @Test
    fun lateSteeringBecomesFollowUpText() {
        assertTrue(
            LessonSteering.followUpText(SteeringKind.SIMPLER)
                .contains("更简单"),
        )
        assertTrue(
            LessonSteering.followUpText(
                SteeringKind.FREE_TEXT, "换成英文术语",
            ).contains("换成英文术语"),
        )
        assertTrue(
            LessonSteering.followUpText(SteeringKind.SKIP_SECTION)
                .contains("跳过"),
        )
    }

    @Test
    fun addingSteeringClearsStaleFollowUp() {
        var state = LessonSteering.finish(
            LessonSteering.add(
                LessonSteeringState(), SteeringKind.SIMPLER,
            ),
        )
        assertTrue(state.followUp != null)
        state = LessonSteering.add(state, SteeringKind.MORE_EXAMPLES)
        assertNull(state.followUp)
    }
}
