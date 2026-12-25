package dev.booru.viewer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.booru.viewer.domain.Post

private fun Context.copy(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("booru", text))
    Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
}

private fun size(bytes: Long) = when {
    bytes <= 0 -> "unknown size"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "%.1f MB".format(bytes / 1048576.0)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsSheet(post: Post, onDismiss: () -> Unit, onSearchTag: (String) -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetMaxWidth = MAX_CONTENT_WIDTH) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("Rating: ${post.rating.name.lowercase()}")
            Text("Dimensions: ${post.width} × ${post.height}")
            Text("File: ${post.extension.uppercase()}, ${size(post.fileSize)}")
            for ((label, link) in listOf("Source" to post.sourceUrl, "Post page" to post.pageUrl)) {
                if (link.isNotBlank()) TextButton({ context.copy(link) }) { Text("$label (tap to copy): $link") }
            }
            val grouped = listOf(
                "Artist" to post.artistTags, "Character" to post.characterTags,
                "Copyright" to post.copyrightTags, "Meta" to post.metaTags,
            ).filter { it.second.isNotBlank() }
            val used = grouped.flatMapTo(HashSet()) { it.second.split(' ') }
            val general = post.tags.split(' ').filter { it.isNotBlank() && it !in used }.joinToString(" ")
            Text("Tap a tag to search, long-press to copy.", style = MaterialTheme.typography.labelSmall)
            for ((label, tags) in grouped + listOf((if (grouped.isEmpty()) "Tags" else "General") to general)) {
                TagGroup(label, tags, onSearchTag) { context.copy(it) }
            }
            TextButton({ context.copy(post.tags) }) { Text("Copy all tags") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagGroup(label: String, tags: String, onSearch: (String) -> Unit, onCopy: (String) -> Unit) {
    if (tags.isBlank()) return
    Text(label, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (tag in tags.split(' ').filter { it.isNotBlank() }) {
            Text(
                tag,
                Modifier
                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp))
                    .combinedClickable(onClick = { onSearch(tag) }, onLongClick = { onCopy(tag) })
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}
