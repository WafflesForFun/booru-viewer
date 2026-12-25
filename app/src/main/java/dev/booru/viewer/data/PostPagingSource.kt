package dev.booru.viewer.data

import androidx.paging.PagingSource
import androidx.paging.PagingState
import dev.booru.viewer.domain.ApiType
import dev.booru.viewer.domain.BooruSource
import dev.booru.viewer.domain.ContentPolicy
import dev.booru.viewer.domain.Post
import retrofit2.HttpException
import kotlin.coroutines.cancellation.CancellationException

class PostPagingSource(
    private val fetcher: PostFetcher,
    private val source: BooruSource,
    private val nsfw: Boolean,
    private val search: String,
) : PagingSource<Long, Post>() {

    /** Page-numbered sites repeat posts as new ones arrive, and duplicate grid keys crash. */
    private val seen = HashSet<Long>()
    private var emptyStreak = 0

    override suspend fun load(params: LoadParams<Long>): LoadResult<Long, Post> = try {
        val tags = ContentPolicy.buildQuery(search, nsfw, source.safeTag)
        if (source.isMissingCredentials) {
            LoadResult.Error(IllegalStateException("${source.name} needs an API key and user ID. Add them in Settings."))
        } else if (tags == null) {
            LoadResult.Page(emptyList(), null, null)
        } else {
            val key = params.key
            val page = fetcher.page(source, nsfw, tags, PAGE_SIZE, key)
            val fresh = page.ids.any { it !in seen }
            val posts = page.posts.filter { ContentPolicy.allows(it, nsfw) && it.id !in seen }
            seen.addAll(page.ids)
            emptyStreak = if (posts.isEmpty()) emptyStreak + 1 else 0
            val next = when (source.type) {
                ApiType.DANBOORU, ApiType.E621 -> page.ids.minOrNull()?.takeIf { key == null || it < key }
                ApiType.MOEBOORU -> ((key ?: 1) + 1).takeIf { fresh }
                ApiType.GELBOORU -> ((key ?: 0) + 1).takeIf { fresh }
            }
            // Stop rather than hammer a site whose results are all being filtered out.
            LoadResult.Page(posts, null, next.takeIf { emptyStreak < MAX_EMPTY_PAGES })
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        val hint = if (e.code() == 401 || e.code() == 403) ". This site may need an API key (Settings)." else ""
        LoadResult.Error(IllegalStateException("HTTP ${e.code()}$hint"))
    } catch (e: Exception) {
        LoadResult.Error(e)
    }

    override fun getRefreshKey(state: PagingState<Long, Post>): Long? = null

    companion object {
        const val PAGE_SIZE = 40
        private const val MAX_EMPTY_PAGES = 8
    }
}
