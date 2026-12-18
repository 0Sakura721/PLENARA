package com.plenara.app.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.plenara.app.agent.ReminderScheduler

/**
 * 提醒权限状态卡（v0.11.0 包二）：通知权限（API 33+ 运行时申请）与
 * 精确闹钟权限（API 31+ 系统设置授权）的状态展示 + 申请/引导入口。
 *
 * 状态在每次 ON_RESUME 时重读（从系统设置返回即刷新）；申请走
 * rememberLauncherForActivityResult，被拒后给出「去系统设置」引导。
 * [requestSignal] 变化（>0）时若通知权限未授予则自动发起一次申请，
 * 供「首次开启每日提醒」入口拦截调用。
 */
@Composable
fun ReminderPermissionCard(
    modifier: Modifier = Modifier,
    requestSignal: Int = 0,
) {
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 读状态是轻量系统查询（非 IO），refreshTick 变化时重算即可。
    val notificationGranted = remember(refreshTick) {
        ReminderScheduler.hasNotificationPermission(context)
    }
    val notificationsEnabled = remember(refreshTick) {
        ReminderScheduler.areNotificationsEnabled(context)
    }
    val exactAlarmGranted = remember(refreshTick) {
        ReminderScheduler.canScheduleExactAlarms(context)
    }
    // 本次会话内是否申请过且被拒：被拒后主按钮切换为系统设置引导。
    var deniedOnce by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        deniedOnce = !granted
        refreshTick++
    }

    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ReminderScheduler.hasNotificationPermission(context)
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 首次设提醒入口拦截：信号变化时自动申请（已授予则无动作）。
    LaunchedEffect(requestSignal) {
        if (requestSignal > 0) requestNotificationPermission()
    }

    val activity = context as? Activity
    // 系统不再弹申请框（永久拒绝）时只能去系统设置开启。
    val permanentlyDenied = deniedOnce && activity != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !notificationGranted &&
        !ActivityCompat.shouldShowRequestPermissionRationale(
            activity, Manifest.permission.POST_NOTIFICATIONS,
        )

    Column(modifier = modifier.fillMaxWidth()) {
        // ---- 通知权限 ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(
                kind = PIconKind.Bell,
                color = MaterialTheme.colorScheme.primary,
                size = 34.dp,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "通知权限",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    when {
                        notificationGranted && notificationsEnabled ->
                            "已允许，提醒到点会弹出通知"
                        notificationGranted ->
                            "权限已允许，但系统里通知被关闭，提醒不会弹出"
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ->
                            "系统里通知被关闭，提醒不会弹出"
                        permanentlyDenied ->
                            "已被拒绝且系统不再弹窗，请到系统设置里开启"
                        deniedOnce ->
                            "未允许，提醒到点不会弹出通知"
                        else ->
                            "未允许，开启提醒前需要先允许通知"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!notificationGranted || !notificationsEnabled) {
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.padding(start = 44.dp)) {
                if (!notificationGranted &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !permanentlyDenied
                ) {
                    Button(onClick = { requestNotificationPermission() }) {
                        Text("允许通知")
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { openAppNotificationSettings(context) },
                    ) { Text("去系统设置") }
                } else {
                    OutlinedButton(
                        onClick = { openAppNotificationSettings(context) },
                    ) { Text("去系统设置开启通知") }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // ---- 精确闹钟 ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(
                kind = PIconKind.Clock,
                color = MaterialTheme.colorScheme.primary,
                size = 34.dp,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "精确提醒时间",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    when {
                        exactAlarmGranted ->
                            "已允许，提醒会准时发出"
                        else ->
                            "未允许，提醒可能延迟几分钟（不会丢失）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!exactAlarmGranted) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { openExactAlarmSettings(context) },
                modifier = Modifier.padding(start = 44.dp),
            ) { Text("去系统设置允许精确闹钟") }
        }
    }
}

/** 打开本应用的系统通知设置页；个别 ROM 不支持时退回应用详情页。 */
private fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        // EXTRA_APP_PACKAGE 自 API 26 起可用（minSdk 26）。
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        openAppDetailsSettings(context)
    }
}

/** 打开精确闹钟授权页（API 31+）；不支持时退回应用详情页。 */
private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(
        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
        Uri.parse("package:" + context.packageName),
    )
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        openAppDetailsSettings(context)
    }
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:" + context.packageName),
    )
    runCatching { context.startActivity(intent) }
}
