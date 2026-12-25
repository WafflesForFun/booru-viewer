package dev.booru.viewer.ui

import kotlinx.coroutines.flow.distinctUntilChanged
import coil3.request.Disposable
import coil3.SingletonImageLoader
import androidx.paging.compose.itemContentType
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import android.content.Context
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import dev.booru.viewer.domain.TagSuggestion
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import dev.booru.viewer.data.Settings
import dev.booru.viewer.domain.ContentPolicy
import dev.booru.viewer.domain.Post
import dev.booru.viewer.domain.Quality
import dev.booru.viewer.domain.gridUrl

class TileActions(val open: (Post) -> Unit, val favorite: (Post) -> Unit)

@Composable
fun ColumnScope.BrowseGrid(
    settings: Settings,
    search: String,
    posts: LazyPagingItems<Post>,
    state: LazyStaggeredGridState,
    favoriteKeys: Set<String>,
    onSearch: (String) -> Unit,
    suggest: suspend (String) -> List<TagSuggestion>,
    actions: TileActions,
) {
    val box = rememberSearchController(search, settings.source to settings.nsfwEnabled, suggest)
    var typing by remember { mutableStateOf(false) }
    SearchField(
        box, "Search ${settings.source.name}" + if (settings.nsfwEnabled) " (NSFW on)" else " (SFW)",
        onSearch, onFocus = { typing = it },
    )
    val refresh = posts.loadState.refresh
    Prefetch(posts, state, settings)
    // Right after a switch, the previous source's page is still loaded.
    val stale = posts.itemCount > 0 && posts.peek(0)?.sourceId != settings.source.id
    Box(Modifier.fillMaxSize()) {
        when {
            // Checked first: after a failed load the items on screen belong to the previous site or search.
            refresh is LoadState.Error -> ErrorMessage(refresh.error, posts::retry, Modifier.align(Alignment.Center))
            stale -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            posts.itemCount > 0 -> Grid(state) {
                items(posts.itemCount, key = posts.itemKey { it.key }, contentType = posts.itemContentType { "post" }) { index ->
                    val post = posts[index] ?: return@items
                    PostTile(post, settings, post.key in favoriteKeys, actions)
                }
                val append = posts.loadState.append
                if (append !is LoadState.NotLoading) {
                    item(contentType = "footer", span = StaggeredGridItemSpan.FullLine) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            if (append is LoadState.Error) ErrorMessage(append.error, posts::retry)
                            else CircularProgressIndicator()
                        }
                    }
                }
            }
            refresh is LoadState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            else -> Text("No results", Modifier.align(Alignment.Center))
        }
        if (typing) Suggestions(box, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
fun ColumnScope.FavoritesGrid(settings: Settings, favorites: List<Post>, state: LazyStaggeredGridState, actions: TileActions) {
    var filter by rememberSaveable { mutableStateOf("") }
    val box = rememberSearchController(filter, Unit, lookup = null)
    SearchField(box, "Filter favorites by tag", { filter = it.trim() }, onFocus = {})
    val shown = remember(favorites, filter, settings.nsfwEnabled) {
        val wanted = filter.lowercase().split(' ').filter { it.isNotEmpty() }
        favorites.filter { post ->
            ContentPolicy.allows(post, settings.nsfwEnabled) && wanted.all { it in post.tags.lowercase() }
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (shown.isEmpty()) Text("No favorites to show", Modifier.align(Alignment.Center))
        else Grid(state) {
            items(shown.size, key = { shown[it].key }, contentType = { "post" }) { PostTile(shown[it], settings, true, actions) }
        }
    }
}

@Composable
private fun Grid(state: LazyStaggeredGridState, content: LazyStaggeredGridScope.() -> Unit) {
    HighRefreshWhile(state.isScrollInProgress)
    // Phones keep three columns; tablets and wide split windows get larger tiles, and more of them.
    val windowWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val minTile = if (windowWidth >= 600.dp) 160.dp else 120.dp
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Adaptive(minSize = minTile),
        state = state,
        contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalItemSpacing = 4.dp,
        modifier = Modifier.fillMaxSize(),
        content = content,
    )
}

@Composable
private fun PostTile(post: Post, settings: Settings, favorite: Boolean, actions: TileActions) {
    val ratio = tileRatio(post)
    // Splitting the tag string is too costly to repeat on every recomposition during a fling.
    val allowed = remember(post, settings.nsfwEnabled) { ContentPolicy.allows(post, settings.nsfwEnabled) }
    // A stale page can linger for a moment after NSFW is switched off.
    if (!allowed) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio))
        return
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { actions.open(post) },
    ) {
        val context = LocalContext.current
        val url = post.gridUrl(settings.quality)
        // Coil takes the size from the layout and decodes off the main thread, downsampled to it.
        val request = remember(url) { tileRequest(context, url).build() }
        AsyncImage(request, post.tags, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        val badge = when {
            post.isVideo -> "▶"
            post.isGif -> "GIF"
            else -> null
        }
        if (badge != null) Badge(badge, Modifier.align(Alignment.TopStart))
        Badge(
            if (favorite) "♥" else "♡",
            Modifier.align(Alignment.BottomEnd).clickable { actions.favorite(post) },
        )
    }
}

private fun tileRatio(post: Post) = (post.width.toFloat() / post.height).coerceIn(0.5f, 2f)

private fun tileRequest(context: Context, url: String) =
    ImageRequest.Builder(context).data(url).precision(Precision.INEXACT)

private const val PREFETCH_AHEAD = 12
private const val PREFETCH_IN_FLIGHT = 16

/** Warms the caches for the next screenful. Bounded, and never for originals. */
@Composable
private fun Prefetch(posts: LazyPagingItems<Post>, state: LazyStaggeredGridState, settings: Settings) {
    if (settings.quality == Quality.HIGHEST) return
    val context = LocalContext.current
    LaunchedEffect(posts, state, settings.quality, settings.nsfwEnabled) {
        val loader = SingletonImageLoader.get(context)
        val pending = LinkedHashMap<String, Disposable>()
        try {
            snapshotFlow {
                val visible = state.layoutInfo.visibleItemsInfo
                (visible.maxOfOrNull { it.index } ?: -1) to (visible.firstOrNull()?.size?.width ?: 0)
            }.distinctUntilChanged().collect { (last, width) ->
                if (last < 0 || width == 0) return@collect
                pending.values.removeAll { it.job.isCompleted }
                for (index in last + 1..minOf(last + PREFETCH_AHEAD, posts.itemCount - 1)) {
                    // peek, so that looking ahead does not itself trigger page loads.
                    val post = posts.peek(index) ?: continue
                    val url = post.gridUrl(settings.quality)
                    if (url in pending || !ContentPolicy.allows(post, settings.nsfwEnabled)) continue
                    val height = (width / tileRatio(post)).toInt().coerceAtLeast(1)
                    pending[url] = loader.enqueue(tileRequest(context, url).size(width, height).build())
                }
                while (pending.size > PREFETCH_IN_FLIGHT) pending.remove(pending.keys.first())?.dispose()
            }
        } finally {
            pending.values.forEach { it.dispose() }
        }
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier) {
    Box(modifier.padding(4.dp).size(32.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun ErrorMessage(error: Throwable, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(error.message ?: "Something went wrong", textAlign = TextAlign.Center)
        Button(onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) { Text("Retry") }
    }
}
