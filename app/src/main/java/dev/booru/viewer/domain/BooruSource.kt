package dev.booru.viewer.domain

import kotlinx.serialization.Serializable

@Serializable
enum class ApiType { DANBOORU, GELBOORU, MOEBOORU, E621 }

@Serializable
data class BooruSource(
    val id: String,
    val name: String,
    val type: ApiType,
    val baseUrl: String,
    /** Used instead of [baseUrl] when NSFW is on; presets keep a safe-only mirror otherwise. */
    val nsfwBaseUrl: String? = null,
    /** Appended to API requests, e.g. `api_key=..&user_id=..`. */
    val extraParams: String = "",
    /** An adult site: not selectable while NSFW is off. */
    val nsfwOnly: Boolean = false,
    val requiresAuth: Boolean = false,
    /** Where post pages live, when that is not the API host. */
    val webUrl: String? = null,
) {
    fun base(nsfwEnabled: Boolean): String = if (nsfwEnabled) nsfwBaseUrl ?: baseUrl else baseUrl

    /** The tag that restricts results to the safest rating on this kind of site. */
    val safeTag: String
        get() = when (type) {
            ApiType.MOEBOORU -> "rating:safe"
            ApiType.E621 -> "rating:s"
            else -> "rating:general"
        }

    fun param(name: String): String =
        extraParams.split('&').firstOrNull { it.substringBefore('=').trim() == name }
            ?.substringAfter('=', "")?.trim().orEmpty()

    val isMissingCredentials: Boolean
        get() = requiresAuth && (param("api_key").isEmpty() || param("user_id").isEmpty())
}

/** Builds the parameter string; a whole `&api_key=..&user_id=..` pasted into the key box also works. */
fun credentials(apiKey: String, userId: String): String {
    val key = apiKey.trim()
    if ('=' in key) return key.trim('&')
    return listOf("api_key" to key, "user_id" to userId.trim())
        .filter { it.second.isNotEmpty() }
        .joinToString("&") { "${it.first}=${it.second}" }
}

// Ids are stored in settings and favorites: never rename one.
val PRESET_SOURCES = listOf(
    BooruSource("danbooru", "Danbooru", ApiType.DANBOORU, "https://safebooru.donmai.us/", "https://danbooru.donmai.us/"),
    BooruSource("safebooru_org", "Safebooru", ApiType.GELBOORU, "https://safebooru.org/"),
    BooruSource("gelbooru", "Gelbooru", ApiType.GELBOORU, "https://gelbooru.com/", requiresAuth = true),
    BooruSource("konachan", "Konachan", ApiType.MOEBOORU, "https://konachan.net/", "https://konachan.com/"),
    BooruSource("yandere", "Yande.re", ApiType.MOEBOORU, "https://yande.re/"),
    BooruSource("e621", "e621 / e926", ApiType.E621, "https://e926.net/", "https://e621.net/"),
    BooruSource(
        "rule34", "Rule34.xxx", ApiType.GELBOORU, "https://api.rule34.xxx/",
        nsfwOnly = true, requiresAuth = true, webUrl = "https://rule34.xxx/",
    ),
)
