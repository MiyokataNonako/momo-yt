package com.garapendewe.momo.youtube

/**
 * What plays when a video ends and the list has nothing after it: the first video the site relates to it that has
 * not been played this session. The site readily suggests the video you just came from, so without the check two
 * videos would alternate for ever.
 */
object NextUp {
    fun pick(related: List<YtEngine.Entry>, played: List<String>): YtEngine.Entry? {
        val seen = played.mapNotNull { YtLinks.videoId(it) }.toSet()
        return related.firstOrNull { entry -> YtLinks.videoId(entry.url)?.let { it !in seen } == true }
    }
}
