package dev.booru.viewer

import androidx.paging.PagingSource
import dev.booru.viewer.data.ParsedPage
import dev.booru.viewer.data.PostFetcher
import dev.booru.viewer.data.PostPagingSource
import dev.booru.viewer.domain.PRESET_SOURCES
import dev.booru.viewer.domain.Post
import dev.booru.viewer.domain.Rating
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PostPagingSourceTest {
    private fun source(id: String, search: String = "", fetcher: PostFetcher) =
        PostPagingSource(fetcher, PRESET_SOURCES.first { it.id == id }, false, search)

    private suspend fun PostPagingSource.page(key: Long?) =
        load(PagingSource.LoadParams.Refresh(key, 40, false))

    private fun PagingSource.LoadResult<Long, Post>.ok() = this as PagingSource.LoadResult.Page<Long, Post>

    @Test fun `filtered posts still advance the cursor`() = runTest {
        val result = source("danbooru") { _, _, _, _, _ ->
            ParsedPage(listOf(9, 7), listOf(post(Rating.EXPLICIT, id = 9)))
        }.page(null).ok()
        assertTrue(result.data.isEmpty())
        assertEquals(7L, result.nextKey)
    }

    @Test fun `repeated posts are dropped and a repeat-only page ends a numbered feed`() = runTest {
        val paging = source("yandere") { _, _, _, _, _ -> ParsedPage(listOf(1), listOf(post(id = 1))) }
        assertEquals(1, paging.page(null).ok().data.size)
        val second = paging.page(2).ok()
        assertTrue(second.data.isEmpty())
        assertNull(second.nextKey)
    }

    @Test fun `refused search makes no request`() = runTest {
        val paging = source("danbooru", "loli") { _, _, _, _, _ -> error("must not be called") }
        assertTrue(paging.page(null).ok().data.isEmpty())
    }

    @Test fun `network failure becomes a load error`() = runTest {
        val paging = source("danbooru") { _, _, _, _, _ -> throw IOException("offline") }
        assertTrue(paging.page(null) is PagingSource.LoadResult.Error)
    }
}
