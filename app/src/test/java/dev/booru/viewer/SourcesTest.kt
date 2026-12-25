package dev.booru.viewer

import androidx.paging.PagingSource
import dev.booru.viewer.data.PostPagingSource
import dev.booru.viewer.data.Settings
import dev.booru.viewer.data.pageUrl
import dev.booru.viewer.data.parsePage
import dev.booru.viewer.domain.ContentPolicy
import dev.booru.viewer.domain.PRESET_SOURCES
import dev.booru.viewer.domain.Rating
import dev.booru.viewer.domain.credentials
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcesTest {
    private fun source(id: String) = PRESET_SOURCES.first { it.id == id }

    @Test fun `every preset restricts the sfw query and blocked tags still apply`() {
        for (preset in PRESET_SOURCES) {
            assertEquals("cat ${preset.safeTag}", ContentPolicy.buildQuery("cat rating:e", false, preset.safeTag))
        }
        assertFalse(ContentPolicy.allows(post(Rating.EXPLICIT, "wolf young"), true))
        assertFalse(ContentPolicy.allows(post(tags = "wolf cub"), false))
    }

    @Test fun `adult-only source falls back while nsfw is off and returns after`() {
        val chosen = Settings(sourceId = "rule34")
        assertEquals("danbooru", chosen.source.id)
        assertEquals("rule34", chosen.copy(nsfwEnabled = true).source.id)
    }

    @Test fun `saved credentials reach the preset and the request`() {
        val settings = Settings(sourceId = "gelbooru", sourceParams = mapOf("gelbooru" to credentials("k", "7")))
        assertFalse(settings.source.isMissingCredentials)
        assertEquals("7", pageUrl(settings.source, false, "x", 1, null).queryParameter("user_id"))
        assertEquals("api_key=k&user_id=7", credentials("&api_key=k&user_id=7", ""))
    }

    @Test fun `missing credentials fail without a request`() = runTest {
        val paging = PostPagingSource({ _, _, _, _, _ -> error("must not be called") }, source("gelbooru"), false, "")
        val result = paging.load(PagingSource.LoadParams.Refresh(null, 40, false))
        assertTrue((result as PagingSource.LoadResult.Error).throwable.message!!.contains("API key"))
    }

    @Test fun `e621 shape, hosts, cursor and safe rating`() {
        val e621 = source("e621")
        assertEquals("e926.net", pageUrl(e621, false, "x", 1, null).host)
        assertEquals("e621.net", pageUrl(e621, true, "x", 1, 9).host)
        assertEquals("b9", pageUrl(e621, true, "x", 1, 9).queryParameter("page"))
        val body = """[{"id":5,"rating":"s","tags":["canid","solo"],"sources":["https://a.test"],
          "files":{"meta":{"ext":"webm","size":10},"original":{"width":4,"height":2,"url":"https://c.test/o.webm"},
          "preview":{"jpg":"https://c.test/p.jpg"},"sample":{"jpg":"https://c.test/s.jpg"},
          "video":{"samples":{"720p":{"url":"https://c.test/720.mp4"}}}}},
          {"id":4,"rating":"s","tags":[],"files":{"meta":{"ext":"jpg"},"original":{"url":null}}}]"""
        val page = parsePage(e621, false, body)
        assertEquals(listOf(5L, 4L), page.ids)
        val only = page.posts.single()
        assertEquals(Rating.GENERAL, only.rating)
        assertEquals("canid solo", only.tags)
        assertEquals("https://c.test/720.mp4", only.videoSampleUrl)
    }

    @Test fun `rule34 post pages use the website and its error text is surfaced`() {
        val rule34 = source("rule34")
        val body = """[{"id":3,"rating":"explicit","tags":"x","file_url":"/o.jpg","preview_url":"/p.jpg"}]"""
        assertEquals("https://rule34.xxx/index.php?page=post&s=view&id=3", parsePage(rule34, true, body).posts.single().pageUrl)
        assertThrows(IllegalStateException::class.java) { parsePage(rule34, true, "\"Missing authentication\"") }
    }

    @Test fun `save name ignores the key-holding copy of a preset`() {
        assertEquals("booru_gelbooru_1.jpg", post().copy(sourceId = "custom-gelbooru").saveName)
        assertEquals("booru_custom-123_1.jpg", post().copy(sourceId = "custom-123").saveName)
    }
}
