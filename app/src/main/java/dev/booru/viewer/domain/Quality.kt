package dev.booru.viewer.domain

enum class Quality { LOW, MEDIUM, HIGHEST }

/** Above these, a grid tile uses the sample: decoding a huge file for a thumbnail risks OOM. */
private const val GRID_MAX_PIXELS = 25_000_000L
private const val GRID_MAX_BYTES = 20L * 1024 * 1024

fun Post.gridUrl(quality: Quality): String = when (quality) {
    Quality.LOW -> previewUrl
    Quality.MEDIUM -> sampleUrl
    // Videos and GIFs stay still in the grid.
    Quality.HIGHEST ->
        if (!isTileable || width.toLong() * height > GRID_MAX_PIXELS || fileSize > GRID_MAX_BYTES) sampleUrl
        else originalUrl
}

/** The image the viewer loads, or the stream it plays for videos. */
fun Post.viewerUrl(quality: Quality): String = when {
    isVideo -> if (quality == Quality.HIGHEST) originalUrl else videoSampleUrl ?: originalUrl
    quality == Quality.LOW -> previewUrl
    // A sample of a GIF is a still frame on most sites.
    quality == Quality.MEDIUM && !isGif -> sampleUrl
    else -> originalUrl
}
