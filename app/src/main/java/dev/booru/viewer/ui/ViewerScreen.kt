package dev.booru.viewer.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.davemorrissey.labs.subscaleview.ImageSource
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import dev.booru.viewer.BooruApp
import dev.booru.viewer.data.SaveState
import dev.booru.viewer.domain.Post
import dev.booru.viewer.domain.Quality
import dev.booru.viewer.domain.viewerUrl
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

private val Scrim = Color.Black.copy(alpha = 0.65f)

@Composable
fun ViewerScreen(
    post: Post,
    quality: Quality,
    favorite: Boolean,
    save: SaveState?,
    onBack: () -> Unit,
    onFavorite: () -> Unit,
    onSave: () -> Unit,
    onCancelSave: () -> Unit,
    onSearchTag: (String) -> Unit,
) {
    var original by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    val active = if (original) Quality.HIGHEST else quality
    val url = post.viewerUrl(active)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (post.isVideo) VideoPlayer(url) else ImageContent(post, url)

        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            TextButton(onBack, Modifier.align(Alignment.TopStart).padding(4.dp).background(Scrim)) { Text("Back") }
            Column(Modifier.align(Alignment.TopEnd).padding(4.dp).background(Scrim), horizontalAlignment = Alignment.End) {
                Row(horizontalArrangement = Arrangement.End) {
                    TextButton(onFavorite) { Text(if (favorite) "♥ Favorited" else "♡ Favorite") }
                    if (save is SaveState.Running) TextButton(onCancelSave) { Text("Cancel") }
                    else TextButton(onSave) { Text("Save") }
                    TextButton({ details = true }) { Text("Info") }
                }
                if (url != post.originalUrl) TextButton({ original = true }) { Text("Load original") }
                val status = when (save) {
                    is SaveState.Running -> "Saving ${(save.progress * 100).toInt()}%"
                    is SaveState.Done -> "Saved to ${save.location}"
                    is SaveState.Failed -> "Save failed: ${save.message}"
                    SaveState.AlreadySaved -> "Already saved"
                    null -> null
                }
                if (status != null) Text(status, Modifier.padding(8.dp), color = Color.White)
            }
        }
    }
    if (details) DetailsSheet(post, onDismiss = { details = false }, onSearchTag = onSearchTag)
}

/** GIF and AVIF go through Coil; everything else is downloaded and zoomed tile by tile. */
@Composable
private fun ImageContent(post: Post, url: String) {
    val originals = (LocalContext.current.applicationContext as BooruApp).originals
    // The preview URL is a still JPEG or WebP even when the post is a GIF.
    val tiled = post.isTileable || url == post.previewUrl
    var attempt by remember(url) { mutableIntStateOf(0) }
    var file by remember(url) { mutableStateOf<File?>(null) }
    var progress by remember(url) { mutableFloatStateOf(0f) }
    var ready by remember(url) { mutableStateOf(false) }
    var error by remember(url) { mutableStateOf<Throwable?>(null) }
    var undecodable by remember(url) { mutableStateOf(false) }

    // Leaving the screen cancels this effect, which cancels the download.
    LaunchedEffect(url, attempt) {
        if (!tiled) return@LaunchedEffect
        error = null
        progress = 0f
        try {
            file = originals.fetch(url) { progress = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (!ready) {
            // Placeholder first; Coil downsamples to the view size, so this is safe at any resolution.
            AsyncImage(
                model = if (tiled && !undecodable) post.sampleUrl else url,
                contentDescription = post.tags,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                onError = { if (!tiled || undecodable) error = it.result.throwable },
            )
        }
        val shown = file
        if (shown != null && !undecodable) {
            TiledImage(shown, onReady = { ready = true }, onError = {
                // The tile decoder rejects some files that the ordinary decoder can read.
                originals.evict(shown)
                ready = false
                undecodable = true
            })
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            val failure = error
            when {
                failure != null -> ErrorMessage(
                    failure, onRetry = { undecodable = false; file = null; attempt++ },
                    modifier = Modifier.align(Alignment.BottomCenter).background(Scrim),
                )
                tiled && !ready && !undecodable ->
                    LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().align(Alignment.BottomCenter))
            }
        }
    }
}

/** Decodes only the visible tiles; [SubsamplingScaleImageView.recycle] frees them on release. */
@Composable
private fun TiledImage(file: File, onReady: () -> Unit, onError: (Exception) -> Unit) {
    androidx.compose.runtime.key(file) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                SubsamplingScaleImageView(context).apply {
                    orientation = SubsamplingScaleImageView.ORIENTATION_USE_EXIF
                    setMinimumDpi(80) // allows zooming well past 1:1 on dense screens
                    setMinimumTileDpi(240) // caps tile resolution, and with it memory
                    setOnImageEventListener(object : SubsamplingScaleImageView.DefaultOnImageEventListener() {
                        override fun onImageLoaded() = onReady()
                        override fun onImageLoadError(e: Exception) = onError(e)
                        override fun onPreviewLoadError(e: Exception) = onError(e)
                        // A single failed tile leaves the lower-resolution layer visible; keep going.
                        override fun onTileLoadError(e: Exception) = Unit
                    })
                    setImage(ImageSource.uri(Uri.fromFile(file)))
                }
            },
            onRelease = { view ->
                view.setOnImageEventListener(null)
                view.recycle()
            },
        )
    }
}
