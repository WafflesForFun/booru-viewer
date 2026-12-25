package dev.booru.viewer

import dev.booru.viewer.data.parseTags
import dev.booru.viewer.data.rankTags
import dev.booru.viewer.data.tagUrl
import dev.booru.viewer.domain.ContentPolicy
import dev.booru.viewer.domain.PRESET_SOURCES
import dev.booru.viewer.domain.TagSuggestion
import dev.booru.viewer.domain.activeWord
import dev.booru.viewer.domain.insertTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagSuggestionsTest {
    private fun source(id: String) = PRESET_SOURCES.first { it.id == id }

    @Test fun completesOnlyTheWordUnderTheCursor() {
        val word = activeWord("1girl ani", 9)!!
        assertEquals("ani", word.prefix)
        assertEquals("1girl animal_ears " to 18, insertTag("1girl ani", word, "animal_ears"))
    }

    @Test fun keepsOperatorsAndLaterWords() {
        val word = activeWord("-ani sky", 4)!!
        assertEquals("-animated sky" to 10, insertTag("-ani sky", word, "animated"))
    }

    @Test fun nothingToCompleteForShortWordsMetatagsAndSpaces() {
        assertNull(activeWord("a", 1))
        assertNull(activeWord("rating:g", 8))
        assertNull(activeWord("sky*", 4))
        assertNull(activeWord("sky ", 4))
    }

    @Test fun buildsEachSitesLookup() {
        fun url(id: String, nsfw: Boolean = false) = tagUrl(source(id), nsfw, "ani").toString()
        assertTrue(url("danbooru").startsWith("https://safebooru.donmai.us/tags.json?"))
        assertTrue(url("e621").startsWith("https://e926.net/tags.json?"))
        assertTrue(url("e621", true).startsWith("https://e621.net/"))
        assertEquals("https://konachan.net/tag.json?name=ani*&order=count&limit=30", url("konachan"))
        assertEquals("https://safebooru.org/autocomplete.php?q=ani", url("safebooru_org"))
        assertTrue("page=autocomplete2" in url("gelbooru"))
        assertEquals("https://api.rule34.xxx/autocomplete.php?q=ani", url("rule34", true))
    }

    @Test fun readsEveryResponseShape() {
        val expected = listOf(TagSuggestion("animal", 12))
        assertEquals(expected, parseTags("""[{"name":"animal","post_count":12}]"""))
        assertEquals(expected, parseTags("""[{"name":"animal","count":12}]"""))
        assertEquals(expected, parseTags("""[{"label":"animal (12)","value":"animal"}]"""))
        assertEquals(expected, parseTags("""[{"label":"animal","value":"animal","post_count":"12"}]"""))
        assertTrue(parseTags("""{"tags":[]}""").isEmpty())
        assertTrue(parseTags("\"Missing authentication\"").isEmpty())
    }

    @Test fun ranksPrefixMatchesByCount() {
        val tags = listOf(TagSuggestion("fake_animal", 900), TagSuggestion("animated", 5), TagSuggestion("animal", 50))
        assertEquals(listOf("animal", "animated", "fake_animal"), rankTags(tags, "ani", false).map { it.name })
    }

    @Test fun minorSafetyListAppliesInBothModes() {
        for (nsfw in listOf(false, true)) {
            for (tag in listOf("loli", "shotacon", "loli_dragon", "female_child", "young", "toddler")) {
                assertFalse("$tag nsfw=$nsfw", ContentPolicy.allowsTag(tag, nsfw))
            }
            assertTrue(ContentPolicy.allowsTag("lolita_fashion", nsfw))
        }
    }

    @Test fun adultTagsOnlyWithNsfwOn() {
        for (tag in listOf("animal_genitalia", "animal_penis", "anal", "nude", "sex", "cum_on_face")) {
            assertFalse(tag, ContentPolicy.allowsTag(tag, false))
            assertTrue(tag, ContentPolicy.allowsTag(tag, true))
        }
        for (tag in listOf("animal_ears", "cumulus_cloud", "analog_clock", "scenery")) {
            assertTrue(tag, ContentPolicy.allowsTag(tag, false))
        }
    }
}
