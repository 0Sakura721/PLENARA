package com.plenara.app.agent

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackgroundTaskTest {

    @Test
    fun stateJsonRoundTripAndTolerantParse() {
        val state = BackgroundTaskState(
            taskId = "lesson-1",
            title = "生成整课",
            detail = "第 3/8 节",
            progressPercent = 37,
            status = BackgroundTaskStatus.RUNNING,
            checkpoint = """{"doneSections":3}""",
            updatedAt = 123L,
        )
        assertEquals(state, BackgroundTaskState.fromJson(state.toJson()))
        assertNull(BackgroundTaskState.fromJson("garbage"))
        assertNull(BackgroundTaskState.fromJson("""{"title":"无 id"}"""))
        // 未知状态回退为 INTERRUPTED（宁可提示恢复，不假装在跑）
        val unknown = BackgroundTaskState.fromJson(
            """{"taskId":"x","status":"FUTURE","progressPercent":999}""",
        )
        assertEquals(BackgroundTaskStatus.INTERRUPTED, unknown?.status)
        assertEquals(100, unknown?.progressPercent)
    }

    @Test
    fun sharedPrefsStoreRoundTripAndClear() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SharedPrefsBackgroundTaskStore(context)
        store.clear("t1")
        store.save(
            BackgroundTaskState(
                taskId = "t1",
                title = "任务",
                status = BackgroundTaskStatus.RUNNING,
                checkpoint = "cp",
                updatedAt = 5L,
            ),
        )
        assertEquals("cp", store.load("t1")?.checkpoint)
        assertTrue(store.loadAll().any { it.taskId == "t1" })
        store.clear("t1")
        assertNull(store.load("t1"))
    }

    @Test
    fun reconcileMarksOrphanRunningAsInterrupted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SharedPrefsBackgroundTaskStore(context)
        store.save(
            BackgroundTaskState(
                taskId = "orphan",
                title = "上次的任务",
                status = BackgroundTaskStatus.RUNNING,
                checkpoint = "cp",
                updatedAt = 1L,
            ),
        )
        BackgroundTasks.serviceRunning = false
        val interrupted = BackgroundTasks.reconcileOnLaunch(context)
        assertTrue(interrupted.any { it.taskId == "orphan" })
        assertEquals(
            BackgroundTaskStatus.INTERRUPTED,
            BackgroundTasks.loadState(context, "orphan")?.status,
        )
        assertEquals("cp", BackgroundTasks.loadCheckpoint(context, "orphan"))
        BackgroundTasks.clear(context, "orphan")
    }
}
