package app.airhand.android.controller

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import app.airhand.android.core.ClipFiles
import app.airhand.android.core.Native
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A capability for one explicitly offered set of remote clipboard files on one live connection. */
internal class IncomingFileOffer(
    val key: Long,
    val target: FileOfferBinding.Target,
    val entries: List<ClipFiles.Entry>,
)

internal object MobileFileTransfers {
    private const val CHUNK = 256 * 1024

    fun entries(items: JSONArray, prefix: List<String> = emptyList(), immediate: Boolean = true): List<ClipFiles.Entry> {
        val limit = if (prefix.isEmpty()) TransferPaths.MAX_OFFER else TransferPaths.MAX_TREE
        require(items.length() <= limit)
        val seen = HashSet<List<String>>()
        return (0 until items.length()).map { i ->
            val e = ClipFiles.Entry.parse(items.getJSONObject(i))
            val path = TransferPaths.child(prefix, e.path, immediate) ?: error("invalid offered path")
            require(e.kind in listOf("file", "dir", "link") && e.size >= 0 && seen.add(path))
            e.copy(path = path)
        }
    }

    suspend fun list(
        offer: IncomingFileOffer,
        folder: ClipFiles.Entry,
        recursive: Boolean,
        valid: () -> Boolean,
    ): List<ClipFiles.Entry> = withContext(Dispatchers.IO) {
        check(valid() && folder.kind == "dir" && TransferPaths.valid(folder.path) &&
            offer.entries.any { root ->
                root.kind == "dir" && folder.path.size >= root.path.size &&
                    folder.path.take(root.path.size) == root.path
            })
        val result = JSONObject(Native.filesList(offer.key, JSONArray(folder.path).toString(), recursive))
        currentCoroutineContext().ensureActive()
        check(valid())
        entries(result.getJSONArray("entries"), folder.path, immediate = !recursive)
    }

    /** Download only explicitly selected entries. Directory listings are relative to that offered directory.
     * Links are never opened or recreated. Empty folders alone do not count as a successful transfer.
     */
    suspend fun plan(
        offer: IncomingFileOffer,
        selected: List<ClipFiles.Entry>,
        valid: () -> Boolean,
    ): List<ClipFiles.Entry> {
        val files = LinkedHashMap<String, ClipFiles.Entry>()
        for (entry in selected) {
            currentCoroutineContext().ensureActive()
            check(valid())
            val candidates = when (entry.kind) {
                "file" -> listOf(entry)
                "dir" -> list(offer, entry, recursive = true, valid = valid).filter { it.kind == "file" }
                else -> emptyList()
            }
            for (file in candidates) {
                require(TransferPaths.valid(file.path) && file.size >= 0)
                val key = TransferPaths.destinationKey(file.path)
                val previous = files.putIfAbsent(key, file)
                // Overlapping selections may contain the identical file; case-colliding paths are not safe.
                require(previous == null || previous == file)
                require(files.size <= TransferPaths.MAX_OFFER)
            }
        }
        require(files.isNotEmpty())
        // File parents cannot also be files. Otherwise a batch would partially fail with ambiguous paths.
        for (file in files.values) {
            for (count in 1 until file.path.size) {
                require(!files.containsKey(TransferPaths.destinationKey(file.path.take(count))))
            }
        }
        return files.values.toList()
    }

    fun batchName() = "Transfer-${UUID.randomUUID()}"

    /** Each output is staged and published only after the complete authenticated byte stream has arrived.
     * No app on the remote device chooses a local root or an absolute path.
     */
    suspend fun save(
        context: Context,
        offer: IncomingFileOffer,
        entry: ClipFiles.Entry,
        batch: String,
        valid: () -> Boolean,
        progress: (Long) -> Unit,
        complete: (String) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        require(entry.kind == "file" && entry.size >= 0 && TransferPaths.valid(entry.path))
        require(TransferPaths.validPart(batch))
        check(valid() && permitted(offer, entry))
        val dirs = listOf(Environment.DIRECTORY_DOWNLOADS, "Airhand", batch) + entry.path.dropLast(1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val relative = dirs.joinToString("/")
            val pending = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, entry.name)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, pending))
            var committed = false
            try {
                checkNotNull(resolver.openOutputStream(uri, "w")).use { stream ->
                    copy(offer, entry, valid, progress, stream)
                }
                currentCoroutineContext().ensureActive()
                check(valid())
                check(resolver.update(uri, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null) == 1)
                committed = true
                // The platform can uniquify the name. Report the name actually assigned, never guess it.
                val display = runCatching {
                    resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                }.getOrNull() ?: entry.name
                complete("$relative/$display")
            } finally {
                if (!committed) runCatching { resolver.delete(uri, null, null) }
            }
        } else {
            // On legacy Android, retain downloads in the app's existing scoped download area.
            val base = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "Airhand")
            check(base.isDirectory || base.mkdirs())
            val root = base.canonicalFile
            var dir = File(root, batch)
            check(dir.isDirectory || dir.mkdir())
            check(dir.canonicalFile.parentFile == root)
            for (part in entry.path.dropLast(1)) {
                val next = File(dir, part)
                check(next.isDirectory || next.mkdir())
                check(next.canonicalFile.parentFile == dir.canonicalFile)
                dir = next
            }
            val temp = File.createTempFile(".airhand-", ".part", dir)
            try {
                temp.outputStream().use { copy(offer, entry, valid, progress, it) }
                var installed: File? = null
                // Reserve output names atomically: either link or exclusive-create, never overwrite.
                for (attempt in 0 until 100) {
                    currentCoroutineContext().ensureActive()
                    check(valid())
                    val dest = File(dir, TransferPaths.numberedName(entry.name, attempt))
                    if (dest.exists() || dest.canonicalFile.parentFile != dir.canonicalFile) continue
                    var ownsDestination = false
                    var completeFile = false
                    try {
                        val linked = try {
                            android.system.Os.link(temp.absolutePath, dest.absolutePath)
                            ownsDestination = true
                            true
                        } catch (e: android.system.ErrnoException) {
                            if (e.errno == android.system.OsConstants.EEXIST) continue
                            false
                        }
                        if (!linked) {
                            val fd = try {
                                android.system.Os.open(
                                    dest.absolutePath,
                                    android.system.OsConstants.O_WRONLY or android.system.OsConstants.O_CREAT or
                                        android.system.OsConstants.O_EXCL or android.system.OsConstants.O_NOFOLLOW,
                                    0x180,
                                )
                            } catch (e: android.system.ErrnoException) {
                                if (e.errno == android.system.OsConstants.EEXIST) continue
                                throw e
                            }
                            ownsDestination = true
                            java.io.FileOutputStream(fd).use { out -> temp.inputStream().use { it.copyTo(out) } }
                        }
                        currentCoroutineContext().ensureActive()
                        check(valid())
                        completeFile = true
                        installed = dest
                        break
                    } finally {
                        if (ownsDestination && !completeFile) dest.delete()
                    }
                }
                complete(checkNotNull(installed).absolutePath)
            } finally {
                temp.delete()
            }
        }
    }

    private fun permitted(offer: IncomingFileOffer, entry: ClipFiles.Entry): Boolean =
        offer.entries.any { root ->
            (root.kind == "file" && root == entry) ||
                (root.kind == "dir" && entry.path.size > root.path.size &&
                    entry.path.take(root.path.size) == root.path)
        }

    private suspend fun copy(
        offer: IncomingFileOffer,
        entry: ClipFiles.Entry,
        valid: () -> Boolean,
        progress: (Long) -> Unit,
        out: java.io.OutputStream,
    ) {
        check(valid())
        val file = Native.filesOpen(offer.key, JSONArray(entry.path).toString(), entry.size, entry.mtime)
        check(file != 0L)
        try {
            val buf = ByteArray(CHUNK)
            var offset = 0L
            while (offset < entry.size) {
                currentCoroutineContext().ensureActive()
                check(valid())
                val requested = minOf(buf.size.toLong(), entry.size - offset).toInt()
                val n = Native.filesRead(file, offset, buf, requested)
                currentCoroutineContext().ensureActive()
                check(valid() && n in 1..requested)
                out.write(buf, 0, n)
                offset += n
                progress(offset)
            }
            check(offset == entry.size && valid())
            out.flush()
        } finally {
            Native.filesClose(file)
        }
    }
}
