package com.airtransfer.app.v3

import java.net.URI
import java.util.Locale

/** Keep routing separate from arbitrary shared text. Only reconstruct canonical YouTube watch URLs. */
object Moment {
    private val idPattern = Regex("[a-zA-Z0-9_-]{11}")
    private val units = Regex("(?:(\\d{1,3})h)?(?:(\\d{1,3})m)?(?:(\\d{1,7})s)?")
    private val timeKeys = setOf("t", "start", "time_continue")

    fun id(url: String): String? {
        val uri = URI(webLink(url) ?: return null)
        if (uri.port != -1 || uri.rawAuthority != uri.host) return null
        val path = uri.rawPath.removeSuffix("/")
        val vs = uri.rawQuery.orEmpty().split('&').filter { it.startsWith("v=") }
        val value = when (uri.host.lowercase()) {
            "youtu.be" -> path.removePrefix("/").takeIf { vs.isEmpty() }
            "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com" -> when {
                path == "/watch" -> vs.singleOrNull()?.drop(2)
                (path.startsWith("/shorts/") || path.startsWith("/live/")) && vs.isEmpty() -> path.substringAfterLast('/')
                    .takeIf { path.count { c -> c == '/' } == 2 }
                else -> null
            }
            else -> null
        }
        return value?.takeIf { idPattern.matches(it) }
    }

    fun fromText(text: String): String? = text.split(Regex("\\s+"))
        .filter { it.startsWith("https://") }.singleOrNull()?.trimEnd('.', ',', ')', ']')
        ?.takeIf { id(it) != null }

    fun start(url: String): Int? {
        if (id(url) == null) return null
        val uri = URI(url.trim())
        val field = (uri.rawQuery.orEmpty().split('&') + uri.rawFragment.orEmpty())
            .filter { it.substringBefore('=') in timeKeys && '=' in it }.singleOrNull()
            ?.substringAfter('=')?.takeIf { it.isNotEmpty() } ?: return null
        val match = units.matchEntire(field)
        val seconds = if (match != null) {
            val (h, m, s) = match.destructured
            (h.toIntOrNull() ?: 0) * 3600 + (m.toIntOrNull() ?: 0) * 60 + (s.toIntOrNull() ?: 0)
        } else field.takeIf { it.matches(Regex("[0-9]{1,7}")) }?.toIntOrNull()
        return seconds?.takeIf { it in 0..3599999 }
    }

    fun format(seconds: Int): String = if (seconds < 3600)
        String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)

    fun watch(id: String, seconds: Int): String {
        require(idPattern.matches(id) && seconds in 0..3599999)
        return "https://www.youtube.com/watch?v=$id&t=${seconds}s"
    }

    fun destination(url: String): String? {
        return watch(id(url) ?: return null, start(url) ?: return null)
    }

    fun position(positionMs: Long, updatedMs: Long, nowMs: Long, speed: Float, playing: Boolean, durationMs: Long): Int? {
        if (positionMs < 0 || durationMs <= 0 || positionMs >= durationMs) return null
        if (playing && (updatedMs <= 0 || updatedMs > nowMs || !speed.isFinite() || speed !in .1f..16f)) return null
        val current = positionMs + if (playing) (nowMs - updatedMs) * speed.toDouble() else 0.0
        if (current >= durationMs || current >= 3600000000.0) return null
        return (current / 1000).toInt()
    }
}