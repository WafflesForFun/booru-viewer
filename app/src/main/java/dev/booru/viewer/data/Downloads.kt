package dev.booru.viewer.data

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Request
import java.io.IOException
import java.io.OutputStream

/** Streams [url] into the output with a size limit. Cancelling the coroutine aborts the call. */
suspend fun Call.Factory.stream(
    url: String,
    output: () -> OutputStream,
    maxBytes: Long,
    onProgress: (Float) -> Unit,
) = coroutineScope {
    val call = newCall(Request.Builder().url(url).build())
    // Blocking reads ignore coroutine cancellation; cancelling the call unblocks them.
    val canceller = launch { try { awaitCancellation() } finally { call.cancel() } }
    try {
        call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val length = response.body.contentLength()
            if (length > maxBytes) throw IOException("File is too large to download")
            response.body.byteStream().use { input ->
                output().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    var reported = 0
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) throw IOException("File is too large to download")
                        out.write(buffer, 0, read)
                        val percent = if (length > 0) (total * 100 / length).toInt() else 0
                        if (percent != reported) {
                            reported = percent
                            onProgress(percent / 100f)
                        }
                    }
                }
            }
        }
    } catch (e: IOException) {
        currentCoroutineContext().ensureActive()
        throw e
    } finally {
        canceller.cancel()
    }
}
