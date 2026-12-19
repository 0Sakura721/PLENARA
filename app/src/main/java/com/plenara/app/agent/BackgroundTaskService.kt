package com.plenara.app.agent

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.plenara.app.MainActivity
import com.plenara.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * 后台长任务（整课生成、批量导入等）：前台服务保活 + 进度/完成通知
 * + 断点状态持久化。
 *
 * 分工（统筹接线时按此接，不要把实际工作塞进 Service）：
 * - 实际工作仍由 ViewModel 的协程执行；本文件只负责保活通知、
 *   状态落盘与中断标记。Service 被杀/进程被杀时工作本身也会停，
 *   断点靠 [BackgroundTaskState.checkpoint] 恢复，不是靠 Service 续跑。
 * - ViewModel 调 [BackgroundTasks.start] 后启动自己的协程，期间
 *   调 updateProgress / saveCheckpoint，结束调 complete / fail。
 * - ViewModel 应 collect [BackgroundTasks.states]：通知栏「取消」
 *   只会把状态标为 CANCELLED 并撤下保活通知，真正取消协程要靠
 *   ViewModel 观察到 CANCELLED 后自己 cancel。不观察则任务会继续
 *   跑完（只是没了保活），这是已知边界。
 * - 冷启动时 ViewModel 调 [BackgroundTasks.reconcileOnLaunch]：
 *   上次进程留下的 RUNNING（服务已不在）会被标为 INTERRUPTED 并
 *   返回，UI 可据 checkpoint 提示「继续上次任务」。
 *
 * 降级：Android 12+ 从后台启动前台服务可能被系统拒绝，
 * [BackgroundTasks.start] 返回 false 时调用方应降级为进程内运行
 * （切后台可能被杀，靠 checkpoint 恢复），状态仍会落盘、完成时
 * 仍尝试发通知。POST_NOTIFICATIONS 未授予时通知静默跳过，
 * 保活本身不受影响（系统仍会在任务管理器里显示前台服务）。
 *
 * 类型为 dataSync（manifest foregroundServiceType）：Android 15 起
 * dataSync 前台服务有每日累计时长上限（约 6 小时），长任务应在
 * 上限前完成或主动停服；本服务不做时长管理。
 */
enum class BackgroundTaskStatus {
    RUNNING,
    INTERRUPTED,
    DONE,
    FAILED,
    CANCELLED,
    ;

    val isTerminal: Boolean get() = this == DONE || this == FAILED || this == CANCELLED

    companion object {
        fun fromName(name: String?): BackgroundTaskStatus =
            entries.firstOrNull { it.name == name } ?: INTERRUPTED
    }
}

/**
 * 一个后台任务的持久化状态。[progressPercent] 为 -1 表示不确定进度。
 * [checkpoint] 是调用方自有的断点载荷（建议 JSON 字符串：已生成
 * 段落数、文件偏移、会话 id 等），本层不解析、只存取；上限
 * [BackgroundTasks.MAX_CHECKPOINT_CHARS] 字符，更大的载荷请调用方
 * 自行落文件、checkpoint 只存引用。
 */
data class BackgroundTaskState(
    val taskId: String,
    val title: String,
    val detail: String = "",
    val progressPercent: Int = -1,
    val status: BackgroundTaskStatus = BackgroundTaskStatus.RUNNING,
    val checkpoint: String = "",
    val error: String = "",
    val updatedAt: Long = 0L,
) {
    fun toJson(): String = JSONObject()
        .put("v", 1)
        .put("taskId", taskId)
        .put("title", title)
        .put("detail", detail)
        .put("progressPercent", progressPercent)
        .put("status", status.name)
        .put("checkpoint", checkpoint)
        .put("error", error)
        .put("updatedAt", updatedAt)
        .toString()

    companion object {
        fun fromJson(json: String): BackgroundTaskState? {
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
            val taskId = root.optString("taskId").trim()
            if (taskId.isEmpty()) return null
            return BackgroundTaskState(
                taskId = taskId,
                title = root.optString("title"),
                detail = root.optString("detail"),
                progressPercent = root.optInt("progressPercent", -1).coerceIn(-1, 100),
                status = BackgroundTaskStatus.fromName(root.optString("status")),
                checkpoint = root.optString("checkpoint"),
                error = root.optString("error"),
                updatedAt = root.optLong("updatedAt", 0L),
            )
        }
    }
}

/**
 * 断点状态持久化接口。实现必须线程安全、快速（会被进度更新调用，
 * 已在 [BackgroundTasks] 层节流）；默认实现是
 * [SharedPrefsBackgroundTaskStore]，统筹接线时也可换成 Room 实现
 * 经 [BackgroundTasks.storeOverride] 注入（须在首次使用前设置）。
 */
interface BackgroundTaskStore {
    fun save(state: BackgroundTaskState)
    fun load(taskId: String): BackgroundTaskState?
    fun loadAll(): List<BackgroundTaskState>
    fun clear(taskId: String)
}

/** SharedPreferences 实现：每任务一条 JSON，commit 同步落盘保断点。 */
class SharedPrefsBackgroundTaskStore(context: Context) : BackgroundTaskStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun save(state: BackgroundTaskState) {
        // commit 而非 apply：进程被杀时断点不能丢。调用已节流，不在热路径。
        prefs.edit().putString(state.taskId, state.toJson()).commit()
    }

    override fun load(taskId: String): BackgroundTaskState? =
        prefs.getString(taskId, null)?.let { BackgroundTaskState.fromJson(it) }

    override fun loadAll(): List<BackgroundTaskState> =
        prefs.all.values.filterIsInstance<String>()
            .mapNotNull { BackgroundTaskState.fromJson(it) }
            .sortedByDescending { it.updatedAt }

    override fun clear(taskId: String) {
        prefs.edit().remove(taskId).commit()
    }

    private companion object {
        const val PREFS = "plenara_background_tasks"
    }
}

/**
 * 后台任务门面：状态落盘（真源）+ 通知 Service 刷新保活/完成通知。
 * 所有方法可在任意线程调用；内部状态流 [states] 供 UI 观察。
 */
object BackgroundTasks {

    const val MAX_CHECKPOINT_CHARS = 200_000
    private const val MAX_TITLE = 120
    private const val MAX_DETAIL = 500
    private const val PERSIST_THROTTLE_MS = 1_500L

    /** 可选注入的存储实现；null 时用 SharedPreferences 默认实现。 */
    @Volatile
    var storeOverride: BackgroundTaskStore? = null

    private val _states = MutableStateFlow<List<BackgroundTaskState>>(emptyList())

    /** 全部任务状态（updatedAt 倒序），每次变更后刷新。 */
    val states: StateFlow<List<BackgroundTaskState>> = _states.asStateFlow()

    private val lock = Any()
    private val lastPersistAt = mutableMapOf<String, Long>()

    @Volatile
    internal var serviceRunning: Boolean = false

    internal fun store(context: Context): BackgroundTaskStore =
        storeOverride ?: SharedPrefsBackgroundTaskStore(context)

    fun loadState(context: Context, taskId: String): BackgroundTaskState? =
        store(context).load(taskId)

    fun loadAll(context: Context): List<BackgroundTaskState> {
        val all = store(context).loadAll()
        _states.value = all
        return all
    }

    fun loadCheckpoint(context: Context, taskId: String): String =
        store(context).load(taskId)?.checkpoint.orEmpty()

    /**
     * 登记并启动保活。返回 true 表示前台服务已接受启动；
     * false 表示系统拒绝（多为后台启动限制），调用方降级进程内
     * 运行，状态仍已落盘。重复 start 同一 taskId 视为重新开始，
     * 覆盖旧状态（含旧 checkpoint，除非传入新的）。
     */
    fun start(
        context: Context,
        taskId: String,
        title: String,
        detail: String = "",
        checkpoint: String = "",
    ): Boolean {
        val state = BackgroundTaskState(
            taskId = taskId,
            title = title.take(MAX_TITLE),
            detail = detail.take(MAX_DETAIL),
            status = BackgroundTaskStatus.RUNNING,
            checkpoint = checkpoint.take(MAX_CHECKPOINT_CHARS),
            updatedAt = System.currentTimeMillis(),
        )
        persist(context, state, force = true)
        return send(context, BackgroundTaskService.ACTION_START, taskId)
    }

    /** 更新进度（落盘节流 1.5 秒；通知刷新由 Service 再节流）。 */
    fun updateProgress(
        context: Context,
        taskId: String,
        progressPercent: Int,
        detail: String? = null,
    ) {
        val current = store(context).load(taskId) ?: return
        if (current.status != BackgroundTaskStatus.RUNNING) return
        persist(
            context,
            current.copy(
                progressPercent = progressPercent.coerceIn(-1, 100),
                detail = detail?.take(MAX_DETAIL) ?: current.detail,
                updatedAt = System.currentTimeMillis(),
            ),
            force = progressPercent >= 100,
        )
        send(context, BackgroundTaskService.ACTION_UPDATE, taskId)
    }

    /** 保存断点（强制落盘）。任务不存在或已终态时忽略。 */
    fun saveCheckpoint(context: Context, taskId: String, checkpoint: String, detail: String? = null) {
        val current = store(context).load(taskId) ?: return
        if (current.status.isTerminal) return
        persist(
            context,
            current.copy(
                checkpoint = checkpoint.take(MAX_CHECKPOINT_CHARS),
                detail = detail?.take(MAX_DETAIL) ?: current.detail,
                updatedAt = System.currentTimeMillis(),
            ),
            force = true,
        )
    }

    fun complete(context: Context, taskId: String, detail: String = "") {
        finish(context, taskId, BackgroundTaskStatus.DONE, detail, error = "")
    }

    fun fail(context: Context, taskId: String, error: String, detail: String = "") {
        finish(context, taskId, BackgroundTaskStatus.FAILED, detail, error = error.take(MAX_DETAIL))
    }

    /** 标记取消并撤保活；实际协程取消靠调用方观察 [states]。 */
    fun cancel(context: Context, taskId: String) {
        finish(context, taskId, BackgroundTaskStatus.CANCELLED, detail = "", error = "")
    }

    /** 清掉已终态/已中断的记录（UI 已处理完恢复提示后调用）。 */
    fun clearFinished(context: Context) {
        val store = store(context)
        store.loadAll().filter { it.status != BackgroundTaskStatus.RUNNING }
            .forEach { store.clear(it.taskId) }
        _states.value = store.loadAll()
    }

    fun clear(context: Context, taskId: String) {
        store(context).clear(taskId)
        synchronized(lock) { lastPersistAt.remove(taskId) }
        _states.value = store(context).loadAll()
    }

    /**
     * 冷启动对账：服务不在而状态仍是 RUNNING 的任务是上次进程
     * 被杀留下的，标为 INTERRUPTED 并返回（供 UI 提示按
     * checkpoint 恢复）。服务正在运行时不做任何事、返回空表。
     */
    fun reconcileOnLaunch(context: Context): List<BackgroundTaskState> {
        if (serviceRunning) return emptyList()
        val store = store(context)
        val interrupted = store.loadAll()
            .filter { it.status == BackgroundTaskStatus.RUNNING }
            .map {
                it.copy(
                    status = BackgroundTaskStatus.INTERRUPTED,
                    updatedAt = System.currentTimeMillis(),
                )
            }
        interrupted.forEach { store.save(it) }
        _states.value = store.loadAll()
        return interrupted
    }

    private fun finish(
        context: Context,
        taskId: String,
        status: BackgroundTaskStatus,
        detail: String,
        error: String,
    ) {
        val current = store(context).load(taskId) ?: return
        if (current.status.isTerminal) return
        persist(
            context,
            current.copy(
                status = status,
                detail = detail.take(MAX_DETAIL).ifEmpty { current.detail },
                progressPercent = if (status == BackgroundTaskStatus.DONE) 100
                else current.progressPercent,
                error = error,
                updatedAt = System.currentTimeMillis(),
            ),
            force = true,
        )
        send(context, BackgroundTaskService.ACTION_FINISH, taskId)
    }

    internal fun persist(context: Context, state: BackgroundTaskState, force: Boolean) {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val last = lastPersistAt[state.taskId] ?: 0L
            if (!force && now - last < PERSIST_THROTTLE_MS) {
                // 节流期内只更新内存状态流，UI 仍能看到最新进度。
                _states.value = merge(_states.value, state)
                return
            }
            lastPersistAt[state.taskId] = now
        }
        store(context).save(state)
        _states.value = merge(_states.value, state)
    }

    internal fun publishAll(context: Context) {
        _states.value = store(context).loadAll()
    }

    private fun merge(
        current: List<BackgroundTaskState>,
        state: BackgroundTaskState,
    ): List<BackgroundTaskState> =
        (current.filterNot { it.taskId == state.taskId } + state)
            .sortedByDescending { it.updatedAt }

    private fun send(context: Context, action: String, taskId: String): Boolean {
        val intent = Intent(context, BackgroundTaskService::class.java).apply {
            this.action = action
            putExtra(BackgroundTaskService.EXTRA_TASK_ID, taskId)
        }
        return runCatching {
            ContextCompat.startForegroundService(context, intent)
            true
        }.getOrDefault(false)
    }
}

/**
 * 前台保活服务。只管通知与生命周期，不执行任务本身；
 * 状态一律从 [BackgroundTaskStore] 读（门面已先落盘）。
 * exported=false，见 AndroidManifest。
 */
class BackgroundTaskService : Service() {

    private var lastNotifyAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        BackgroundTasks.serviceRunning = true
        ensureChannels()
    }

    override fun onDestroy() {
        BackgroundTasks.serviceRunning = false
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService 启动后必须尽快 startForeground，
        // 包括终态命令（先挂通知再处理、最后停服），否则系统抛
        // ForegroundServiceDidNotStartInTimeException。
        ensureForeground(runningTasks())
        when (intent?.action) {
            ACTION_START, ACTION_UPDATE -> refreshForeground(throttled = intent.action == ACTION_UPDATE)
            ACTION_FINISH -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID).orEmpty()
                BackgroundTasks.loadState(this, taskId)?.let { state ->
                    if (state.status == BackgroundTaskStatus.DONE ||
                        state.status == BackgroundTaskStatus.FAILED
                    ) {
                        notifyFinished(state)
                    }
                }
                refreshForeground(throttled = false)
            }
            ACTION_CANCEL -> {
                // 通知栏取消：只标状态+撤保活，协程靠 ViewModel 观察
                // states 取消。直接落盘，不经门面 cancel()，避免再发
                // 一轮 ACTION_FINISH 把刚停的服务又拉起来。
                val taskId = intent.getStringExtra(EXTRA_TASK_ID).orEmpty()
                BackgroundTasks.loadState(this, taskId)
                    ?.takeIf { !it.status.isTerminal }
                    ?.let { current ->
                        BackgroundTasks.persist(
                            this,
                            current.copy(
                                status = BackgroundTaskStatus.CANCELLED,
                                updatedAt = System.currentTimeMillis(),
                            ),
                            force = true,
                        )
                    }
                refreshForeground(throttled = false)
            }
            null -> {
                // START_STICKY 重启：上个进程已死，RUNNING 任务实际
                // 已中断。标 INTERRUPTED、发一条可恢复提示、停服。
                val interrupted = BackgroundTasks.reconcileAfterProcessDeath(this)
                interrupted.forEach { notifyInterrupted(it) }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> refreshForeground(throttled = false)
        }
        return START_STICKY
    }

    private fun runningTasks(): List<BackgroundTaskState> =
        BackgroundTasks.store(this).loadAll()
            .filter { it.status == BackgroundTaskStatus.RUNNING }

    private fun refreshForeground(throttled: Boolean) {
        val running = runningTasks()
        if (running.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val now = System.currentTimeMillis()
        if (throttled && now - lastNotifyAt < NOTIFY_THROTTLE_MS) return
        lastNotifyAt = now
        ensureForeground(running)
    }

    private fun ensureForeground(running: List<BackgroundTaskState>) {
        val notification = buildForegroundNotification(running)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(FOREGROUND_NOTIFICATION_ID, notification)
        }
    }

    private fun buildForegroundNotification(running: List<BackgroundTaskState>): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.ic_session)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent(requestCode = FOREGROUND_NOTIFICATION_ID, taskId = null))
        when {
            running.isEmpty() -> builder
                .setContentTitle("PLENARA 后台任务")
                .setContentText("正在整理任务状态…")
            running.size == 1 -> {
                val task = running.single()
                builder.setContentTitle(task.title.ifBlank { "PLENARA 后台任务" })
                    .setContentText(task.detail.ifBlank { "正在后台进行，可切走继续用手机。" })
                if (task.progressPercent in 0..100) {
                    builder.setProgress(100, task.progressPercent, false)
                } else {
                    builder.setProgress(0, 0, true)
                }
                val cancelIntent = Intent(this, BackgroundTaskService::class.java).apply {
                    action = ACTION_CANCEL
                    putExtra(EXTRA_TASK_ID, task.taskId)
                }
                val cancelPending = PendingIntent.getService(
                    this,
                    task.taskId.hashCode(),
                    cancelIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(0, "取消任务", cancelPending)
            }
            else -> {
                builder.setContentTitle("${running.size} 个后台任务进行中")
                    .setContentText(running.joinToString("、") { it.title })
                    .setStyle(
                        NotificationCompat.InboxStyle().also { style ->
                            running.take(5).forEach { style.addLine(it.title) }
                        },
                    )
                    .setProgress(0, 0, true)
            }
        }
        return builder.build()
    }

    @SuppressLint("MissingPermission") // hasNotificationPermission checked at entry
    private fun notifyFinished(state: BackgroundTaskState) {
        if (!ReminderScheduler.hasNotificationPermission(this)) return
        val failed = state.status == BackgroundTaskStatus.FAILED
        val text = when {
            failed && state.error.isNotBlank() -> state.error
            state.detail.isNotBlank() -> state.detail
            failed -> "任务失败，点开查看。"
            else -> "已完成，点开查看结果。"
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_session)
            .setContentTitle(
                (if (failed) "后台任务失败：" else "后台任务完成：") +
                    state.title.ifBlank { "PLENARA" },
            )
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(
                openAppIntent(requestCode = finishedNotificationId(state.taskId), taskId = state.taskId),
            )
            .build()
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(finishedNotificationId(state.taskId), notification)
        }
    }

    @SuppressLint("MissingPermission") // hasNotificationPermission checked at entry
    private fun notifyInterrupted(state: BackgroundTaskState) {
        if (!ReminderScheduler.hasNotificationPermission(this)) return
        val text = "上次进程被系统结束，任务已中断。点开 PLENARA 可从断点继续。"
        val notification = NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_session)
            .setContentTitle("后台任务中断：" + state.title.ifBlank { "PLENARA" })
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(
                openAppIntent(requestCode = finishedNotificationId(state.taskId), taskId = state.taskId),
            )
            .build()
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(finishedNotificationId(state.taskId), notification)
        }
    }

    private fun openAppIntent(requestCode: Int, taskId: String?): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (taskId != null) putExtra(EXTRA_OPEN_TASK_ID, taskId)
        }
        return PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannels() {
        // minSdk 26，通知渠道恒存在。
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_RUNNING) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_RUNNING,
                    "后台任务",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { description = "长任务在后台进行时的保活通知" },
            )
        }
        if (manager.getNotificationChannel(CHANNEL_DONE) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DONE,
                    "后台任务完成",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = "后台长任务完成、失败或中断时提醒" },
            )
        }
    }

    companion object {
        const val CHANNEL_RUNNING = "plenara_background_tasks"
        const val CHANNEL_DONE = "plenara_background_task_done"

        /** 点开完成通知时带给 MainActivity 的任务 id extra 名。 */
        const val EXTRA_OPEN_TASK_ID = "background_task_id"

        internal const val ACTION_START = "com.plenara.app.BG_TASK_START"
        internal const val ACTION_UPDATE = "com.plenara.app.BG_TASK_UPDATE"
        internal const val ACTION_FINISH = "com.plenara.app.BG_TASK_FINISH"
        internal const val ACTION_CANCEL = "com.plenara.app.BG_TASK_CANCEL"
        internal const val EXTRA_TASK_ID = "plenara_bg_task_id"

        // 与提醒通知 id（200_000 段）错开。
        private const val FOREGROUND_NOTIFICATION_ID = 310_001
        private const val NOTIFY_THROTTLE_MS = 500L

        private fun finishedNotificationId(taskId: String): Int =
            320_000 + ((taskId.hashCode() % 40_000) + 40_000) % 40_000
    }
}

/**
 * 进程被杀后 START_STICKY 重启时的对账：与
 * [BackgroundTasks.reconcileOnLaunch] 相同，但此刻服务刚被系统
 * 拉起、serviceRunning 已为 true，不能走冷启动那条判断。
 */
internal fun BackgroundTasks.reconcileAfterProcessDeath(
    context: Context,
): List<BackgroundTaskState> {
    val store = store(context)
    val interrupted = store.loadAll()
        .filter { it.status == BackgroundTaskStatus.RUNNING }
        .map {
            it.copy(
                status = BackgroundTaskStatus.INTERRUPTED,
                updatedAt = System.currentTimeMillis(),
            )
        }
    interrupted.forEach { store.save(it) }
    publishAll(context)
    return interrupted
}
