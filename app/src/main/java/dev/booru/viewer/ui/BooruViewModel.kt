package dev.booru.viewer.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dev.booru.viewer.BooruApp
import dev.booru.viewer.data.PostPagingSource
import dev.booru.viewer.data.Settings
import dev.booru.viewer.domain.ContentPolicy
import dev.booru.viewer.domain.Post
import dev.booru.viewer.domain.TagSuggestion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

enum class Screen { BROWSE, FAVORITES, SETTINGS }

@OptIn(ExperimentalCoroutinesApi::class)
class BooruViewModel(private val app: BooruApp, private val state: SavedStateHandle) : ViewModel() {

    val settings: StateFlow<Settings?> = app.settings
    val saves = app.saver.states
    val screen: StateFlow<String> = state.getStateFlow(KEY_SCREEN, Screen.BROWSE.name)
    val search: StateFlow<String> = state.getStateFlow(KEY_SEARCH, "")

    /** Saved as JSON so the open post survives process death. */
    val openPost: StateFlow<String?> = state.getStateFlow<String?>(KEY_OPEN, null)

    val favorites: StateFlow<List<Post>> =
        app.favorites.posts.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val posts: Flow<PagingData<Post>> = combine(settings.filterNotNull(), search) { settings, search ->
        Triple(settings.source, settings.nsfwEnabled, search)
    }
        .distinctUntilChanged()
        .flatMapLatest { (source, nsfw, search) ->
            Pager(
                config = PagingConfig(
                    pageSize = PostPagingSource.PAGE_SIZE,
                    initialLoadSize = PostPagingSource.PAGE_SIZE,
                    prefetchDistance = PostPagingSource.PAGE_SIZE / 2,
                    enablePlaceholders = false,
                ),
                pagingSourceFactory = { PostPagingSource(app.client, source, nsfw, search) },
            ).flow
        }
        .cachedIn(viewModelScope)

    fun show(screen: Screen) {
        state[KEY_SCREEN] = screen.name
    }

    fun search(text: String) {
        state[KEY_SEARCH] = text.trim()
    }

    suspend fun suggest(prefix: String): List<TagSuggestion> {
        val current = settings.value ?: return emptyList()
        return app.client.tags(current.source, current.nsfwEnabled, prefix)
    }

    /** Tag tap: go back to the feed with that search. */
    fun searchTag(tag: String) {
        search(tag)
        close()
        show(Screen.BROWSE)
    }

    fun open(post: Post) {
        if (ContentPolicy.allows(post, settings.value?.nsfwEnabled == true)) {
            state[KEY_OPEN] = Json.encodeToString(post)
        }
    }

    fun close() {
        state[KEY_OPEN] = null
    }

    fun toggleFavorite(post: Post) {
        val favorite = favorites.value.none { it.key == post.key }
        viewModelScope.launch { app.favorites.set(post, favorite) }
    }

    fun save(post: Post) = app.saver.save(post)

    fun cancelSave(post: Post) = app.saver.cancel(post)

    fun update(change: (Settings) -> Settings) {
        viewModelScope.launch { app.settingsRepository.update(change) }
    }

    companion object {
        private const val KEY_SCREEN = "screen"
        private const val KEY_SEARCH = "search"
        private const val KEY_OPEN = "open"

        val Factory = viewModelFactory {
            initializer { BooruViewModel(this[APPLICATION_KEY] as BooruApp, createSavedStateHandle()) }
        }
    }
}
