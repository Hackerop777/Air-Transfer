package com.airtransfer.app.v3

import java.io.*
import java.security.MessageDigest
import java.util.UUID

enum class Kind { LINK, TEXT, PHOTO, VIDEO, DOCUMENT, BATCH }
data class Item(val file: File, val name: String, val mime: String)
data class BundleRef(val id: UUID, val kind: Kind, val size: Long, val count: Int) {
    init {
        require(size in 1..ParcelWire.MAX && count in 1..20)
        require((kind == Kind.BATCH) == (count > 1))
        if (kind == Kind.LINK || kind == Kind.TEXT) require(size <= 65536)
    }
    fun offer() = "O|$id|$kind|$size|$count"

    companion object {
        fun parse(message: String): BundleRef? = runCatching {
            val fields = message.split('|')
            require(fields.size == 5 && fields.first() == "O")
            BundleRef(UUID.fromString(fields[1]), Kind.valueOf(fields[2]), fields[3].toLong(), fields[4].toInt())
        }.getOrNull()
    }
}

enum class Phase { OFFERED, WAITING, SENDING, RECEIVING }

data class Exchange(val peer: String, val ref: BundleRef, val phase: Phase) {
    fun accept(from: String, id: UUID): Exchange? {
        if (from != peer || ref.id != id) return null
        return when (phase) {
            Phase.OFFERED -> copy(phase = Phase.SENDING)
            Phase.WAITING -> copy(phase = Phase.RECEIVING)
            else -> null
        }
    }
}

// One ordered stream per accepted offer. Remote names are display labels only.
object ParcelWire {
    const val MAX = 8L * 1024 * 1024 * 1024
    private val mimePattern = Regex("[a-z0-9.+_-]{1,50}/[a-z0-9.+_-]{1,90}")
    fun label(raw: String) = raw.filter { it.isLetterOrDigit() || it in " ._()-" }
        .trim().take(100).ifBlank { "Item" }

    fun kind(mime: String) = when {
        mime.startsWith("image/") -> Kind.PHOTO
        mime.startsWith("video/") -> Kind.VIDEO
        else -> Kind.DOCUMENT
    }

    fun write(ref: BundleRef, items: List<Item>, sink: OutputStream, progress: (Long) -> Unit) {
        require(items.size == ref.count && items.sumOf { it.file.length() } == ref.size)
        val out = DataOutputStream(sink.buffered(65536))
        out.writeUTF(ref.id.toString())
        var total = 0L
        items.forEach { item ->
            out.writeUTF(label(item.name))
            out.writeUTF(item.mime)
            val size = item.file.length()
            out.writeLong(size)
            val hash = item.file.inputStream().use { source ->
                copyExact(source, out, size) { progress(total + it) }
            }
            out.write(hash)
            total += size
        }
        out.flush()
    }

    fun read(ref: BundleRef, source: InputStream, dir: File, progress: (Long) -> Unit): List<Item> {
        val input = DataInputStream(source.buffered(65536))
        require(input.readUTF() == ref.id.toString())
        var total = 0L
        val items = mutableListOf<Item>()
        try {
            repeat(ref.count) {
                val name = label(input.readUTF())
                val mime = input.readUTF()
                require(mimePattern.matches(mime))
                when (ref.kind) {
                    Kind.TEXT, Kind.LINK -> require(mime == "text/plain")
                    Kind.BATCH -> Unit
                    else -> require(kind(mime) == ref.kind)
                }
                val size = input.readLong()
                require(size in 1..(ref.size - total))
                val file = File.createTempFile("ax-", ".data", dir)
                items += Item(file, name, mime)
                val hash = file.outputStream().use { out ->
                    copyExact(input, out, size) { progress(total + it) }
                }
                val expected = ByteArray(32)
                input.readFully(expected)
                require(MessageDigest.isEqual(expected, hash))
                total += size
            }
            require(total == ref.size)
            return items
        } catch (error: Throwable) {
            items.forEach { it.file.delete() }
            throw error
        }
    }

    private fun copyExact(source: InputStream, sink: OutputStream, size: Long, progress: (Long) -> Unit): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65536)
        var written = 0L
        while (written < size) {
            val n = source.read(buf, 0, minOf(size - written, buf.size.toLong()).toInt())
            if (n <= 0) throw EOFException()
            sink.write(buf, 0, n)
            digest.update(buf, 0, n)
            written += n
            progress(written)
        }
        return digest.digest()
    }
}
