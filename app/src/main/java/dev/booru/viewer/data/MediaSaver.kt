package dev.booru.viewer.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import dev.booru.viewer.domain.Post
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

sealed interface SaveState {
    data class Running(val progress: Float) : SaveState
    data class Done(val location: String) : SaveState
    data class Failed(val message: String) : SaveState
    data object AlreadySaved : SaveState
}

/**
 * Saves originals to shared storage. Runs in an app-wide scope so leaving the viewer does not
 * stop a save. An unfinished file is removed on cancel or failure, or at next start if the
 * process was killed.
 */
class MediaSaver(private val context: Context, private val http: Call.Factory, private val scope: CoroutineScope) {
    private val resolver = context.contentResolver
    private val pending = context.getSharedPreferences("pending_saves", Context.MODE_PRIVATE)
    private val jobs = HashMap<String, Job>()
    private val _states = MutableStateFlow<Map<String, SaveState>>(emptyMap())
    val states = _states.asStateFlow()

    init {
        // Off the main thread: this runs at app start and reading preferences blocks. Each entry
        // is removed on its own, so a save starting meanwhile keeps its record.
        val startedAt = System.currentTimeMillis()
        scope.launch(Dispatchers.IO) {
            pending.all.filterValues { it !is Long || it < startedAt }.keys.forEach {
                runCatching { resolver.delete(Uri.parse(it), null, null) }
                pending.edit().remove(it).apply()
            }
        }
    }

    /** Call from the main thread. */
    fun save(post: Post) {
        val key = post.key
        if (jobs[key]?.isActive == true) return
        set(key, SaveState.Running(0f))
        jobs[key] = scope.launch(Dispatchers.IO) {
            try {
                val location = write(post, post.saveName) { set(key, SaveState.Running(it)) }
                set(key, location?.let(SaveState::Done) ?: SaveState.AlreadySaved)
            } catch (e: CancellationException) {
                _states.update { it - key }
                throw e
            } catch (e: Exception) {
                set(key, SaveState.Failed(e.message ?: "Save failed"))
            }
        }
    }

    fun cancel(post: Post) {
        jobs[post.key]?.cancel()
    }

    private fun set(key: String, state: SaveState) = _states.update { it + (key to state) }

    /** Returns null, leaving no new file, when the post was saved before. */
    private suspend fun write(post: Post, name: String, onProgress: (Float) -> Unit): String? {
        val folder = if (post.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // No storage permission needed for the app's own external directory.
            val directory = context.getExternalFilesDir(folder) ?: throw IOException("Storage unavailable")
            if (File(directory, name).exists()) return null
            val part = File(directory, "$name.part")
            try {
                http.stream(post.originalUrl, { part.outputStream() }, MAX_BYTES, onProgress)
                val target = File(directory, name)
                if (!part.renameTo(target)) throw IOException("Could not save file")
                return target.path
            } finally {
                part.delete()
            }
        }
        val collection = if (post.isVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relativePath = "$folder/BooruViewer/"
        // The query sees only files this install owns, so also look at the path itself.
        val onDisk = File(Environment.getExternalStoragePublicDirectory(folder), "BooruViewer/$name")
        if (onDisk.exists() || isListed(collection, relativePath, name)) return null
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(post.extension)
            put(MediaStore.MediaColumns.MIME_TYPE, mime ?: if (post.isVideo) "video/*" else "image/*")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/BooruViewer")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Could not create file")
        pending.edit().putLong(uri.toString(), System.currentTimeMillis()).commit()
        var complete = false
        try {
            http.stream(post.originalUrl, { resolver.openOutputStream(uri) ?: throw IOException("Cannot write") },
                MAX_BYTES, onProgress)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            // MediaStore renames on a clash with a file we could not see, e.g. from before a reinstall.
            if (displayName(uri) != name) return null
            complete = true
            return "$relativePath$name"
        } finally {
            if (!complete) resolver.delete(uri, null, null)
            pending.edit().remove(uri.toString()).apply()
        }
    }

    private fun isListed(collection: Uri, relativePath: String, name: String): Boolean =
        resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
            arrayOf(name, relativePath),
            null,
        )?.use { it.count > 0 } ?: false

    private fun displayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    private companion object {
        const val MAX_BYTES = 1024L * 1024 * 1024
    }
}
