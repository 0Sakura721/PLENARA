package com.plenara.app.agent

import android.content.Context
import java.io.File

/** One storage-page row: stable [key], Chinese [label], size, file count. */
data class StorageCategory(
    val key: String,
    val label: String,
    val bytes: Long,
    val count: Int,
)

/**
 * On-device storage accounting and cleanup (v0.11.1).
 *
 * Real on-disk homes (verified against the code):
 * - cache: cacheDir + externalCacheDir (update APKs, drawing pad, imports)
 * - generated: filesDir/generated (model-generated files / images / OCR)
 * - image attachments: filesDir/images (picked + shared images) and
 *   filesDir/attachments (picked audio / video / files)
 * - database: plenara.db plus its -wal / -shm sidecars
 * - other: the rest of filesDir (incl. plenara-library saved copies)
 *
 * Every function here is synchronous file IO: callers MUST invoke them
 * on an IO dispatcher, never on the main / click path (red line 5).
 * Clearing deletes files only, never the directories themselves, and
 * returns the number of bytes actually freed. Nothing throws.
 */
object StorageScanner {

    private const val DB_NAME = "plenara.db"
    private const val DAY_MS = 86_400_000L

    fun scan(context: Context): List<StorageCategory> {
        val app = context.applicationContext
        val cache = statsOf(cacheRoots(app))
        val generated = statsOf(listOf(File(app.filesDir, "generated")))
        val images = statsOf(imageRoots(app))
        val database = statsOf(databaseFiles(app))
        val filesTotal = statsOf(listOf(app.filesDir))
        // "Other" is whatever else lives under filesDir; the database
        // sits outside filesDir so it is not double-counted here.
        val otherBytes = (filesTotal.first - generated.first - images.first)
            .coerceAtLeast(0L)
        val otherCount = (filesTotal.second - generated.second - images.second)
            .coerceAtLeast(0)
        return listOf(
            StorageCategory("cache", "缓存", cache.first, cache.second),
            StorageCategory("generated", "生成文件", generated.first, generated.second),
            StorageCategory("images", "图片附件", images.first, images.second),
            StorageCategory("database", "数据库", database.first, database.second),
            StorageCategory("other", "其他文件", otherBytes, otherCount),
        )
    }

    /** Deletes every cache file; returns freed bytes. */
    fun clearCache(context: Context): Long =
        clearRoots(cacheRoots(context.applicationContext), olderThan = 0L)

    /** Deletes model-generated files; returns freed bytes. */
    fun clearGenerated(context: Context): Long = clearRoots(
        listOf(File(context.applicationContext.filesDir, "generated")),
        olderThan = 0L,
    )

    /**
     * Deletes picked image / attachment files; returns freed bytes.
     * Messages keep their (now dangling) paths and degrade to a
     * filename note, same as any missing attachment.
     */
    fun clearImageAttachments(context: Context): Long =
        clearRoots(imageRoots(context.applicationContext), olderThan = 0L)

    /**
     * Deletes cache files last modified more than [maxAgeDays] ago;
     * maxAgeDays <= 0 is a no-op. Returns freed bytes.
     */
    fun cleanOldCache(context: Context, maxAgeDays: Int): Long {
        if (maxAgeDays <= 0) return 0L
        val cutoff = System.currentTimeMillis() - maxAgeDays * DAY_MS
        return clearRoots(cacheRoots(context.applicationContext), olderThan = cutoff)
    }

    /** Total size of [file] (recursive for directories); 0 if missing. */
    fun dirSize(file: File): Long = statsOf(listOf(file)).first

    // ---- internals ----

    private fun cacheRoots(app: Context): List<File> =
        listOfNotNull(app.cacheDir, app.externalCacheDir)

    private fun imageRoots(app: Context): List<File> = listOf(
        File(app.filesDir, "images"),
        File(app.filesDir, "attachments"),
    )

    private fun databaseFiles(app: Context): List<File> {
        val db = app.getDatabasePath(DB_NAME)
        return listOf(
            db,
            File(db.path + "-wal"),
            File(db.path + "-shm"),
            File(db.path + "-journal"),
        )
    }

    /** (bytes, fileCount) across [roots]; missing roots count as zero. */
    private fun statsOf(roots: List<File>): Pair<Long, Int> {
        var bytes = 0L
        var count = 0
        for (root in roots) {
            forEachFile(root) { file ->
                bytes += file.length().coerceAtLeast(0L)
                count += 1
            }
        }
        return bytes to count
    }

    /**
     * Deletes files under [roots] (only those modified before
     * [olderThan] when it is > 0). Directories are left in place.
     * Returns freed bytes.
     */
    private fun clearRoots(roots: List<File>, olderThan: Long): Long {
        var freed = 0L
        for (root in roots) {
            val rootPath = runCatching { root.canonicalPath }.getOrNull()
                ?: continue
            // Collect first: deleting while walking can skip entries.
            val targets = mutableListOf<File>()
            forEachFile(root) { file ->
                if (olderThan <= 0L || file.lastModified() < olderThan) {
                    targets.add(file)
                }
            }
            for (file in targets) {
                // Never follow a link out of the app-private root.
                val path = runCatching { file.canonicalPath }.getOrNull()
                    ?: continue
                if (path != rootPath && !path.startsWith(rootPath + File.separator)) {
                    continue
                }
                val size = file.length().coerceAtLeast(0L)
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    freed += size
                }
            }
        }
        return freed
    }

    private fun forEachFile(root: File, action: (File) -> Unit) {
        runCatching {
            if (!root.exists()) return
            if (root.isFile) {
                action(root)
                return
            }
            root.walkTopDown().forEach { entry ->
                if (entry.isFile) action(entry)
            }
        }
    }
}
