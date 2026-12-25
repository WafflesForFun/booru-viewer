package dev.booru.viewer.data

import dev.booru.viewer.domain.ApiType
import dev.booru.viewer.domain.BooruSource
import dev.booru.viewer.domain.ContentPolicy
import dev.booru.viewer.domain.TagSuggestion
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

private const val SHOWN = 10

/** More than are shown, so that filtering still leaves a full list. */
private const val REQUESTED = 30

fun tagUrl(source: BooruSource, nsfw: Boolean, prefix: String): HttpUrl {
    val base = source.base(nsfw).trimEnd('/')
    // Gelbooru-style sites: these lookups need no key and come sorted by post count.
    if (source.type == ApiType.GELBOORU) {
        return if (base.toHttpUrl().host.removePrefix("www.") == "gelbooru.com") {
            "$base/index.php?page=autocomplete2&type=tag_query".toHttpUrl().newBuilder()
                .addQueryParameter("term", prefix).addQueryParameter("limit", REQUESTED.toString()).build()
        } else {
            "$base/autocomplete.php".toHttpUrl().newBuilder().addQueryParameter("q", prefix).build()
        }
    }
    val url = if (source.type == ApiType.MOEBOORU) {
        "$base/tag.json".toHttpUrl().newBuilder()
            .addQueryParameter("name", "$prefix*")
            .addQueryParameter("order", "count")
    } else {
        "$base/tags.json".toHttpUrl().newBuilder()
            .addQueryParameter("search[name_matches]", "$prefix*")
            .addQueryParameter("search[order]", "count")
    }.addQueryParameter("limit", REQUESTED.toString())
    source.extraParams.split('&').filter { '=' in it }.forEach {
        url.addQueryParameter(it.substringBefore('=').trim(), it.substringAfter('=').trim())
    }
    return url.build()
}

/** Reads every supported shape: `name`/`post_count`, `name`/`count`, or `value` with a "name (count)" label. */
fun parseTags(body: String): List<TagSuggestion> {
    val root = Json.parseToJsonElement(body)
    val items = root as? JsonArray
        ?: (root as? JsonObject)?.let { it["tag"] as? JsonArray ?: it["tags"] as? JsonArray }
        ?: return emptyList()
    return items.filterIsInstance<JsonObject>().mapNotNull { item ->
        fun text(key: String) = (item[key] as? JsonPrimitive)?.contentOrNull
        val name = (text("value") ?: text("name"))?.trim()
        if (name.isNullOrEmpty() || name.any { it.isWhitespace() }) return@mapNotNull null
        val count = text("post_count")?.toLongOrNull() ?: text("count")?.toLongOrNull()
            ?: text("label")?.substringAfterLast('(', "")?.substringBefore(')')?.toLongOrNull()
        TagSuggestion(name, count ?: 0)
    }
}

/** Tags starting with what was typed come first, each group by post count. */
fun rankTags(tags: List<TagSuggestion>, prefix: String, nsfw: Boolean): List<TagSuggestion> =
    tags.filter { it.count > 0 && ContentPolicy.allowsTag(it.name, nsfw) }
        .distinctBy { it.name }
        .sortedWith(
            compareByDescending<TagSuggestion> { it.name.startsWith(prefix, ignoreCase = true) }
                .thenByDescending { it.count },
        )
        .take(SHOWN)
