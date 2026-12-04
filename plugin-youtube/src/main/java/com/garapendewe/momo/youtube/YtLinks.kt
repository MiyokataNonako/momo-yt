package com.garapendewe.momo.youtube

import java.net.URI
import java.net.URLDecoder

/** Reads a shared link just far enough to know what to ask the engine for. */
object YtLinks {

    enum class Kind { VIDEO, PLAYLIST, OTHER }

    private val HOSTS = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")
    private val ID = Regex("[A-Za-z0-9_-]{6,}")

    private fun parts(link: String): Triple<String, String, Map<String, String>>? {
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (HOSTS.none { host == it || host.endsWith(".$it") }) return null
        val query = uri.rawQuery.orEmpty().split("&").mapNotNull {
            val (k, v) = it.split("=", limit = 2).let { p -> if (p.size == 2) p[0] to p[1] else return@mapNotNull null }
            k to runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
        }.toMap()
        return Triple(host, uri.path.orEmpty(), query)
    }

    /** A link that names a list is a playlist, even when it also points at one video in it. */
    fun kind(link: String): Kind {
        val (_, _, query) = parts(link) ?: return Kind.OTHER
        return when {
            !query["list"].isNullOrBlank() -> Kind.PLAYLIST
            videoId(link) != null -> Kind.VIDEO
            else -> Kind.OTHER
        }
    }

    /** The video a link points at, if it points at one. */
    fun videoId(link: String): String? {
        val (host, path, query) = parts(link) ?: return null
        val segments = path.trim('/').split("/").filter { it.isNotEmpty() }
        val id = when {
            host == "youtu.be" || host.endsWith(".youtu.be") -> segments.firstOrNull()
            segments.firstOrNull() == "watch" -> query["v"]
            segments.firstOrNull() in setOf("shorts", "live", "embed", "v") -> segments.getOrNull(1)
            else -> null
        }
        return id?.takeIf { ID.matches(it) }
    }

    /** The address of the list a playlist link names. */
    fun playlistUrl(link: String): String? =
        parts(link)?.third?.get("list")?.takeIf { it.isNotBlank() }?.let { "https://www.youtube.com/playlist?list=$it" }

    fun videoUrl(id: String): String = "https://www.youtube.com/watch?v=$id"
}
