package com.plenara.app.agent

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.plenara.app.MainActivity
import com.plenara.app.R
import com.plenara.app.data.SettingsStore
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Local reminders (v0.10.0): one-shot study reminders plus a daily review
 * reminder, delivered as notifications via [AlarmManager].
 *
 * Exact alarms are used when the platform allows them (always before
 * Android 12; on Android 12+ only with SCHEDULE_EXACT_ALARM granted,
 * checked via [AlarmManager.canScheduleExactAlarms]); otherwise the
 * alarm degrades to inexact [AlarmManager.setAndAllowWhileIdle] so a
 * reminder is late at worst, never silently dropped. POST_NOTIFICATIONS
 * is declared in the manifest and requested in-app by the settings UI
 * (ui/PermissionUi.kt, v0.11.0); without the runtime grant the
 * notification is skipped silently.
 */
object ReminderScheduler {

    const val CHANNEL_ID = "plenara_reminders"

    /** SharedPreferences file shared with the home-screen widget. */
    const val WIDGET_PREFS = "plenara_widget"

    /** Own bookkeeping: last daily schedule, for boot/timezone rescheduling. */
    private const val PREFS = "plenara_reminders"
    private const val KEY_DAILY_ENABLED = "daily_enabled"
    private const val KEY_DAILY_HOUR = "daily_hour"
    private const val KEY_DAILY_MINUTE = "daily_minute"

    internal const val EXTRA_KIND = "plenara_reminder_kind"
    internal const val EXTRA_REMINDER_ID = "plenara_reminder_id"
    internal const val EXTRA_TITLE = "plenara_reminder_title"
    internal const val EXTRA_HOUR = "plenara_reminder_hour"
    internal const val EXTRA_MINUTE = "plenara_reminder_minute"
    internal const val KIND_ONE_SHOT = "one_shot"
    internal const val KIND_DAILY = "daily"

    // Request codes: daily is fixed; one-shot ids (Room autoincrement)
    // map into a disjoint range so cancel() can rebuild the same intent.
    private const val DAILY_REQUEST_CODE = 42_001
    private const val ONE_SHOT_BASE = 100_000
    private const val ONE_SHOT_SPAN = 1_000_000

    private fun oneShotRequestCode(reminderId: Long): Int =
        ONE_SHOT_BASE + ((reminderId % ONE_SHOT_SPAN) + ONE_SHOT_SPAN).toInt() % ONE_SHOT_SPAN

    /**
     * 通知运行时权限是否已授予（v0.11.0）。API 33 以下无此运行时
     * 权限，恒为 true；通知总开关见 [areNotificationsEnabled]。
     */
    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    /** 系统通知总开关是否开启（权限授予后仍可能被用户关掉）。 */
    fun areNotificationsEnabled(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * 精确闹钟是否可用（v0.11.0）：API 31 以下恒为 true；API 31+
     * 取决于 SCHEDULE_EXACT_ALARM 授权。未授权时提醒降级为非精确
     * 闹钟（可能延迟、不会丢失），设置页给出授权引导。
     */
    fun canScheduleExactAlarms(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager(context).canScheduleExactAlarms()

    /** Schedules (or replaces) a one-shot reminder at [triggerAt] epoch ms. */
    fun schedule(context: Context, reminderId: Long, title: String, triggerAt: Long) {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_KIND, KIND_ONE_SHOT)
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_TITLE, title)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            oneShotRequestCode(reminderId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        setAlarm(context, triggerAt, pending)
    }

    /** Cancels a one-shot reminder previously set with [schedule]. */
    fun cancel(context: Context, reminderId: Long) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            oneShotRequestCode(reminderId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager(context).cancel(pending)
        pending.cancel()
    }

    /**
     * Schedules the daily review reminder for the next [hour]:[minute]
     * (today if still ahead, otherwise tomorrow). The receiver re-arms
     * it for the following day each time it fires. The schedule is also
     * mirrored into SharedPreferences so [BootReceiver] can restore it
     * after reboot / timezone change even if settings cannot be read.
     */
    fun scheduleDailyReview(context: Context, hour: Int, minute: Int) {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_DAILY_ENABLED, true)
            .putInt(KEY_DAILY_HOUR, safeHour)
            .putInt(KEY_DAILY_MINUTE, safeMinute)
            .apply()
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_KIND, KIND_DAILY)
            putExtra(EXTRA_HOUR, safeHour)
            putExtra(EXTRA_MINUTE, safeMinute)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            DAILY_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        setAlarm(context, nextDailyTrigger(safeHour, safeMinute), pending)
    }

    /** Cancels the daily review reminder and forgets its schedule. */
    fun cancelDailyReview(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_DAILY_ENABLED, false)
            .apply()
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            DAILY_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager(context).cancel(pending)
        pending.cancel()
    }

    /**
     * Re-arms the daily reminder from the mirrored schedule, if one was
     * set. Used as the fallback when DataStore settings are unreadable.
     */
    internal fun rescheduleDailyFromMarker(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_DAILY_ENABLED, false)) return
        scheduleDailyReview(
            context,
            prefs.getInt(KEY_DAILY_HOUR, 20),
            prefs.getInt(KEY_DAILY_MINUTE, 0),
        )
    }

    private fun nextDailyTrigger(hour: Int, minute: Int): Long {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (calendar.timeInMillis <= System.currentTimeMillis()) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar.timeInMillis
    }

    private fun alarmManager(context: Context): AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    @SuppressLint("MissingPermission") // canScheduleExactAlarms checked above; SecurityException caught
    private fun setAlarm(context: Context, triggerAt: Long, pending: PendingIntent) {
        val alarms = alarmManager(context)
        val canExact = canScheduleExactAlarms(context)
        try {
            if (canExact) {
                alarms.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, triggerAt, pending,
                )
            } else {
                alarms.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, triggerAt, pending,
                )
            }
        } catch (e: SecurityException) {
            // Exact-alarm permission revoked between check and set.
            runCatching {
                alarms.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, triggerAt, pending,
                )
            }
        }
    }
}

/**
 * Fires reminder notifications. Registered exported=false; only this
 * app's own PendingIntents reach it.
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra(ReminderScheduler.EXTRA_KIND)
        if (kind == ReminderScheduler.KIND_DAILY) {
            // Re-arm tomorrow first, so a notification failure (e.g. no
            // POST_NOTIFICATIONS grant) never breaks the daily chain.
            val hour = intent.getIntExtra(ReminderScheduler.EXTRA_HOUR, 20)
            val minute = intent.getIntExtra(ReminderScheduler.EXTRA_MINUTE, 0)
            ReminderScheduler.scheduleDailyReview(context, hour, minute)
            notifyDaily(context)
        } else {
            val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE)
                ?.takeIf { it.isNotBlank() } ?: "到学习时间了"
            val id = intent.getLongExtra(ReminderScheduler.EXTRA_REMINDER_ID, 0L)
            if (id > 0) {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        com.plenara.app.data.PlenaraDatabase.get(context)
                            .dao().markReminderDone(id)
                    }
                    pending.finish()
                }
            }
            notify(
                context,
                notificationId = 200_000 + (id % 100_000).toInt(),
                text = title,
                openTab = null,
            )
        }
    }

    private fun notifyDaily(context: Context) {
        // Due count is maintained by the app in the widget prefs; the
        // legacy key name is accepted as a fallback.
        val prefs = context.getSharedPreferences(
            ReminderScheduler.WIDGET_PREFS, Context.MODE_PRIVATE,
        )
        val due = when {
            prefs.contains("due_count") -> prefs.getInt("due_count", 0)
            prefs.contains("widget_due_count") -> prefs.getInt("widget_due_count", 0)
            else -> -1
        }
        val text = when {
            due > 0 -> "今天有 $due 个知识点到期复习，点开开始。"
            due == 0 -> "今天的复习已清零，来学点新的吧。"
            else -> "到复习时间了，保持连续学习。"
        }
        notify(context, notificationId = 200_001, text = text, openTab = "review")
    }

    @SuppressLint("MissingPermission") // hasNotificationPermission checked at entry
    private fun notify(
        context: Context,
        notificationId: Int,
        text: String,
        openTab: String?,
    ) {
        // Android 13+ runtime permission: declared in the manifest,
        // requested in-app from settings. Without it, stay silent.
        if (!ReminderScheduler.hasNotificationPermission(context)) return
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (openTab != null) putExtra("open_tab", openTab)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(
            context, ReminderScheduler.CHANNEL_ID,
        )
            .setSmallIcon(R.drawable.ic_review)
            .setContentTitle("PLENARA")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    private fun ensureChannel(context: Context) {
        // minSdk is 26, so notification channels always exist.
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        if (manager.getNotificationChannel(ReminderScheduler.CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    ReminderScheduler.CHANNEL_ID,
                    "学习提醒",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = "复习与学习提醒" },
            )
        }
    }
}

/**
 * Restores the daily review reminder after reboot or timezone / clock
 * changes (alarms do not survive either). Settings in DataStore are
 * the source of truth; the SharedPreferences marker written by
 * [ReminderScheduler.scheduleDailyReview] is the fallback if the
 * DataStore read fails or times out.
 *
 * One-shot reminders are not restored here: their source data lives in
 * the app database, so the app must re-schedule pending ones itself
 * (e.g. on next launch) if it wants them to survive a reboot.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            -> Unit
            else -> return
        }
        val appContext = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = withTimeoutOrNull(5_000) {
                    SettingsStore(appContext).currentPrefs()
                }
                when {
                    prefs == null ->
                        ReminderScheduler.rescheduleDailyFromMarker(appContext)
                    prefs.dailyReminderEnabled -> ReminderScheduler.scheduleDailyReview(
                        appContext,
                        prefs.dailyReminderHour,
                        prefs.dailyReminderMinute,
                    )
                    else -> ReminderScheduler.cancelDailyReview(appContext)
                }
            } catch (e: Exception) {
                runCatching { ReminderScheduler.rescheduleDailyFromMarker(appContext) }
            } finally {
                pending.finish()
            }
        }
    }
}
