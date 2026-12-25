package dev.booru.viewer

import okhttp3.Dispatcher
import android.app.ActivityManager
import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.booru.viewer.data.BooruApi
import dev.booru.viewer.data.BooruClient
import dev.booru.viewer.data.FavoritesRepository
import dev.booru.viewer.data.MediaSaver
import dev.booru.viewer.data.OriginalStore
import dev.booru.viewer.data.Settings
import dev.booru.viewer.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.io.File
import java.util.concurrent.TimeUnit

/** Also the manual dependency container: one HTTP client shared by API, images, video and saves. */
class BooruApp : Application(), SingletonImageLoader.Factory {
    private val scope = MainScope()

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // Image hosts speak HTTP/2, so more requests per host share one connection.
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 10 })
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val client: BooruClient by lazy {
        // The base URL is unused: every request passes a full @Url.
        val retrofit = Retrofit.Builder().baseUrl("https://safebooru.donmai.us/").client(http).build()
        BooruClient(retrofit.create(BooruApi::class.java))
    }

    val settingsRepository by lazy { SettingsRepository(this) }

    /** Null until DataStore has been read; the UI loads nothing before that. */
    val settings: StateFlow<Settings?> by lazy {
        settingsRepository.settings.stateIn(scope, SharingStarted.Eagerly, null)
    }
    val favorites by lazy { FavoritesRepository(this) }
    val saver by lazy { MediaSaver(this, http, scope) }
    val originals by lazy {
        OriginalStore(File(cacheDir, "originals"), http, { megabytes(settings.value?.originalsCacheMb ?: 512) })
    }

    override fun onCreate() {
        super.onCreate()
        saver // removes files left by a killed save
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val current = settings.value ?: Settings()
        val heap = megabytes(getSystemService(ActivityManager::class.java).memoryClass)
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { http }))
                if (Build.VERSION.SDK_INT >= 28) add(AnimatedImageDecoder.Factory()) else add(GifDecoder.Factory())
            }
            // Bounds how many bitmaps and GIFs can be decoding at once, leaving cores for the UI.
            .decoderCoroutineContext(
                Dispatchers.IO.limitedParallelism((Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)),
            )
            .memoryCache {
                MemoryCache.Builder().maxSizeBytes(minOf(heap / 4, megabytes(current.memoryCacheMb))).build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "thumbnails"))
                    .maxSizeBytes(megabytes(current.diskCacheMb))
                    .build()
            }
            .build()
    }

    private fun megabytes(value: Int) = value * 1024L * 1024

    private companion object {
        val USER_AGENT = "BooruViewer/${BuildConfig.VERSION_NAME} (Android)"
    }
}
