package dev.booru.viewer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import dev.booru.viewer.domain.ContentPolicy
import dev.booru.viewer.domain.Post
import kotlinx.serialization.json.Json

@Composable
fun BooruScreen(viewModel: BooruViewModel = viewModel(factory = BooruViewModel.Factory)) {
    val loaded by viewModel.settings.collectAsStateWithLifecycle()
    val settings = loaded ?: return
    val screenName by viewModel.screen.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val openJson by viewModel.openPost.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val saves by viewModel.saves.collectAsStateWithLifecycle()
    val screen = Screen.valueOf(screenName)
    // Collected here, above the screen switch, so loaded pages and scroll position survive it.
    val posts = viewModel.posts.collectAsLazyPagingItems()
    val browseState = rememberSaveable(
        search, settings.source.id, settings.nsfwEnabled, saver = LazyStaggeredGridState.Saver,
    ) { LazyStaggeredGridState() }
    val favoritesState = rememberSaveable(saver = LazyStaggeredGridState.Saver) { LazyStaggeredGridState() }
    val favoriteKeys = remember(favorites) { favorites.mapTo(HashSet()) { it.key } }

    val open = remember(openJson) { openJson?.let { runCatching { Json.decodeFromString<Post>(it) }.getOrNull() } }
    if (open != null && ContentPolicy.allows(open, settings.nsfwEnabled)) {
        BackHandler(onBack = viewModel::close)
        key(open.key) {
            ViewerScreen(
                post = open,
                quality = settings.quality,
                favorite = open.key in favoriteKeys,
                save = saves[open.key],
                onBack = viewModel::close,
                onFavorite = { viewModel.toggleFavorite(open) },
                onSave = { viewModel.save(open) },
                onCancelSave = { viewModel.cancelSave(open) },
                onSearchTag = viewModel::searchTag,
            )
        }
        return
    }

    if (screen != Screen.BROWSE) BackHandler { viewModel.show(Screen.BROWSE) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                for ((item, icon, label) in listOf(
                    Triple(Screen.BROWSE, "▦", "Browse"),
                    Triple(Screen.FAVORITES, "♥", "Favorites"),
                    Triple(Screen.SETTINGS, "⚙", "Settings"),
                )) {
                    NavigationBarItem(
                        selected = screen == item,
                        onClick = { viewModel.show(item) },
                        icon = { Text(icon) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            // Remembered: a new instance would recompose every tile.
            val actions = remember(viewModel) { TileActions(viewModel::open, viewModel::toggleFavorite) }
            when (screen) {
                Screen.BROWSE -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    BrowseGrid(
                        settings, search, posts, browseState, favoriteKeys, viewModel::search, viewModel::suggest, actions,
                    )
                }
                Screen.FAVORITES -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    FavoritesGrid(settings, favorites, favoritesState, actions)
                }
                Screen.SETTINGS -> SettingsScreen(settings, viewModel::update)
            }
        }
    }
}
