package dev.booru.viewer

import dev.booru.viewer.domain.ContentPolicy
import dev.booru.viewer.domain.Post
import dev.booru.viewer.domain.Rating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

fun post(rating: Rating = Rating.GENERAL, tags: String = "scenery", ext: String = "jpg", id: Long = 1) =
    Post("t", id, rating, 1000, 2000, "p", "s", "o", ext, tags = tags)

class ContentPolicyTest {
    private fun query(input: String, nsfw: Boolean) = ContentPolicy.buildQuery(input, nsfw, "rating:general")

    @Test fun `sfw query cannot be widened`() {
        assertEquals("rating:general", query("  ", false))
        assertEquals("cat dog rating:general", query("Cat or dog -rating:g ~rating:e order:score", false))
    }

    @Test fun `nsfw query keeps the rating the user asks for`() =
        assertEquals("scenery rating:explicit", query("scenery rating:explicit", true))

    @Test fun `refused searches are never sent`() {
        assertNull(query("loli", false))
        assertNull(query("~shota", true))
        assertNull(query("child", true))
        assertEquals("-loli", query("-loli", true))
    }

    @Test fun `only general passes while nsfw is off`() {
        assertTrue(ContentPolicy.allows(post(), false))
        for (r in listOf(Rating.SENSITIVE, Rating.QUESTIONABLE, Rating.EXPLICIT)) {
            assertFalse(ContentPolicy.allows(post(r), false))
            assertTrue(ContentPolicy.allows(post(r), true))
        }
    }

    @Test fun `blocked tags apply in both modes`() {
        for (nsfw in listOf(true, false)) assertFalse(ContentPolicy.allows(post(tags = "a Loli b"), nsfw))
        assertFalse(ContentPolicy.allows(post(Rating.EXPLICIT, "female_child"), true))
        assertFalse(ContentPolicy.allows(post(Rating.QUESTIONABLE, ""), true))
    }
}
