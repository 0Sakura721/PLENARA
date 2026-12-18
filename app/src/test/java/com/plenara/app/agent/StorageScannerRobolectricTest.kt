package com.plenara.app.agent

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * StorageScanner 分类统计 / 清理。用 Robolectric 的真实
 * cacheDir/filesDir/externalCacheDir 落文件，每例先清干净再种
 * 已知大小的文件；不碰生产数据（sandbox 临时目录）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageScannerRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clearContents(context.cacheDir)
        context.externalCacheDir?.let { clearContents(it) }
        clearContents(context.filesDir)
        databaseFiles().forEach { it.delete() }
    }

    private fun clearContents(dir: File?) {
        dir?.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun databaseFiles(): List<File> {
        val db = context.getDatabasePath("plenara.db")
        return listOf(
            db,
            File(db.path + "-wal"),
            File(db.path + "-shm"),
            File(db.path + "-journal"),
        )
    }

    private fun write(file: File, bytes: Int): File {
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(bytes) { 1 })
        assertEquals(bytes.toLong(), file.length())
        return file
    }

    private fun category(key: String): StorageCategory =
        StorageScanner.scan(context).single { it.key == key }

    @Test
    fun scanEmptyReportsAllCategoriesZero() {
        val categories = StorageScanner.scan(context)
        assertEquals(
            listOf("cache", "generated", "images", "database", "other"),
            categories.map { it.key },
        )
        assertEquals(
            listOf("缓存", "生成文件", "图片附件", "数据库", "其他文件"),
            categories.map { it.label },
        )
        categories.forEach {
            assertEquals("${it.key} bytes", 0L, it.bytes)
            assertEquals("${it.key} count", 0, it.count)
        }
    }

    @Test
    fun scanClassifiesByDirectory() {
        write(File(context.cacheDir, "a.bin"), 100)
        write(File(context.cacheDir, "sub/b.bin"), 50)
        context.externalCacheDir?.let { write(File(it, "ext.bin"), 25) }
        write(File(context.filesDir, "generated/g1.txt"), 200)
        write(File(context.filesDir, "generated/nested/g2.txt"), 20)
        write(File(context.filesDir, "images/p.jpg"), 300)
        write(File(context.filesDir, "attachments/voice.m4a"), 40)
        write(File(context.filesDir, "misc.txt"), 10)
        write(File(context.filesDir, "plenara-library/saved.md"), 5)
        val dbFile = databaseFiles()[0]
        write(dbFile, 1000)
        write(databaseFiles()[1], 100) // -wal
        // 非数据库文件同目录不计入 database 类。
        write(File(dbFile.parentFile, "unrelated.bin"), 999)

        val cache = category("cache")
        val externalBytes = if (context.externalCacheDir != null) 25L else 0L
        val externalCount = if (context.externalCacheDir != null) 1 else 0
        assertEquals(150L + externalBytes, cache.bytes)
        assertEquals(2 + externalCount, cache.count)

        assertEquals(220L, category("generated").bytes)
        assertEquals(2, category("generated").count)
        // images 类 = images + attachments 两个根。
        assertEquals(340L, category("images").bytes)
        assertEquals(2, category("images").count)
        // database 类 = plenara.db + sidecars，不含同目录其他文件。
        assertEquals(1100L, category("database").bytes)
        assertEquals(2, category("database").count)
        // other = filesDir 其余部分（不重复计 generated/images）。
        assertEquals(15L, category("other").bytes)
        assertEquals(2, category("other").count)
    }

    @Test
    fun clearCacheFreesOnlyCacheAndKeepsDirectories() {
        val cacheFile = write(File(context.cacheDir, "sub/a.bin"), 100)
        val externalFile = context.externalCacheDir?.let { write(File(it, "e.bin"), 25) }
        val generated = write(File(context.filesDir, "generated/g.txt"), 200)

        val freed = StorageScanner.clearCache(context)
        assertEquals(100L + (externalFile?.let { 25L } ?: 0L), freed)
        assertFalse(cacheFile.exists())
        externalFile?.let { assertFalse(it.exists()) }
        // 目录本身保留，生成文件不动。
        assertTrue(File(context.cacheDir, "sub").isDirectory)
        assertTrue(generated.exists())
        assertEquals(0L, category("cache").bytes)
        // 再清一次释放 0。
        assertEquals(0L, StorageScanner.clearCache(context))
    }

    @Test
    fun clearGeneratedAndImageAttachments() {
        val generated = write(File(context.filesDir, "generated/g.txt"), 200)
        val image = write(File(context.filesDir, "images/p.jpg"), 300)
        val attachment = write(File(context.filesDir, "attachments/a.mp3"), 40)
        val misc = write(File(context.filesDir, "misc.txt"), 10)

        assertEquals(200L, StorageScanner.clearGenerated(context))
        assertFalse(generated.exists())
        assertTrue(image.exists())

        assertEquals(340L, StorageScanner.clearImageAttachments(context))
        assertFalse(image.exists())
        assertFalse(attachment.exists())
        assertTrue(misc.exists())
        assertTrue(File(context.filesDir, "images").isDirectory)
    }

    @Test
    fun cleanOldCacheOnlyDeletesAgedFiles() {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val old = write(File(context.cacheDir, "old.bin"), 100)
        val fresh = write(File(context.cacheDir, "fresh.bin"), 50)
        assertTrue(old.setLastModified(now - 10 * day))
        assertTrue(fresh.setLastModified(now))

        // maxAgeDays <= 0 是 no-op。
        assertEquals(0L, StorageScanner.cleanOldCache(context, 0))
        assertEquals(0L, StorageScanner.cleanOldCache(context, -3))
        assertTrue(old.exists())

        assertEquals(100L, StorageScanner.cleanOldCache(context, 7))
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }

    @Test
    fun dirSizeRecursiveMissingAndSingleFile() {
        val dir = File(context.filesDir, "tree")
        write(File(dir, "a.bin"), 30)
        write(File(dir, "sub/b.bin"), 70)
        assertEquals(100L, StorageScanner.dirSize(dir))
        assertEquals(30L, StorageScanner.dirSize(File(dir, "a.bin")))
        assertEquals(0L, StorageScanner.dirSize(File(dir, "不存在")))
        assertEquals(0L, StorageScanner.dirSize(File(context.filesDir, "nope")))
    }

    @Test
    fun clearCacheDoesNotFollowSymlinkOutsideRoot() {
        val outside = write(File(context.filesDir, "outside-secret.bin"), 64)
        val link = File(context.cacheDir, "link.bin")
        val created = runCatching {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
        }.isSuccess
        if (!created) return // 文件系统不支持符号链接时跳过
        write(File(context.cacheDir, "real.bin"), 10)

        val freed = StorageScanner.clearCache(context)
        // 链接指向根外文件：目标不删，释放字节只算真实缓存文件
        // （链接本身若被删也不计入目标大小）。
        assertTrue(outside.exists())
        assertEquals(64L, outside.length())
        assertTrue(freed <= 10L)
    }
}
