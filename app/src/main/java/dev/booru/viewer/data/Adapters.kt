package dev.booru.viewer.data

import dev.booru.viewer.domain.ApiType
import dev.booru.viewer.domain.BooruSource
import dev.booru.viewer.domain.Post
import dev.booru.viewer.domain.Rating
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/** [ids] covers every raw entry, so the paging cursor advances past unusable posts. */
data class ParsedPage(val ids: List<Long>, val posts: List<Post>)

private val SUPPORTED = setOf("jpg", "jpeg", "png", "webp", "avif", "gif", "mp4", "webm", "mkv")
private val VIDEO = setOf("mp4", "webm", "mkv")

fun pageUrl(source: BooruSource, nsfw: Boolean, tags: String, limit: Int, key: Long?): HttpUrl {
    val base = source.base(nsfw).trimEnd('/')
    val url = when (source.type) {
        ApiType.DANBOORU, ApiType.E621 -> "$base/posts.json".toHttpUrl().newBuilder()
            .apply { if (key != null) addQueryParameter("page", "b$key") }
        ApiType.MOEBOORU -> "$base/post.json".toHttpUrl().newBuilder()
            .addQueryParameter("page", (key ?: 1).toString())
        ApiType.GELBOORU -> "$base/index.php?page=dapi&s=post&q=index&json=1".toHttpUrl().newBuilder()
            .addQueryParameter("pid", (key ?: 0).toString())
    }.addQueryParameter("tags", tags).addQueryParameter("limit", limit.toString())
    source.extraParams.split('&').filter { '=' in it }.forEach {
        url.addQueryParameter(it.substringBefore('=').trim(), it.substringAfter('=').trim())
    }
    return url.build()
}

fun parsePage(source: BooruSource, nsfw: Boolean, body: String): ParsedPage {
    // Gelbooru answers an empty body when nothing matches.
    if (body.isBlank()) return ParsedPage(emptyList(), emptyList())
    val root: JsonElement = Json.parseToJsonElement(body)
    // Some sites report errors, such as a missing API key, as a bare JSON string.
    if (root is JsonPrimitive) throw IllegalStateException(root.content.take(200))
    val items = when {
        root is JsonArray -> root
        source.type == ApiType.E621 && root is JsonObject && root["posts"] is JsonArray -> root["posts"] as JsonArray
        // gelbooru.com wraps the list; with no results the field is absent.
        source.type == ApiType.GELBOORU && root is JsonObject && ("post" in root || "@attributes" in root) ->
            root["post"] as? JsonArray ?: JsonArray(emptyList())
        else -> throw IllegalStateException("This site did not return a post list")
    }.filterIsInstance<JsonObject>()
    val base = source.base(nsfw).toHttpUrl()
    return ParsedPage(
        ids = items.mapNotNull { it.text("id")?.toLongOrNull() },
        posts = items.mapNotNull {
            runCatching { if (source.type == ApiType.E621) it.toE621Post(source, base) else it.toPost(source, base) }
                .getOrNull()
        },
    )
}

private fun JsonObject.text(name: String): String? =
    (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

/** Resolves relative links and refuses anything that is not HTTPS. */
private fun JsonObject.url(base: HttpUrl, name: String): String? =
    text(name)?.let { base.resolve(it) }?.takeIf { it.isHttps }?.toString()

private fun rating(type: ApiType, value: String?): Rating? = when (value?.lowercase()) {
    "g", "general" -> Rating.GENERAL
    // "s" means safe on Moebooru and e621 but sensitive on Danbooru.
    "s" -> if (type == ApiType.MOEBOORU || type == ApiType.E621) Rating.GENERAL else Rating.SENSITIVE
    "safe" -> Rating.GENERAL
    "sensitive" -> Rating.SENSITIVE
    "q", "questionable" -> Rating.QUESTIONABLE
    "e", "explicit" -> Rating.EXPLICIT
    else -> null
}

private fun String.unescapeHtml() =
    replace("&#039;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

private fun String.extensionOfUrl() = substringBefore('?').substringAfterLast('.', "").lowercase()

private fun JsonObject.toPost(source: BooruSource, base: HttpUrl): Post? {
    val id = text("id")?.toLongOrNull() ?: return null
    val rating = rating(source.type, text("rating")) ?: return null
    var original = url(base, "file_url") ?: return null
    val danbooru = source.type == ApiType.DANBOORU
    var extension = text("file_ext")?.lowercase() ?: original.extensionOfUrl()

    val variants = ((this["media_asset"] as? JsonObject)?.get("variants") as? JsonArray)
        ?.filterIsInstance<JsonObject>().orEmpty()
    fun variant(type: String) = variants.firstOrNull { it.text("type") == type }?.url(base, "url")

    val large = url(base, "large_file_url")
    // Ugoira originals are zip archives; the site's webm rendition is the playable file.
    if (extension == "zip" && large != null && large.extensionOfUrl() in VIDEO) {
        original = large
        extension = large.extensionOfUrl()
    }
    if (extension !in SUPPORTED) return null

    fun still(url: String?) = url?.takeIf { it.extensionOfUrl() !in VIDEO && it.extensionOfUrl() != "zip" }
    val preview = still(variant("360x360"))
        ?: still(url(base, if (danbooru) "preview_file_url" else "preview_url")) ?: return null
    val sample = still(variant("720x720"))
        ?: still(url(base, "sample_file_url")) ?: still(url(base, "sample_url")) ?: still(large) ?: preview
    val videoSample = listOfNotNull(large, url(base, "sample_url"))
        .firstOrNull { extension in VIDEO && it != original && it.extensionOfUrl() in VIDEO }

    val pagePath = when (source.type) {
        ApiType.DANBOORU, ApiType.E621 -> "posts/$id"
        ApiType.MOEBOORU -> "post/show/$id"
        ApiType.GELBOORU -> "index.php?page=post&s=view&id=$id"
    }
    fun tags(name: String) = text(name)?.unescapeHtml()?.trim().orEmpty()
    return Post(
        sourceId = source.id,
        id = id,
        rating = rating,
        width = (text(if (danbooru) "image_width" else "width")?.toIntOrNull() ?: 1).coerceAtLeast(1),
        height = (text(if (danbooru) "image_height" else "height")?.toIntOrNull() ?: 1).coerceAtLeast(1),
        previewUrl = preview,
        sampleUrl = sample,
        originalUrl = original,
        extension = extension,
        videoSampleUrl = videoSample,
        tags = tags(if (danbooru) "tag_string" else "tags"),
        artistTags = tags("tag_string_artist"),
        characterTags = tags("tag_string_character"),
        copyrightTags = tags("tag_string_copyright"),
        metaTags = tags("tag_string_meta"),
        fileSize = text("file_size")?.toLongOrNull() ?: 0,
        sourceUrl = text("source").orEmpty(),
        pageUrl = (source.webUrl?.toHttpUrl() ?: base).resolve(pagePath)?.toString().orEmpty(),
    )
}

private fun JsonObject.child(name: String): JsonObject? = this[name] as? JsonObject

private fun JsonElement?.strings(): List<String> =
    (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()

private fun JsonObject.toE621Post(source: BooruSource, base: HttpUrl): Post? {
    val id = text("id")?.toLongOrNull() ?: return null
    val rating = rating(source.type, text("rating")) ?: return null
    val files = child("files") ?: return null
    val meta = files.child("meta") ?: return null
    val full = files.child("original") ?: return null
    // The URL is null for posts the site withholds from anonymous users.
    val original = full.url(base, "url") ?: return null
    val extension = meta.text("ext")?.lowercase()?.takeIf { it in SUPPORTED } ?: return null
    val preview = files.child("preview")?.url(base, "jpg") ?: return null
    val sample = files.child("sample")?.url(base, "jpg") ?: preview
    val renditions = files.child("video")?.child("samples")
    val videoSample = listOf("720p", "480p").firstNotNullOfOrNull { renditions?.child(it)?.url(base, "url") }
    return Post(
        sourceId = source.id,
        id = id,
        rating = rating,
        width = (full.text("width")?.toIntOrNull() ?: 1).coerceAtLeast(1),
        height = (full.text("height")?.toIntOrNull() ?: 1).coerceAtLeast(1),
        previewUrl = preview,
        sampleUrl = sample,
        originalUrl = original,
        extension = extension,
        videoSampleUrl = videoSample,
        tags = this["tags"].strings().joinToString(" "),
        fileSize = meta.text("size")?.toLongOrNull() ?: 0,
        sourceUrl = this["sources"].strings().firstOrNull().orEmpty(),
        pageUrl = base.resolve("posts/$id")?.toString().orEmpty(),
    )
}
