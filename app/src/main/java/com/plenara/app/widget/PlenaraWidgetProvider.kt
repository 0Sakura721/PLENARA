package com.plenara.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.plenara.app.MainActivity
import com.plenara.app.R
import com.plenara.app.agent.ReminderScheduler

/**
 * Home-screen widget (v0.10.0): today's due-review count, learning
 * streak, a quick-ask shortcut and a jump straight into review.
 *
 * The widget only renders what [WidgetData] last wrote into the
 * "plenara_widget" SharedPreferences (due_count / streak); the app is
 * responsible for keeping those values fresh.
 */
class PlenaraWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val views = buildRemoteViews(context)
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, views) }
    }
}

/** Writes widget data and refreshes every placed widget instance. */
object WidgetData {

    const val KEY_DUE_COUNT = "due_count"
    const val KEY_STREAK = "streak"

    fun update(context: Context, dueCount: Int, streak: Int) {
        context.getSharedPreferences(ReminderScheduler.WIDGET_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_DUE_COUNT, dueCount.coerceAtLeast(0))
            .putInt(KEY_STREAK, streak.coerceAtLeast(0))
            .putLong("updated_at", System.currentTimeMillis())
            .apply()
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(
            ComponentName(context, PlenaraWidgetProvider::class.java),
        )
        if (ids.isNotEmpty()) {
            val views = buildRemoteViews(context)
            ids.forEach { id -> manager.updateAppWidget(id, views) }
        }
    }
}

private fun buildRemoteViews(context: Context): RemoteViews {
    val prefs = context.getSharedPreferences(
        ReminderScheduler.WIDGET_PREFS, Context.MODE_PRIVATE,
    )
    val dueCount = prefs.getInt(WidgetData.KEY_DUE_COUNT, 0)
    val streak = prefs.getInt(WidgetData.KEY_STREAK, 0)

    return RemoteViews(context.packageName, R.layout.widget_plenara).apply {
        setTextViewText(
            R.id.widget_due_count,
            if (dueCount > 0) "今日到期 $dueCount" else "今日复习已清零",
        )
        setTextViewText(
            R.id.widget_streak,
            if (streak > 0) "连续学习 $streak 天" else "开始连续学习",
        )
        setOnClickPendingIntent(
            R.id.widget_root,
            openAppPendingIntent(context, requestCode = 7_101, route = "home") {
                putExtra("open_tab", "home")
            },
        )
        setOnClickPendingIntent(
            R.id.widget_btn_ask,
            openAppPendingIntent(context, requestCode = 7_102, route = "ask") {
                putExtra("quick_ask", true)
                // 打开学习页后自动聚焦输入框并弹出键盘（v0.11.0）。
                putExtra("focus_input", true)
            },
        )
        setOnClickPendingIntent(
            R.id.widget_btn_review,
            openAppPendingIntent(context, requestCode = 7_103, route = "review") {
                putExtra("open_tab", "review")
            },
        )
    }
}

private fun openAppPendingIntent(
    context: Context,
    requestCode: Int,
    route: String,
    extras: Intent.() -> Unit = {},
): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        // Distinct data per button: PendingIntent equality ignores
        // extras, so routes must differ by more than their extras.
        data = Uri.parse("plenara://widget/$route")
        extras()
    }
    return PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
