package com.airtransfer.app.v3

import java.net.URI

/** Only rewrite an explicit video link. Never infer a video from a title or a screenshot. */
object LinkTools {
    fun video(url: String): Boolean {
        val uri = webLink(url)?.let { URI(it) } ?: return false
        val path = uri.rawPath.orEmpty()
        return when (uri.host.lowercase()) {
            "youtu.be" -> path.matches(Regex("/[a-zA-Z0-9_-]+/?"))
            "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com" ->
                (path == "/watch" && uri.rawQuery.orEmpty().split('&').any { it.startsWith("v=") && it.length > 2 }) ||
                    path.matches(Regex("/(shorts|live)/[a-zA-Z0-9_-]+/?"))
            else -> false
        }
    }

    fun seconds(input: String): Int? {
        if (!input.matches(Regex("[0-9]{1,3}(:[0-9]{2}){1,2}"))) return null
        val fields = input.split(':').map { it.toInt() }
        if (fields.drop(1).any { it >= 60 }) return null
        return fields.fold(0) { value, part -> value * 60 + part }
    }

    fun at(url: String, time: String): String? {
        val clean = webLink(url) ?: return null
        if (!video(clean)) return null
        val seconds = seconds(time) ?: return null
        val uri = URI(clean)
        val keep = uri.rawQuery.orEmpty().split('&').filter {
            it.isNotEmpty() && it.substringBefore('=') !in listOf("t", "start", "time_continue")
        }
        val fragment = uri.rawFragment?.takeUnless { it.startsWith("t=") }?.let { "#$it" }.orEmpty()
        return clean.substringBefore('#').substringBefore('?') + "?" +
            (keep + "t=${seconds}s").joinToString("&") + fragment
    }
}
