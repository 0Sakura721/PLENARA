package com.plenara.app.agent

import android.content.Context
import com.plenara.app.data.AppPreferences
import com.plenara.app.data.PlenaraDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Startup data maintenance (v0.11.1): trash retention, per-session
 * auto-expire and cache auto-clean, driven by [AppPreferences].
 *
 * Runs once at startup from a background scope; every step is
 * best-effort and independent, so one failure never blocks the others
 * or app launch. Returns a short Chinese summary of what happened,
 * or an empty string when nothing needed doing. Never throws except
 * [CancellationException].
 */
object DataPolicy {

    private const val DAY_MS = 86_400_000L

    suspend fun runStartupMaintenance(
        context: Context,
        dao: PlenaraDao,
        prefs: AppPreferences,
    ): String {
        val now = System.currentTimeMillis()
        val parts = mutableListOf<String>()

        // 1) Trash retention: permanently delete expired trash.
        //    retention 0 = keep forever.
        if (prefs.trashRetentionDays > 0) {
            runStep {
                val cutoff = now - prefs.trashRetentionDays * DAY_MS
                val purged = dao.purgeExpiredTrashSessions(cutoff) +
                    dao.purgeExpiredTrashSources(cutoff) +
                    dao.purgeExpiredTrashWrong(cutoff) +
                    dao.purgeExpiredTrashCards(cutoff) +
                    dao.purgeExpiredTrashDecks(cutoff)
                if (purged > 0) {
                    parts.add("已彻底删除回收站中 $purged 项过期内容")
                }
            }
        }

        // 2) Session auto-expire: hard delete, or soft delete to trash.
        runStep {
            val due = dao.sessionsDueAutoDelete(now)
            var handled = 0
            for (session in due) {
                val done = runCatching {
                    if (prefs.autoDeleteHard) {
                        dao.deleteSession(session.id)
                        1
                    } else {
                        dao.softDeleteSession(session.id, now)
                    }
                }.getOrDefault(0)
                if (done > 0) handled += 1
            }
            if (handled > 0) {
                parts.add(
                    if (prefs.autoDeleteHard) {
                        "$handled 个会话已按自动过期设置删除"
                    } else {
                        "$handled 个会话已按自动过期设置移入回收站"
                    },
                )
            }
        }

        // 3) Cache auto-clean (file IO on the IO dispatcher).
        if (prefs.cacheAutoCleanDays > 0) {
            runStep {
                val freed = withContext(Dispatchers.IO) {
                    StorageScanner.cleanOldCache(context, prefs.cacheAutoCleanDays)
                }
                if (freed > 0L) {
                    parts.add("已自动清理缓存 ${formatBytes(freed)}")
                }
            }
        }

        return parts.joinToString("；")
    }

    /** Runs one maintenance step, swallowing failures (not cancellation). */
    private suspend fun runStep(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort: startup must never fail over housekeeping.
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
}
