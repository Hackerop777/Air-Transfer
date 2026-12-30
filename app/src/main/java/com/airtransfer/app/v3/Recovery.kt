package com.airtransfer.app.v3

import android.content.Context
import java.io.File
import java.util.UUID

internal data class Checkpoint(
    val peer: String, val ref: BundleRef, val item: Item, val receiving: Boolean, val timestamp: Long
) {
    fun valid(keys: Set<String>, now: Long): Boolean {
        if (peer !in keys || now - timestamp !in 0L..86_400_000L) return false
        if (ref.count != 1 || ref.kind !in listOf(Kind.DOCUMENT, Kind.PHOTO, Kind.VIDEO)) return false
        val file = item.file
        if (!file.isFile || !file.name.startsWith(if (receiving) "ax-" else "share-")) return false
        return if (receiving) file.length() in 0..ref.size else file.length() == ref.size
    }
}

// One accepted transfer at a time. Store only local basenames, never remote paths.
internal class Recovery(context: Context, private val dir: File) {
    private val data = context.getSharedPreferences("recovery09", Context.MODE_PRIVATE)
    var ready: String?
        get() = data.getString("ready", null)
        set(key) { data.edit().putString("ready", key).apply() }

    var paused: Boolean
        get() = data.getBoolean("paused", false)
        set(value) { data.edit().putBoolean("paused", value).apply() }

    fun checkpoint(key: String, ref: BundleRef, item: Item, receiving: Boolean) {
        require(item.file.parentFile == dir)
        data.edit().putString("peer", key).putString("ref", ref.offer())
            .putString("file", item.file.name).putString("name", item.name).putString("mime", item.mime)
            .putBoolean("paused", false).putBoolean("rx", receiving).putLong("time", System.currentTimeMillis()).apply()
    }

    fun load(keys: Set<String>): Checkpoint? {
        val base = data.getString("file", null) ?: return null
        if (!Regex("(ax|share)-[a-zA-Z0-9_-]+[.]data").matches(base)) return null
        val ref = BundleRef.parse(data.getString("ref", "") ?: "") ?: return null
        val file = File(dir, base)
        val entry = Checkpoint(data.getString("peer", "") ?: "", ref,
            Item(file, data.getString("name", "") ?: "", data.getString("mime", "") ?: ""),
            data.getBoolean("rx", false), data.getLong("time", 0))
        return entry.takeIf { it.valid(keys, System.currentTimeMillis()) }
    }

    fun clear() {
        data.edit().remove("paused").remove("peer").remove("ref").remove("file").remove("name")
            .remove("mime").remove("rx").remove("time").apply()
    }

    // Acknowledge the transfer and record its preview in one preference update.
    fun receipt(peer: String, id: UUID, result: Selection) {
        val edit = data.edit().putString("received:$peer", id.toString())
        if (result.items.all { it.file.parentFile == dir }) {
            val entries = org.json.JSONArray()
            result.items.forEach {
                entries.put(org.json.JSONArray().put(it.file.name).put(it.name).put(it.mime))
            }
            edit.putString("preview:$id", result.kind.name + "|" + entries.toString())
        }
        edit.apply()
    }

    fun previews(): List<Selection> = data.all.filterKeys { it.startsWith("preview:") }.mapNotNull { (key, raw) ->
        val result = runCatching {
            val fields = (raw as String).split('|', limit = 2)
            val array = org.json.JSONArray(fields[1])
            require(array.length() in 1..20)
            val items = List(array.length()) { i ->
                val row = array.getJSONArray(i)
                val file = File(dir, row.getString(0))
                require(file.parentFile == dir && file.isFile && file.name.startsWith("ax-"))
                Item(file, row.getString(1), row.getString(2))
            }
            Selection(items, Kind.valueOf(fields[0]))
        }.getOrNull()
        if (result == null) data.edit().remove(key).apply()
        result
    }

    fun displayed(result: Selection) {
        data.all.filterKeys { it.startsWith("preview:") }.forEach { (key, raw) ->
            if ((raw as String).contains("\"" + result.items.first().file.name + "\"")) data.edit().remove(key).apply()
        }
    }

    fun last(peer: String) = data.getString("received:$peer", null)?.let { UUID.fromString(it) }
    fun forget(peer: String) { data.edit().remove("received:$peer").apply() }
}
