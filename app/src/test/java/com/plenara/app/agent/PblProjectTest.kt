package com.plenara.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PblProjectTest {

    private fun projectInBuild(): PblProject {
        var p = PblProjects.create(id = "p1", title = "做个记账本", goal = "能记账并统计", now = 1)
        p = PblProjects.advance(p, now = 2).project
        p = PblProjects.addMilestone(p, "数据模型", id = "m1", now = 3).project
        p = PblProjects.addMilestone(p, "统计页", id = "m2", now = 4).project
        p = PblProjects.advance(p, now = 5).project
        return p
    }

    @Test
    fun happyPathDiscussToDone() {
        var p = projectInBuild()
        assertEquals(PblStage.BUILD, p.stage)
        assertEquals(0f, p.progress, 0.001f)

        p = PblProjects.setMilestoneStatus(p, "m1", PblMilestoneStatus.DONE, now = 6).project
        assertEquals(0.5f, p.progress, 0.001f)
        assertEquals("m2", p.currentMilestone?.id)
        assertFalse(p.canAdvance)

        p = PblProjects.setMilestoneStatus(p, "m2", PblMilestoneStatus.DONE, now = 7).project
        assertTrue(p.canAdvance)
        assertNull(p.currentMilestone)

        p = PblProjects.advance(p, now = 8).project
        assertEquals(PblStage.REVIEW, p.stage)
        assertFalse(p.canAdvance) // 复盘未写

        p = PblProjects.setReflection(p, "统计口径先想清楚再写代码。", now = 9).project
        p = PblProjects.advance(p, now = 10).project
        assertEquals(PblStage.DONE, p.stage)
        assertEquals(1f, p.progress, 0.001f)
        assertEquals(10L, p.updatedAt)
    }

    @Test
    fun advanceGatesBlockWithReasonAndKeepProject() {
        // 讨论 → 计划：目标为空
        val noGoal = PblProjects.create(id = "p", title = "标题", now = 1)
        val blocked = PblProjects.advance(noGoal, now = 2)
        assertFalse(blocked.ok)
        assertTrue(blocked.reason.contains("目标"))
        assertEquals(noGoal, blocked.project)

        // 计划 → 动手：无里程碑
        val plan = PblProjects.advance(
            PblProjects.create(id = "p", title = "标题", goal = "目标", now = 1),
            now = 2,
        ).project
        val blockedPlan = PblProjects.advance(plan, now = 3)
        assertFalse(blockedPlan.ok)
        assertTrue(blockedPlan.reason.contains("里程碑"))

        // 动手 → 复盘：还有未完成
        val build = projectInBuild()
        val blockedBuild = PblProjects.advance(build, now = 9)
        assertFalse(blockedBuild.ok)
        assertTrue(blockedBuild.reason.contains("2 个里程碑未完成"))

        // DONE 终态不能再推进
        var done = PblProjects.setMilestoneStatus(build, "m1", PblMilestoneStatus.DONE).project
        done = PblProjects.setMilestoneStatus(done, "m2", PblMilestoneStatus.DONE).project
        done = PblProjects.advance(done).project
        done = PblProjects.setReflection(done, "复盘").project
        done = PblProjects.advance(done).project
        assertFalse(PblProjects.advance(done).ok)
    }

    @Test
    fun retreatIsAdjacentOnlyAndKeepsData() {
        val discuss = PblProjects.create(id = "p", title = "t", goal = "g", now = 1)
        assertFalse(PblProjects.retreat(discuss).ok)

        val build = projectInBuild()
        val back = PblProjects.retreat(build, now = 20)
        assertTrue(back.ok)
        assertEquals(PblStage.PLAN, back.project.stage)
        assertEquals(2, back.project.milestones.size)
        assertEquals(20L, back.project.updatedAt)
    }

    @Test
    fun milestoneStatusStageRules() {
        val discuss = PblProjects.create(
            id = "p", title = "t", goal = "g",
            milestoneTitles = listOf("预置"), now = 1,
        )
        val mId = discuss.milestones.single().id
        // 讨论阶段不能改状态
        assertFalse(
            PblProjects.setMilestoneStatus(discuss, mId, PblMilestoneStatus.DOING).ok,
        )
        // 计划阶段可 DOING、不可 DONE
        val plan = PblProjects.advance(discuss, now = 2).project
        assertTrue(
            PblProjects.setMilestoneStatus(plan, mId, PblMilestoneStatus.DOING).ok,
        )
        assertFalse(
            PblProjects.setMilestoneStatus(plan, mId, PblMilestoneStatus.DONE).ok,
        )
        // 不存在的里程碑
        val build = projectInBuild()
        assertFalse(
            PblProjects.setMilestoneStatus(build, "nope", PblMilestoneStatus.DONE).ok,
        )
    }

    @Test
    fun artifactCodeReflectionStageRules() {
        val build = projectInBuild()
        assertTrue(PblProjects.setArtifact(build, "m1", "产物说明").ok)
        assertTrue(PblProjects.setCode(build, "m1", "console.log(1)").ok)
        assertTrue(PblProjects.setOutput(build, "m1", "1").ok)
        // 复盘文本只能在复盘阶段
        assertFalse(PblProjects.setReflection(build, "太早了").ok)

        val plan = PblProjects.retreat(build).project
        assertFalse(PblProjects.setArtifact(plan, "m1", "x").ok)
        assertFalse(PblProjects.setCode(plan, "m1", "x").ok)
        assertFalse(PblProjects.setOutput(plan, "m1", "x").ok)
    }

    @Test
    fun addRemoveMilestoneRules() {
        val build = projectInBuild()
        assertFalse(PblProjects.addMilestone(build, "  ").ok)
        val added = PblProjects.addMilestone(build, "新里程碑", id = "m3")
        assertTrue(added.ok)
        assertEquals(3, added.project.milestones.size)
        assertFalse(PblProjects.removeMilestone(added.project, "nope").ok)
        val removed = PblProjects.removeMilestone(added.project, "m3")
        assertTrue(removed.ok)
        assertEquals(2, removed.project.milestones.size)

        // 上限
        var many = PblProjects.create(id = "p", title = "t", goal = "g", now = 1)
        repeat(PblProjects.MAX_MILESTONES) { i ->
            many = PblProjects.addMilestone(many, "m$i", id = "m$i").project
        }
        assertFalse(PblProjects.addMilestone(many, "超限").ok)
    }

    @Test
    fun jsonRoundTrip() {
        var p = projectInBuild()
        p = PblProjects.setArtifact(p, "m1", "产物 \"引号\" 与\n换行").project
        p = PblProjects.setCode(p, "m1", "const a = '中文';").project
        p = PblProjects.setMilestoneStatus(p, "m1", PblMilestoneStatus.DOING).project

        val restored = PblProjects.fromJson(PblProjects.toJson(p))
        assertEquals(p, restored)

        val list = PblProjects.listFromJson(PblProjects.listToJson(listOf(p, p.copy(id = "p2"))))
        assertEquals(2, list.size)
        assertEquals("p2", list[1].id)
    }

    @Test
    fun jsonParsingIsTolerant() {
        assertNull(PblProjects.fromJson("not json"))
        assertNull(PblProjects.fromJson("""{"title":"无 id"}"""))
        assertTrue(PblProjects.listFromJson("garbage").isEmpty())
        // 未知枚举回退、缺字段取默认
        val p = PblProjects.fromJson(
            """{"id":"x","title":"t","stage":"FUTURE","milestones":""" +
                """[{"id":"m","title":"一步","status":"WEIRD"},{"bad":true}]}""",
        )
        assertEquals(PblStage.DISCUSS, p?.stage)
        assertEquals(1, p?.milestones?.size)
        assertEquals(PblMilestoneStatus.TODO, p?.milestones?.single()?.status)
    }

    @Test
    fun progressWithoutMilestonesUsesStage() {
        val discuss = PblProjects.create(id = "p", title = "t", goal = "g", now = 1)
        assertEquals(0f, discuss.progress, 0.001f)
        val plan = PblProjects.advance(discuss).project
        assertTrue(plan.progress > 0f)
    }
}
