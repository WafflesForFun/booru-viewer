package dev.booru.viewer.data

import dev.booru.viewer.domain.BooruSource
import dev.booru.viewer.domain.TagSuggestion
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Url

interface BooruApi {
    /** The URL is built by the adapter, since each site family has its own shape. */
    @GET
    suspend fun get(@Url url: HttpUrl): ResponseBody
}

fun interface PostFetcher {
    suspend fun page(source: BooruSource, nsfw: Boolean, tags: String, limit: Int, key: Long?): ParsedPage
}

class BooruClient(private val api: BooruApi) : PostFetcher {
    /** Ranked tags starting with [prefix]. Empty if the site cannot answer: suggestions are optional. */
    suspend fun tags(source: BooruSource, nsfw: Boolean, prefix: String): List<TagSuggestion> = try {
        val body = api.get(tagUrl(source, nsfw, prefix))
        withContext(Dispatchers.IO) { rankTags(parseTags(body.use { it.string() }), prefix, nsfw) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    override suspend fun page(source: BooruSource, nsfw: Boolean, tags: String, limit: Int, key: Long?): ParsedPage {
        val body = api.get(pageUrl(source, nsfw, tags, limit, key))
        return withContext(Dispatchers.IO) { parsePage(source, nsfw, body.use { it.string() }) }
    }
}
