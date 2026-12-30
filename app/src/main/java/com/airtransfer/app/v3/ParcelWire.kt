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

    // Nearby pulls directly from the staged files. Only one file is open, even in a batch.
    // Frame headers and SHA-256 trailers remain compatible with the existing receiver.
    fun source(ref: BundleRef, items: List<Item>, offsetBytes: Long = 0, progress: (Long) -> Unit): InputStream {
        require(items.size == ref.count && offsetBytes in 0..ref.size && (offsetBytes == 0L || ref.count == 1))
        return object : InputStream() {
            private var index = 0
            private var total = 0L
            private var remaining = 0L
            private var file: InputStream? = null
            private var frame = ByteArrayInputStream(ByteArray(0))
            private val one = ByteArray(1)
            private val digest = MessageDigest.getInstance("SHA-256")
            @Volatile private var closed = false

            override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255

            @Synchronized
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (closed) throw IOException("Transfer closed")
                if (length == 0) return 0
                while (true) {
                    if (frame.available() > 0) return frame.read(buffer, offset, length)
                    val input = file
                    if (input != null) {
                        if (remaining == 0L) {
                            input.close()
                            file = null
                            frame = ByteArrayInputStream(digest.digest())
                            continue
                        }
                        val n = input.read(buffer, offset, minOf(remaining, length.toLong()).toInt())
                        if (n <= 0) throw EOFException("Staged file truncated")
                        digest.update(buffer, offset, n)
                        total += n
                        remaining -= n
                        progress(total)
                        return n
                    }
                    if (index == items.size) return -1
                    val item = items[index]
                    remaining = item.file.length()
                    if (remaining !in 1..(ref.size - total) ||
                        (index == items.lastIndex && remaining != ref.size - total)) {
                        throw IOException("Staged size changed")
                    }
                    val header = ByteArrayOutputStream()
                    DataOutputStream(header).use {
                        if (index == 0) it.writeUTF(ref.id.toString())
                        it.writeUTF(label(item.name))
                        it.writeUTF(item.mime)
                        it.writeLong(remaining)
                    }
                    frame = ByteArrayInputStream(header.toByteArray())
                    file = item.file.inputStream().buffered(262144)
                    if (offsetBytes > 0) {
                        hashPrefix(file!!, offsetBytes, digest) {
                            if (closed) throw IOException("Transfer closed")
                            progress(offsetBytes)
                        }
                        remaining -= offsetBytes
                        total += offsetBytes
                        progress(total)
                    }
                    index++
                }
            }

            override fun close() {
                closed = true
                synchronized(this) { file?.close(); file = null }
            }
        }
    }

    fun write(ref: BundleRef, items: List<Item>, sink: OutputStream, progress: (Long) -> Unit) {
        source(ref, items, progress = progress).use { it.copyTo(sink, 65536) }
        sink.flush()
    }

    fun read(ref: BundleRef, source: InputStream, dir: File, partial: File? = null, progress: (Long) -> Unit): List<Item> {
        val buffer = ByteArray(131072)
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
                require(partial == null || ref.count == 1)
                val file = partial ?: File.createTempFile("ax-", ".data", dir)
                items += Item(file, name, mime)
                val prefix = file.length()
                require(prefix in 0..size)
                val digest = MessageDigest.getInstance("SHA-256")
                if (prefix > 0) file.inputStream().use { hashPrefix(it, prefix, digest) { progress(prefix) } }
                val hash = FileOutputStream(file, true).buffered(262144).use { out ->
                    copyExact(input, out, size - prefix, buffer, digest) { progress(total + prefix + it) }
                }
                val expected = ByteArray(32)
                input.readFully(expected)
                require(MessageDigest.isEqual(expected, hash))
                total += size
            }
            require(total == ref.size)
            return items
        } catch (error: Throwable) {
            items.filter { it.file != partial }.forEach { it.file.delete() }
            throw error
        }
    }

    private fun hashPrefix(input: InputStream, count: Long, digest: MessageDigest, heartbeat: () -> Unit) {
        val buf = ByteArray(262144)
        var left = count
        while (left > 0) {
            val n = input.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
            if (n <= 0) throw EOFException()
            digest.update(buf, 0, n)
            left -= n
            heartbeat()
        }
    }

    private fun copyExact(source: InputStream, sink: OutputStream, size: Long, buf: ByteArray, digest: MessageDigest, progress: (Long) -> Unit): ByteArray {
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
