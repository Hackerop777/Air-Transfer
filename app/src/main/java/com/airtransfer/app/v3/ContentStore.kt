package com.airtransfer.app.v3

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.*
import java.io.File
import java.net.URI
import kotlinx.coroutines.*

fun webLink(text: String): String? = runCatching {
    val url = text.trim()
    val parsed = URI(url)
    require(parsed.scheme == "https" && parsed.host != null && parsed.userInfo == null)
    url
}.getOrNull()

data class Selection(val items: List<Item>, val kind: Kind) {
    val title get() = if (items.size > 1) "${items.size} files" else items.first().name
}

class ContentStore(private val app: Application) : AndroidViewModel(app) {
    val nearby = (app as com.airtransfer.app.AirTransferApp).nearby
    var selection by mutableStateOf<Selection?>(null)
    var preparing by mutableStateOf(false)
    val shelf = mutableStateListOf<Selection>()
    val history = mutableStateListOf<Selection>()
    private val folder = File(app.filesDir, "handoffs").apply { mkdirs() }

    init {
        val kept = nearby.protectedPath
        viewModelScope.launch(Dispatchers.IO) {
            listOf(folder, File(app.cacheDir, "handoffs")).forEach { storage -> storage.listFiles()?.filter { it != kept && it.lastModified() < System.currentTimeMillis() - 86400000 }
                ?.forEach { it.delete() } }
        }
    }

    fun load(uris: List<Uri>, text: String? = null) {
        if (nearby.exchange != null || preparing) return
        preparing = true
        selection = null
        viewModelScope.launch {
            try {
                selection = withContext(Dispatchers.IO) {
                    if (uris.isEmpty()) {
                        require(!text.isNullOrBlank() && text.toByteArray().size <= 65536)
                        val link = webLink(text)
                        val file = File.createTempFile("share-", ".txt", folder)
                        file.writeText(link ?: text)
                        Selection(listOf(Item(file, link?.let { URI(it).host } ?: "Shared text", "text/plain")),
                            if (link == null) Kind.TEXT else Kind.LINK)
                    } else {
                        require(uris.size <= 20)
                        var available = minOf(ParcelWire.MAX, folder.usableSpace - 16777216)
                        val staged = mutableListOf<Item>()
                        try {
                            for (uri in uris) {
                                require(uri.scheme == "content" && uri.authority != app.packageName + ".fileprovider")
                                val resolver = app.contentResolver
                                val mime = resolver.getType(uri)?.lowercase() ?: "application/octet-stream"
                                val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                    ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "File"
                                val file = File.createTempFile("share-", ".data", folder)
                                staged += Item(file, ParcelWire.label(name), mime)
                                resolver.openInputStream(uri)!!.use { input ->
                                    file.outputStream().use { out ->
                                        val buf = ByteArray(262144)
                                        while (true) {
                                            ensureActive()
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            available -= n
                                            require(available >= 0)
                                            out.write(buf, 0, n)
                                        }
                                    }
                                }
                                require(file.length() > 0)
                            }
                            Selection(staged, if (staged.size > 1) Kind.BATCH else ParcelWire.kind(staged.first().mime))
                        } catch (e: Throwable) {
                            staged.forEach { it.file.delete() }
                            throw e
                        }
                    }
                }
                nearby.status = "Ready to grab"
            } catch (e: Exception) {
                nearby.status = "Could not prepare. Check access, size and free space."
            } finally {
                preparing = false
            }
        }
    }

    @Suppress("DEPRECATION")
    fun share(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND -> load(listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)),
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            Intent.ACTION_SEND_MULTIPLE -> load(intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty())
        }
    }
}
