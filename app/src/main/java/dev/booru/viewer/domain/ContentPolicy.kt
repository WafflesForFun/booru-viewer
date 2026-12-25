package dev.booru.viewer.domain

/**
 * What may be requested and shown. [NEVER] is not a setting: it applies with NSFW on or off,
 * to every source including custom ones, and to stored favorites.
 */
object ContentPolicy {
    private val NEVER = setOf("loli", "lolicon", "shota", "shotacon", "toddlercon", "child_porn", "child_pornography", "cub")

    /** Additionally refused on anything not rated general. */
    private val NEVER_UNLESS_GENERAL = setOf(
        "child", "children", "female_child", "male_child", "toddler", "baby", "aged_down", "underage",
        "kindergartener", "kindergarten_uniform", "elementary_school_student", "middle_school_student",
        "randoseru",
        // Spellings used on e621 and Gelbooru-style sites.
        "young", "young_(lore)", "young_anthro", "young_feral", "young_human", "young_female", "young_male",
        "young_girl", "young_boy", "little_girl", "little_boy", "underage_(lore)", "teen", "teenager",
        "adolescent", "preteen", "infant", "juvenile",
    )

    // Also refused as any part of a longer tag name in suggestions.
    private val NEVER_PARTS = setOf("loli", "lolicon", "shota", "shotacon", "toddlercon")

    // Tag lookups report no rating, so adult tags are recognised by name. This cannot be exhaustive.
    private val ADULT_PARTS = setOf(
        "sex", "sexual", "nude", "nudity", "naked", "nipple", "nipples", "areola", "areolae", "teats",
        "pussy", "vagina", "vaginal", "vulva", "anus", "anal", "cock", "testicles", "balls", "sheath",
        "knot", "knotting", "erection", "cum", "semen", "orgasm", "orgy", "threesome", "bondage", "bdsm",
        "dildo", "vibrator", "condom", "futanari", "hentai", "rape", "incest", "bestiality", "explicit",
        "nsfw", "anilingus", "rimming", "creampie", "bukkake", "ahegao", "gangbang", "urine", "peeing",
        "scat", "handjob", "footjob", "blowjob", "buttjob", "paizuri", "frottage", "topless", "bottomless",
        "crotchless", "uncensored", "censored", "censoring",
    )
    private val ADULT_STEMS = listOf("genital", "penis", "penetrat", "masturbat", "ejaculat", "porn", "fellatio", "cunnilingus")

    /**
     * Whether a tag may be offered as a suggestion. The minor-safety list applies in both modes;
     * with NSFW off, adult tags are left out as well.
     */
    fun allowsTag(tag: String, nsfwEnabled: Boolean): Boolean {
        val name = tag.lowercase()
        val parts = name.split('_', '-', '(', ')', '/').filter { it.isNotEmpty() }
        if (name in NEVER || name in NEVER_UNLESS_GENERAL || parts.any { it in NEVER_PARTS }) return false
        if (nsfwEnabled) return true
        return parts.none { it in ADULT_PARTS } && ADULT_STEMS.none { it in name }
    }

    fun allows(post: Post, nsfwEnabled: Boolean): Boolean {
        if (!nsfwEnabled && post.rating != Rating.GENERAL) return false
        val tags = post.tags.lowercase().split(' ').filter { it.isNotEmpty() }
        if (tags.any { it in NEVER }) return false
        if (post.rating != Rating.GENERAL) {
            // Untagged adult posts cannot be screened, so they are not shown.
            if (tags.isEmpty() || tags.any { it in NEVER_UNLESS_GENERAL }) return false
        }
        return true
    }

    /**
     * Returns the tag string to send, or null when the search itself asks for refused content.
     * `order:`/`sort:` are dropped because they break cursor paging.
     */
    fun buildQuery(input: String, nsfwEnabled: Boolean, safeTag: String): String? {
        val tokens = input.lowercase().split(Regex("\\s+")).filterNot { token ->
            val bare = token.trimStart('-', '~', '(', '{')
            token.isEmpty() || bare.startsWith("order:") || bare.startsWith("sort:") ||
                (!nsfwEnabled && (token in setOf("or", "(", ")", "{", "}") || bare.startsWith("rating:")))
        }
        val refused = tokens.filterNot { it.startsWith("-") }.map { it.trimStart('~', '{') }
            .any { it in NEVER || (nsfwEnabled && it in NEVER_UNLESS_GENERAL) }
        if (refused) return null
        return (if (nsfwEnabled) tokens else tokens + safeTag).joinToString(" ")
    }
}
