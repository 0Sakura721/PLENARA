package com.plenara.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.plenara.app.net.UpdateChecker
import com.plenara.app.net.UpdateInfo
import java.util.Locale

/**
 * Update-check UI (v0.11.0), purely parameter/callback driven: the
 * coordinator owns [UpdateUiState] and performs check/download/install
 * through [UpdateChecker] off the main thread. Every state keeps a
 * browser direct-link fallback so the user can always update manually.
 *
 * Icons are line icons from the design system (PIcon); no letter blocks.
 */

/** Update flow state, owned by the coordinator. */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState

    /** Latest release is not newer than the running version. */
    data class UpToDate(val latestVersion: String) : UpdateUiState

    /** A newer release exists; nothing downloaded yet. */
    data class Available(val info: UpdateInfo) : UpdateUiState

    /**
     * Downloading; [totalBytes] 0 means unknown size. Progress values
     * arrive from the IO thread — the coordinator posts them into state.
     */
    data class Downloading(
        val info: UpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateUiState

    /** APK downloaded to cache; ready for the system installer. */
    data class Downloaded(val info: UpdateInfo) : UpdateUiState

    /** Check/download/install failed; [info] kept when already known. */
    data class Failed(
        val message: String,
        val info: UpdateInfo? = null,
    ) : UpdateUiState
}

/**
 * About-page update block: current version, auto-check switch, manual
 * check, and the state-driven result area (new version card, download
 * progress, install action, failure fallback). [canInstall] comes from
 * UpdateChecker.canInstallPackages, re-read by the coordinator whenever
 * the page resumes so returning from the system grant page updates it.
 */
@Composable
fun UpdateSettingsSection(
    currentVersion: String,
    autoCheckEnabled: Boolean,
    onAutoCheckChange: (Boolean) -> Unit,
    state: UpdateUiState,
    lastCheckedText: String?,
    canInstall: Boolean,
    onCheckNow: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onOpenFallback: () -> Unit,
    onOpenInstallPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIconChip(kind = PIconKind.Refresh, color = scheme.growthColor)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "检查更新",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "当前版本 v$currentVersion",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (state is UpdateUiState.Available ||
                state is UpdateUiState.Downloaded
            ) {
                PBadge(text = "有新版本", color = scheme.successColor)
            }
        }
        Spacer(Modifier.height(PDim.gapS))
        PSwitchRow(
            label = "自动检查更新",
            description = "启动时偶尔检查 GitHub 最新发布，有新版时提醒",
            checked = autoCheckEnabled,
            onCheckedChange = onAutoCheckChange,
        )
        if (!lastCheckedText.isNullOrBlank()) {
            Text(
                "上次检查：$lastCheckedText",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(PDim.gapM))

        UpdateStateContent(
            state = state,
            currentVersion = currentVersion,
            canInstall = canInstall,
            onDownloadAndInstall = onDownloadAndInstall,
            onInstallDownloaded = onInstallDownloaded,
            onOpenFallback = onOpenFallback,
            onOpenInstallPermission = onOpenInstallPermission,
        )

        Spacer(Modifier.height(PDim.gapM))
        val busy = state is UpdateUiState.Checking ||
            state is UpdateUiState.Downloading
        PGhostButton(
            text = if (state is UpdateUiState.Checking) {
                "正在检查…"
            } else {
                "立即检查更新"
            },
            onClick = onCheckNow,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Startup / prompt dialog for a discovered update. Reuses the same
 * state content as the settings block; the coordinator shows it only
 * when a check found a newer version and the user has not dismissed
 * that version.
 */
@Composable
fun UpdateAvailableDialog(
    state: UpdateUiState,
    currentVersion: String,
    canInstall: Boolean,
    onDownloadAndInstall: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onOpenFallback: () -> Unit,
    onOpenInstallPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    val info = when (state) {
        is UpdateUiState.Available -> state.info
        is UpdateUiState.Downloading -> state.info
        is UpdateUiState.Downloaded -> state.info
        is UpdateUiState.Failed -> state.info
        else -> null
    } ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发现新版本 v${info.versionName}") },
        text = {
            UpdateStateContent(
                state = state,
                currentVersion = currentVersion,
                canInstall = canInstall,
                onDownloadAndInstall = onDownloadAndInstall,
                onInstallDownloaded = onInstallDownloaded,
                onOpenFallback = onOpenFallback,
                onOpenInstallPermission = onOpenInstallPermission,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("稍后再说") }
        },
    )
}

@Composable
private fun UpdateStateContent(
    state: UpdateUiState,
    currentVersion: String,
    canInstall: Boolean,
    onDownloadAndInstall: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onOpenFallback: () -> Unit,
    onOpenInstallPermission: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    when (state) {
        is UpdateUiState.Idle -> Unit
        is UpdateUiState.Checking -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "正在向 GitHub 查询最新发布…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        is UpdateUiState.UpToDate -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PIcon(
                    kind = PIconKind.Check,
                    color = scheme.successColor,
                    size = 18.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "已是最新版本（v${state.latestVersion}）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.successColor,
                )
            }
        }
        is UpdateUiState.Available -> {
            UpdateInfoCard(
                info = state.info,
                currentVersion = currentVersion,
            )
            Spacer(Modifier.height(PDim.gapM))
            if (!canInstall) {
                InstallPermissionHint(onOpenInstallPermission)
                Spacer(Modifier.height(PDim.gapS))
            }
            PPrimaryButton(
                text = "下载并安装 v${state.info.versionName}",
                onClick = onDownloadAndInstall,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(PDim.gapS))
            PGhostButton(
                text = "用浏览器下载（直链）",
                onClick = onOpenFallback,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        is UpdateUiState.Downloading -> {
            UpdateInfoCard(
                info = state.info,
                currentVersion = currentVersion,
            )
            Spacer(Modifier.height(PDim.gapM))
            val fraction = if (state.totalBytes > 0) {
                (state.downloadedBytes.toFloat() / state.totalBytes)
                    .coerceIn(0f, 1f)
            } else {
                0f
            }
            PProgressBar(progress = fraction)
            Spacer(Modifier.height(PDim.gapS))
            Text(
                if (state.totalBytes > 0) {
                    "正在下载… ${(fraction * 100).toInt()}% · " +
                        "${formatUpdateBytes(state.downloadedBytes)} / " +
                        formatUpdateBytes(state.totalBytes)
                } else {
                    "正在下载… ${formatUpdateBytes(state.downloadedBytes)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        is UpdateUiState.Downloaded -> {
            UpdateInfoCard(
                info = state.info,
                currentVersion = currentVersion,
            )
            Spacer(Modifier.height(PDim.gapM))
            if (!canInstall) {
                InstallPermissionHint(onOpenInstallPermission)
                Spacer(Modifier.height(PDim.gapS))
            }
            PPrimaryButton(
                text = "立即安装 v${state.info.versionName}",
                onClick = onInstallDownloaded,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(PDim.gapS))
            Text(
                "安装包已下载到本机缓存，点上方按钮交给系统安装器；" +
                    "若安装器无响应，可改用浏览器直链重新下载。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(PDim.gapS))
            PGhostButton(
                text = "用浏览器下载（直链）",
                onClick = onOpenFallback,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        is UpdateUiState.Failed -> {
            state.info?.let { info ->
                UpdateInfoCard(info = info, currentVersion = currentVersion)
                Spacer(Modifier.height(PDim.gapM))
            }
            Row(verticalAlignment = Alignment.Top) {
                PIcon(
                    kind = PIconKind.Shield,
                    color = scheme.error,
                    size = 18.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.error,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(PDim.gapM))
            if (state.info != null) {
                PPrimaryButton(
                    text = "重试下载并安装",
                    onClick = onDownloadAndInstall,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(PDim.gapS))
            }
            PGhostButton(
                text = "用浏览器下载最新版（直链）",
                onClick = onOpenFallback,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(PDim.gapS))
            Text(
                "直链：${UpdateChecker.FALLBACK_APK_URL}",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun UpdateInfoCard(info: UpdateInfo, currentVersion: String) {
    val scheme = MaterialTheme.colorScheme
    var notesExpanded by remember(info.versionName) {
        mutableStateOf(false)
    }
    PCard(
        modifier = Modifier.fillMaxWidth(),
        accent = scheme.successColor,
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PIcon(
                    kind = PIconKind.Spark,
                    color = scheme.successColor,
                    size = 20.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "v$currentVersion → v${info.versionName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (info.apkSizeBytes > 0) {
                    PBadge(
                        text = formatUpdateBytes(info.apkSizeBytes),
                        color = scheme.infoColor,
                    )
                }
            }
            if (info.title.isNotBlank()) {
                Spacer(Modifier.height(PDim.gapS))
                Text(
                    info.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (info.notes.isNotBlank()) {
                Spacer(Modifier.height(PDim.gapS))
                Text(
                    info.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = if (notesExpanded) Int.MAX_VALUE else 6,
                    overflow = TextOverflow.Ellipsis,
                )
                if (info.notes.length > 240) {
                    TextButton(
                        onClick = { notesExpanded = !notesExpanded },
                    ) {
                        Text(if (notesExpanded) "收起更新说明" else "展开更新说明")
                    }
                }
            }
        }
    }
}

@Composable
private fun InstallPermissionHint(onOpenInstallPermission: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    PCard(
        modifier = Modifier.fillMaxWidth(),
        accent = scheme.warningColor,
    ) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                PIcon(
                    kind = PIconKind.Shield,
                    color = scheme.warningColor,
                    size = 18.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "系统尚未允许 PLENARA 安装应用。下载可以先完成，" +
                        "但安装前需要到系统设置里允许「安装未知应用」。",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(PDim.gapS))
            PGhostButton(
                text = "去系统设置授权",
                onClick = onOpenInstallPermission,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun formatUpdateBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 ->
        String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 ->
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
    else ->
        String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
}
