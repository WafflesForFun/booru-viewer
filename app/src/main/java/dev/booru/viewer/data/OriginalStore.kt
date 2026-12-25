package dev.booru.viewer.data

import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import java.io.File
import java.io.IOException

/**
 * Size-capped disk cache for the viewer's image files. Files are streamed to disk and never held
 * in memory; the viewer then decodes them tile by tile.
 */
class OriginalStore(
    private val directory: File,
    private val http: Call.Factory,
    private val maxCacheBytes: () -> Long = { 512L * 1024 * 1024 },
    private val maxFileBytes: Long = 200L * 1024 * 1024,
    private val isDecodable: (File) -> Boolean = ::hasImageHeader,
) {
    suspend fun fetch(url: String, onProgress: (Float) -> Unit = {}): File = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val target = File(directory, fileName(url))
        if (target.isFile) {
            target.setLastModified(System.currentTimeMillis())
            return@withContext target
        }
        val part = File.createTempFile("part-", PART_SUFFIX, directory)
        try {
            http.stream(url, { part.outputStream() }, maxFileBytes, onProgress)
            if (!isDecodable(part)) throw IOException("Downloaded file is not a readable image")
            if (!part.renameTo(target) && !target.isFile) throw IOException("Could not save image")
            trim(keep = target)
            target
        } finally {
            part.delete()
        }
    }

    /** Drops a file that failed to decode so the next attempt downloads it again. */
    fun evict(file: File) {
        file.delete()
    }

    private fun fileName(url: String): String {
        val extension = url.substringBefore('?').substringAfterLast('.', "img").take(5)
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return hash.take(16).joinToString("") { "%02x".format(it) } + "." + extension
    }

    /** Deletes the least recently used files until the cache fits, plus leftovers of killed runs. */
    private fun trim(keep: File) {
        val files = directory.listFiles().orEmpty()
        val staleBefore = System.currentTimeMillis() - STALE_PART_MILLIS
        files.filter { it.name.endsWith(PART_SUFFIX) && it.lastModified() < staleBefore }.forEach { it.delete() }

        val complete = files.filterNot { it.name.endsWith(PART_SUFFIX) }.sortedBy { it.lastModified() }
        var size = complete.sumOf { it.length() }
        for (file in complete) {
            if (size <= maxCacheBytes()) break
            if (file == keep) continue
            val length = file.length()
            if (file.delete()) size -= length
        }
    }
}

private const val PART_SUFFIX = ".part"
private const val STALE_PART_MILLIS = 60L * 60 * 1000

private fun hasImageHeader(file: File): Boolean {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    return bounds.outWidth > 0 && bounds.outHeight > 0
}
