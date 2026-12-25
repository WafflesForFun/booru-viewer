package dev.booru.viewer

import dev.booru.viewer.data.pageUrl
import dev.booru.viewer.data.parsePage
import dev.booru.viewer.domain.PRESET_SOURCES
import dev.booru.viewer.domain.Quality
import dev.booru.viewer.domain.Rating
import dev.booru.viewer.domain.gridUrl
import dev.booru.viewer.domain.viewerUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptersTest {
    private fun source(id: String) = PRESET_SOURCES.first { it.id == id }
    private val danbooru = source("danbooru")
    private val gelbooru = source("safebooru_org")
    private val moebooru = source("konachan")

    @Test fun `each family gets its own cursor`() {
        assertEquals("b7", pageUrl(danbooru, false, "x", 1, 7).queryParameter("page"))
        assertEquals("1", pageUrl(moebooru, false, "x", 1, null).queryParameter("page"))
        assertEquals("2", pageUrl(gelbooru, false, "x", 1, 2).queryParameter("pid"))
        assertEquals("safebooru.donmai.us", pageUrl(danbooru, false, "x", 1, null).host)
        assertEquals("danbooru.donmai.us", pageUrl(danbooru, true, "x", 1, null).host)
    }

    @Test fun `danbooru variants and ugoira`() {
        val body = """[{"id":5,"rating":"s","file_ext":"zip","image_width":10,"image_height":20,
          "file_url":"https://c.test/a.zip","large_file_url":"https://c.test/a.webm",
          "preview_file_url":"https://c.test/p.jpg","tag_string":"x",
          "media_asset":{"variants":[{"type":"360x360","url":"https://c.test/360.jpg"},
          {"type":"720x720","url":"https://c.test/720.webp"}]}}]"""
        val post = parsePage(danbooru, true, body).posts.single()
        assertEquals(Rating.SENSITIVE, post.rating)
        assertTrue(post.isVideo)
        assertEquals("https://c.test/a.webm", post.originalUrl)
        assertEquals("https://c.test/360.jpg", post.gridUrl(Quality.LOW))
        assertEquals("https://c.test/720.webp", post.gridUrl(Quality.HIGHEST))
    }

    @Test fun `moebooru s means safe and tiers map to the three urls`() {
        val body = """[{"id":1,"rating":"s","width":100,"height":100,"tags":"sky",
          "file_url":"https://c.test/o.png","sample_url":"https://c.test/s.jpg","preview_url":"https://c.test/p.jpg"}]"""
        val post = parsePage(moebooru, false, body).posts.single()
        assertEquals(Rating.GENERAL, post.rating)
        assertEquals(
            listOf("https://c.test/p.jpg", "https://c.test/s.jpg", "https://c.test/o.png"),
            Quality.entries.map(post::viewerUrl),
        )
    }

    @Test fun `gelbooru shapes, relative urls, cleartext and unknown ratings`() {
        val good = """{"id":2,"rating":"general","width":1,"height":1,"tags":"it&#039;s",
          "file_url":"/images/o.jpg","preview_url":"//c.test/p.jpg","sample_url":""}"""
        val plain = """{"id":3,"rating":"general","file_url":"http://c.test/o.jpg","preview_url":"/p.jpg"}"""
        val odd = """{"id":4,"rating":"?","file_url":"/o.jpg","preview_url":"/p.jpg"}"""
        for (body in listOf("[$good,$plain,$odd]", """{"@attributes":{},"post":[$good,$plain,$odd]}""")) {
            val page = parsePage(gelbooru, false, body)
            assertEquals(listOf(2L, 3L, 4L), page.ids)
            assertEquals("https://safebooru.org/images/o.jpg", page.posts.single().originalUrl)
            assertEquals("it's", page.posts.single().tags)
        }
        assertTrue(parsePage(gelbooru, false, "").ids.isEmpty())
        assertTrue(parsePage(gelbooru, false, """{"@attributes":{"count":0}}""").ids.isEmpty())
    }

    @Test fun `huge originals stay out of the grid`() {
        val huge = post().copy(width = 10_000, height = 10_000)
        assertEquals("s", huge.gridUrl(Quality.HIGHEST))
        assertEquals("o", post().gridUrl(Quality.HIGHEST))
        assertNull(post().videoSampleUrl)
    }
}
