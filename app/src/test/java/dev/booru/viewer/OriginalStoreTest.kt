package dev.booru.viewer

import dev.booru.viewer.data.OriginalStore
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class OriginalStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun url(id: Int) = server.url("/$id.png").toString()

    private fun respond(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun store(cache: Long = 1000, file: Long = 1000) =
        OriginalStore(folder.root, OkHttpClient(), { cache }, file) { true }

    @Test fun `second fetch is served from disk`() = runBlocking {
        respond("abc")
        val store = store()
        assertEquals("abc", store.fetch(url(1)).readText())
        assertEquals("abc", store.fetch(url(1)).readText())
        assertEquals(1, server.requestCount)
    }

    @Test fun `failures leave no partial files behind`() = runBlocking {
        respond("nope", code = 500)
        respond("too long for the cap")
        val store = store(file = 5)
        repeat(2) { assertTrue(runCatching { store.fetch(url(1)) }.exceptionOrNull() is IOException) }
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test fun `oldest files are evicted past the cap but never the newest`() = runBlocking {
        respond("123456")
        respond("abcdef")
        val store = store(cache = 8)
        val first = store.fetch(url(1)).also { it.setLastModified(1000) }
        val second = store.fetch(url(2))
        assertFalse(first.exists())
        assertTrue(second.exists())
    }
}
