package dev.booru.viewer.domain

import kotlinx.serialization.Serializable

// Constants stay top-level: @Serializable puts the public serializer() in the companion,
// and a private companion there crashes on device with IllegalAccessError.
private val TILEABLE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv")

@Serializable
enum class Rating { GENERAL, SENSITIVE, QUESTIONABLE, EXPLICIT }

@Serializable
data class Post(
    val sourceId: String,
    val id: Long,
    val rating: Rating,
    val width: Int,
    val height: Int,
    /** Still image, about 360px or smaller. */
    val previewUrl: String,
    /** Still image, about 720px or larger. */
    val sampleUrl: String,
    val originalUrl: String,
    val extension: String,
    /** A smaller playable rendition, when the site has one. */
    val videoSampleUrl: String? = null,
    val tags: String = "",
    val artistTags: String = "",
    val characterTags: String = "",
    val copyrightTags: String = "",
    val metaTags: String = "",
    val fileSize: Long = 0,
    val sourceUrl: String = "",
    val pageUrl: String = "",
) {
    val key: String get() = "$sourceId:$id"
    val isVideo: Boolean get() = extension in VIDEO_EXTENSIONS
    val isGif: Boolean get() = extension == "gif"

    /** File name in shared storage, also used to detect an earlier save. */
    val saveName: String
        get() {
            // A preset copied to hold an API key is still the same site.
            val site = sourceId.removePrefix("custom-").takeIf { id -> PRESET_SOURCES.any { it.id == id } } ?: sourceId
            return "booru_${site}_$id.$extension"
        }

    /** Formats BitmapRegionDecoder can read, so they can be zoomed tile by tile. */
    val isTileable: Boolean get() = extension in TILEABLE_EXTENSIONS
}
