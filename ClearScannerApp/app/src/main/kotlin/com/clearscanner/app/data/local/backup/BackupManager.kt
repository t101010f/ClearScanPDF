package com.clearscanner.app.data.local.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.clearscanner.app.data.local.db.AppDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

private const val MANIFEST_ENTRY = "clearscanner_backup.manifest"
private const val BACKUP_FORMAT_VERSION = 2
private const val DB_ENTRY_PREFIX = "db/"
private const val FILES_ENTRY_PREFIX = "files/"
private const val COPY_BUFFER = 64 * 1024

/** Directories under filesDir that hold user data. Everything else (settings, cached PDFs) is not backed up. */
private val DATA_DIRS = listOf("pages", "signatures")

/** A failure with a message that can be shown to the user as is. */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What a backup or restore contained; [skippedDocuments] counts restored-away documents that had no pages. */
data class BackupSummary(
    val documents: Int,
    val pages: Int,
    val missingFiles: Int = 0,
    val skippedDocuments: Int = 0
)

/**
 * Fully local, user-initiated backup/restore — replaces the original app's cloud sync, which
 * depended on a vendor backend this rebuild does not own.
 *
 * The app database runs in WAL mode, so recent writes live in `clearscanner.db-wal` until a
 * checkpoint moves them into `clearscanner.db`. Backup therefore checkpoints (and actually reads the
 * result: the PRAGMA cursor is lazy and does nothing until read), copies the database to a private
 * snapshot, folds any remaining WAL into the snapshot and verifies it before zipping.
 *
 * Backup zip layout (format 2): `db/clearscanner.db`, `files/pages/…`, `files/signatures/…`, and the
 * manifest as the **last** entry, listing every file with its size plus the document/page counts.
 * Restore extracts to a temporary folder, validates it, fixes the absolute image paths stored in the
 * database and only then swaps it in, so a broken backup never damages the current data. The caller
 * must restart the process afterwards because the Room instance is closed.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase
) {
    suspend fun backupTo(output: OutputStream, onProgress: (Float) -> Unit = {}): BackupSummary =
        withContext(Dispatchers.IO) {
            val snapshot = File(context.cacheDir, "backup_snapshot.db")
            try {
                val stats = createSnapshot(snapshot)

                val files = DATA_DIRS.flatMap { dir ->
                    File(context.filesDir, dir).walkTopDown().filter { it.isFile }.toList()
                }
                val total = (files.sumOf { it.length() } + snapshot.length()).coerceAtLeast(1L)
                var written = 0L
                fun advance(n: Long) { written += n; onProgress((written.toFloat() / total).coerceIn(0f, 1f)) }

                val listing = StringBuilder()
                ZipOutputStream(BufferedOutputStream(output, COPY_BUFFER)).use { zip ->
                    zip.setLevel(Deflater.BEST_SPEED)
                    addFileToZip(zip, snapshot, DB_ENTRY_PREFIX + AppDatabase.DATABASE_NAME, ::advance)
                    files.forEach { file ->
                        val relative = file.relativeTo(context.filesDir).path.replace('\\', '/')
                        val size = addFileToZip(zip, file, FILES_ENTRY_PREFIX + relative, ::advance)
                        listing.append("f\t").append(size).append('\t').append(relative).append('\n')
                    }
                    val manifest = "version=$BACKUP_FORMAT_VERSION\ncount=${files.size}\n" +
                        "documents=${stats.documents}\npages=${stats.pages}\n$listing"
                    zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                    zip.write(manifest.toByteArray())
                    zip.closeEntry()
                }
                onProgress(1f)
                stats
            } finally {
                deleteWithSidecars(snapshot)
            }
        }

    /**
     * Writes a self-contained copy of the live database to [snapshot] (checkpointed, WAL folded in) and
     * returns its counts. A document with no pages in the live database stays as it is; restore drops it.
     */
    private fun createSnapshot(snapshot: File): BackupSummary {
        val live = context.getDatabasePath(AppDatabase.DATABASE_NAME)
        checkpointLive()
        deleteWithSidecars(snapshot)
        live.copyTo(snapshot, overwrite = true)
        // A write that raced the checkpoint may still sit in the WAL; take it along.
        val wal = File(live.path + "-wal")
        if (wal.isFile && wal.length() > 0) wal.copyTo(File(snapshot.path + "-wal"), overwrite = true)

        val db = try {
            SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READWRITE)
        } catch (e: Exception) {
            throw BackupException("تعذّر إنشاء نسخة سليمة، أعد المحاولة", e)
        }
        try {
            // Reading the result is what actually runs the checkpoint on the snapshot.
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            return summarize(db)
        } finally {
            db.close()
            File(snapshot.path + "-wal").delete()
            File(snapshot.path + "-shm").delete()
        }
    }

    /** Moves everything in the live WAL into the main database file; the result row must be read. */
    private fun checkpointLive() {
        database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
    }

    private fun countOrphanDocuments(db: SQLiteDatabase): Int = db.rawQuery(
        "SELECT COUNT(*) FROM documents d WHERE d.pageCount > 0 AND NOT EXISTS (SELECT 1 FROM pages p WHERE p.documentId = d.id)",
        null
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    private fun summarize(db: SQLiteDatabase): BackupSummary {
        val documents = db.rawQuery("SELECT COUNT(*) FROM documents", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        var pages = 0
        var missing = 0
        db.rawQuery("SELECT imagePath FROM pages", null).use { c ->
            while (c.moveToNext()) {
                pages++
                if (!File(c.getString(0)).isFile) missing++
            }
        }
        return BackupSummary(documents, pages, missing)
    }

    /**
     * [totalBytes] is the size of the zip (for progress); 0 when unknown. After this returns the app
     * database is closed and the process must be restarted.
     */
    suspend fun restoreFrom(input: InputStream, totalBytes: Long = 0, onProgress: (Float) -> Unit = {}): BackupSummary =
        withContext(Dispatchers.IO) {
            val staging = File(context.filesDir, "restore_tmp")
            staging.deleteRecursively()
            try {
                val counting = CountingInputStream(input) { read ->
                    if (totalBytes > 0) onProgress((read.toFloat() / totalBytes).coerceIn(0f, 0.95f))
                }
                val expected = extract(counting, staging)
                val dbFile = File(staging, DB_ENTRY_PREFIX + AppDatabase.DATABASE_NAME)
                val summary = prepareDatabase(dbFile, expected)
                swapIn(staging, dbFile)
                onProgress(1f)
                summary
            } catch (e: BackupException) {
                throw e
            } catch (e: ZipException) {
                throw BackupException("ملف النسخة ناقص أو تالف", e)
            } catch (e: IOException) {
                val noSpace = e.message?.contains("ENOSPC", true) == true || e.message?.contains("No space", true) == true
                throw BackupException(if (noSpace) "مساحة التخزين غير كافية للاستعادة" else "ملف النسخة ناقص أو تالف", e)
            } finally {
                staging.deleteRecursively()
            }
        }

    /** Document/page counts recorded in a backup's manifest (null for backups made before they were recorded). */
    private data class ExpectedCounts(val documents: Int?, val pages: Int?)

    /** Unpacks the zip into [staging] and checks it against the manifest. */
    private fun extract(input: InputStream, staging: File): ExpectedCounts {
        val root = staging.canonicalFile
        staging.mkdirs()
        var manifest: String? = null
        val sizes = HashMap<String, Long>()
        var sawEntry = false

        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                sawEntry = true
                val name = entry.name
                when {
                    entry.isDirectory -> Unit
                    name == MANIFEST_ENTRY -> manifest = zip.readBytes().toString(Charsets.UTF_8)
                    name.startsWith(DB_ENTRY_PREFIX) && name.removePrefix(DB_ENTRY_PREFIX) == AppDatabase.DATABASE_NAME ->
                        sizes[name] = copyEntry(zip, File(staging, name), root)
                    name.startsWith(FILES_ENTRY_PREFIX) -> {
                        val relative = name.removePrefix(FILES_ENTRY_PREFIX)
                        // Backups of format 1 also contained settings and cached PDFs; those are not restored.
                        if (DATA_DIRS.any { relative.startsWith("$it/") }) sizes[name] = copyEntry(zip, File(staging, name), root)
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val text = manifest
        if (!sawEntry || text == null) throw BackupException("ليس ملف نسخة احتياطية كاملة من T Scanner")
        if (!File(staging, DB_ENTRY_PREFIX + AppDatabase.DATABASE_NAME).isFile) throw BackupException("ملف النسخة لا يحتوي على قاعدة البيانات")

        val lines = text.lines()
        fun value(key: String) = lines.firstOrNull { it.startsWith("$key=") }?.removePrefix("$key=")?.trim()?.toIntOrNull()
        val version = value("version") ?: 1
        if (version >= 2) {
            val expected = lines.filter { it.startsWith("f\t") }.map { it.split('\t', limit = 3) }
            val count = value("count")
            if (count != null && count != expected.size) throw BackupException("ملف النسخة ناقص أو تالف")
            for (parts in expected) {
                if (parts.size < 3) throw BackupException("ملف النسخة ناقص أو تالف")
                val actual = sizes[FILES_ENTRY_PREFIX + parts[2]]
                if (actual == null || actual != parts[1].toLongOrNull()) throw BackupException("ملف النسخة ناقص أو تالف")
            }
        }
        return ExpectedCounts(value("documents"), value("pages"))
    }

    private fun copyEntry(zip: ZipInputStream, target: File, root: File): Long {
        val canonical = target.canonicalFile
        if (!canonical.path.startsWith(root.path + File.separator)) throw BackupException("ملف النسخة غير صالح")
        canonical.parentFile?.mkdirs()
        var size = 0L
        canonical.outputStream().use { out ->
            val buffer = ByteArray(COPY_BUFFER)
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                size += n
            }
        }
        return size
    }

    /**
     * Checks the extracted database against the manifest, drops documents that lost their pages (made by
     * older versions that did not checkpoint), and rewrites the absolute image paths it stores (they
     * contain the app's files directory, which can differ from the device the backup came from).
     */
    private fun prepareDatabase(dbFile: File, expected: ExpectedCounts): BackupSummary {
        val db = try {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
        } catch (e: Exception) {
            throw BackupException("قاعدة البيانات في النسخة تالفة", e)
        }
        var skipped = 0
        val result: BackupSummary
        try {
            val ok = db.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst() && it.getString(0) == "ok" }
            if (!ok) throw BackupException("قاعدة البيانات في النسخة تالفة")

            val before = summarize(db)
            if ((expected.documents != null && expected.documents != before.documents) ||
                (expected.pages != null && expected.pages != before.pages)
            ) throw BackupException("ملف النسخة ناقص أو تالف")

            val filesDir = context.filesDir.absolutePath
            db.beginTransaction()
            try {
                skipped = countOrphanDocuments(db)
                if (skipped > 0) {
                    db.execSQL(
                        "DELETE FROM documents WHERE pageCount > 0 AND NOT EXISTS (SELECT 1 FROM pages p WHERE p.documentId = documents.id)"
                    )
                }
                db.execSQL(
                    "UPDATE pages SET imagePath = ? || substr(imagePath, instr(imagePath, '/pages/')) WHERE instr(imagePath, '/pages/') > 0",
                    arrayOf(filesDir)
                )
                db.execSQL(
                    "UPDATE signatures SET imagePath = ? || substr(imagePath, instr(imagePath, '/signatures/')) WHERE instr(imagePath, '/signatures/') > 0",
                    arrayOf(filesDir)
                )
                // Cached PDFs are not part of the backup; they are rebuilt on demand.
                db.execSQL("UPDATE documents SET pdfPath = NULL")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            val after = summarize(db)
            result = BackupSummary(after.documents, after.pages, after.missingFiles, skipped)
        } finally {
            db.close()
        }
        File(dbFile.path + "-wal").delete()
        File(dbFile.path + "-shm").delete()
        return result
    }

    /** Replaces the live data with the validated staging copy. */
    private fun swapIn(staging: File, newDb: File) {
        database.close()

        val liveDb = context.getDatabasePath(AppDatabase.DATABASE_NAME)
        deleteWithSidecars(liveDb)
        File(liveDb.path + "-journal").delete()
        liveDb.parentFile?.mkdirs()

        File(context.filesDir, "pdf").deleteRecursively()
        DATA_DIRS.forEach { dir ->
            val live = File(context.filesDir, dir)
            live.deleteRecursively()
            val restored = File(staging, "$FILES_ENTRY_PREFIX$dir")
            if (restored.isDirectory && !restored.renameTo(live)) {
                restored.copyRecursively(live, overwrite = true)
            } else {
                live.mkdirs()
            }
        }
        if (!newDb.renameTo(liveDb)) newDb.copyTo(liveDb, overwrite = true)
    }

    private fun deleteWithSidecars(file: File) {
        file.delete()
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
    }

    /** Returns the number of bytes written so the manifest can record it. */
    private fun addFileToZip(zip: ZipOutputStream, file: File, entryName: String, onBytes: (Long) -> Unit): Long {
        if (!file.exists()) return 0
        zip.putNextEntry(ZipEntry(entryName))
        var size = 0L
        file.inputStream().use { input ->
            val buffer = ByteArray(COPY_BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                zip.write(buffer, 0, n)
                size += n
                onBytes(n.toLong())
            }
        }
        zip.closeEntry()
        return size
    }

    private class CountingInputStream(input: InputStream, private val onRead: (Long) -> Unit) : FilterInputStream(input) {
        private var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) bump(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) bump(it.toLong()) }
        private fun bump(n: Long) { count += n; onRead(count) }
    }
}
