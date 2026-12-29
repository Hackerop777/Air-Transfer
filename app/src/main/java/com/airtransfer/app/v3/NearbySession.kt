package com.airtransfer.app.v3

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.*
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import kotlinx.coroutines.*
import java.io.*
import java.util.UUID

/** All connection and exchange transitions run on main. Stream I/O stays on Dispatchers.IO. */
class NearbySession(private val context: Context, private val scope: CoroutineScope) {
    private val client = Nearby.getConnectionsClient(context)
    private val service = "com.airtransfer.app.private.v3"
    val localName = ParcelWire.label(Build.MODEL)
    val devices = mutableStateMapOf<String, String>()
    var scanning by mutableStateOf(false)
    var peer by mutableStateOf("")
        private set
    var name by mutableStateOf("")
    var digits by mutableStateOf("")
    var connected by mutableStateOf(false)
    var status by mutableStateOf("Choose a device or try a practice catch")
    var exchange by mutableStateOf<Exchange?>(null)
        private set
    var progress by mutableFloatStateOf(0f)
    var incoming by mutableStateOf<List<Item>>(emptyList())
    var receivedKind by mutableStateOf<Kind?>(null)
    var lastReceiptId: java.util.UUID? = null
        private set
    var delivery by mutableIntStateOf(0)
    private var outgoing = emptyList<Item>()
    private var payloadId: Long? = null
    private var pipe: Closeable? = null
    private var worker: Job? = null
    private var timer: Job? = null
    private var lastActivity = 0L
    private var verified = false
    private var generation = 0
    private val dir = File(context.cacheDir, "handoffs").apply { mkdirs() }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            if (scanning && id != peer) devices[id] = ParcelWire.label(info.endpointName)
        }
        override fun onEndpointLost(id: String) { devices.remove(id) }
    }

    private fun lifecycle(epoch: Int) = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            if (epoch != generation || connected || (peer.isNotEmpty() && peer != id) || verified) {
                client.rejectConnection(id)
                return
            }
            peer = id
            name = ParcelWire.label(info.endpointName)
            digits = info.authenticationDigits
            if (digits.isBlank()) return stop("Could not verify device")
            status = "Compare the code on both phones"
            pairingTimeout(epoch)
        }
        override fun onConnectionResult(id: String, result: ConnectionResolution) {
            if (epoch != generation || id != peer) return
            if (!verified || !result.status.isSuccess) return stop("Pairing ended. Try again.")
            timer?.cancel()
            connected = true
            stopScanning()
            status = "Ready with $name"
        }
        override fun onDisconnected(id: String) {
            if (epoch == generation && peer == id) stop("Device disconnected")
        }
    }

    private fun pairingTimeout(epoch: Int) {
        timer?.cancel()
        timer = scope.launch {
            delay(45000)
            if (epoch == generation && !connected) stop("Pairing timed out")
        }
    }

    fun scan() {
        if (scanning || connected) return
        scanning = true
        val epoch = ++generation
        status = "Searching nearby • $localName"
        val failed = { _: Exception ->
            if (epoch == generation && scanning) stop("Check Nearby permissions, Bluetooth and Wi-Fi")
        }
        client.startAdvertising(localName, service, lifecycle(epoch),
            AdvertisingOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build()).addOnFailureListener(failed)
        client.startDiscovery(service, discovery,
            DiscoveryOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build()).addOnFailureListener(failed)
        timer = scope.launch {
            delay(90000)
            if (scanning && peer.isEmpty()) stop("Search ended")
        }
    }

    fun select(id: String) {
        if (peer.isNotEmpty() || !scanning) return
        name = devices[id] ?: return
        peer = id
        val epoch = generation
        pairingTimeout(epoch)
        status = "Connecting to $name"
        client.requestConnection(localName, id, lifecycle(epoch)).addOnFailureListener {
            if (generation == epoch && !connected) stop("Could not connect")
        }
    }

    fun verify() {
        if (digits.isEmpty() || verified) return
        digits = ""
        verified = true
        val epoch = generation
        status = "Waiting for confirmation"
        client.acceptConnection(peer, callbacks(epoch)).addOnFailureListener {
            if (generation == epoch) stop("Pairing failed")
        }
    }

    private fun stopScanning() {
        scanning = false
        client.stopAdvertising()
        client.stopDiscovery()
        devices.clear()
    }

    // Delivery survives disconnect while the activity is stopped. Drain only on visible Home.
    private val receipts = ArrayDeque<Selection>()
    fun takeDelivery(): Selection? = receipts.removeFirstOrNull()

    fun stop(reason: String = "Session ended") {
        generation++
        finish(reason)
        stopScanning()
        if (digits.isNotEmpty()) client.rejectConnection(peer)
        client.stopAllEndpoints()
        verified = false
        peer = ""
        digits = ""
        name = ""
        connected = false
    }

    fun offer(items: List<Item>, kind: Kind) {
        if (!connected || exchange != null || items.isEmpty()) return
        val ref = runCatching {
            BundleRef(UUID.randomUUID(), kind, items.sumOf { it.file.length() }, items.size)
        }.getOrNull() ?: run { status = "Select the item again"; return }
        outgoing = items
        begin(Exchange(peer, ref, Phase.OFFERED), "Holding for $name")
        control(ref.offer())
    }

    private fun begin(next: Exchange, message: String) {
        exchange = next
        status = message
        lastActivity = SystemClock.elapsedRealtime()
        timer?.cancel()
        timer = scope.launch {
            val limit = if (next.phase in listOf(Phase.WAITING, Phase.OFFERED)) 15000 else 60000
            while (exchange == next) {
                delay(1000)
                if (SystemClock.elapsedRealtime() - lastActivity >= limit) this@NearbySession.cancel("Transfer timed out")
            }
        }
    }

    fun catchOffer() {
        val current = exchange ?: return
        if (current.phase != Phase.WAITING) return
        val ref = current.ref
        if (dir.usableSpace < ref.size + 16_777_216) return cancel("Not enough space")
        begin(current.accept(peer, ref.id) ?: return, "Receiving from $name")
        control("A|${ref.id}")
    }

    fun cancel(reason: String = "Cancelled") {
        exchange?.let { control("X|${it.ref.id}") }
        finish(reason)
    }

    private fun finish(message: String, success: Boolean = false) {
        timer?.cancel()
        if (!success) payloadId?.let { client.cancelPayload(it) }
        payloadId = null
        worker?.cancel()
        worker = null
        pipe?.let { scope.launch(NonCancellable + Dispatchers.IO) { runCatching { it.close() } } }
        pipe = null
        exchange = null
        outgoing = emptyList()
        progress = 0f
        status = message
    }

    private fun control(message: String) {
        val current = exchange
        client.sendPayload(peer, Payload.fromBytes(message.toByteArray())).addOnFailureListener {
            if (current != null && current == exchange) finish("Message failed. Try again.")
        }
    }

    private fun handle(id: String, message: String) {
        val current = exchange
        if (current == null) {
            val ref = BundleRef.parse(message) ?: return
            begin(Exchange(id, ref, Phase.WAITING), "$name • ${ref.kind.name.lowercase()} • ${ref.count} item(s)")
            return
        }
        val ref = current.ref
        if (message.startsWith("O|")) {
            BundleRef.parse(message)?.takeIf { it.id != ref.id }?.let { control("X|${it.id}") }
            return
        }
        when (message) {
            "X|${ref.id}" -> finish("Other device cancelled")
            "D|${ref.id}" -> if (current.phase == Phase.SENDING) finish("Delivered to $name", true)
            "A|${ref.id}" -> if (current.phase == Phase.OFFERED) {
                val next = current.accept(id, ref.id) ?: return
                begin(next, "Sending to $name")
                val source = PipedInputStream(262144)
                val sink = PipedOutputStream(source)
                pipe = source
                val payload = Payload.fromStream(source)
                payloadId = payload.id
                val batch = outgoing
                transfer(next) { tick ->
                    sink.use { ParcelWire.write(ref, batch, it, tick) }
                    emptyList()
                }
                client.sendPayload(id, payload).addOnFailureListener {
                    if (exchange == next) cancel("Could not start transfer")
                }
            }
        }
    }

    private fun callbacks(epoch: Int) = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, payload: Payload) {
            if (epoch != generation || !connected || peer != id) return
            if (payload.type == Payload.Type.BYTES) {
                payload.asBytes()?.takeIf { it.size <= 160 }?.let { handle(id, String(it)) }
                return
            }
            val current = exchange
            if (payload.type != Payload.Type.STREAM || current?.phase != Phase.RECEIVING || payloadId != null) {
                client.cancelPayload(payload.id)
                return
            }
            val input = payload.asStream()?.asInputStream() ?: return cancel("Unreadable stream")
            pipe = input
            payloadId = payload.id
            transfer(current) { tick ->
                input.use { ParcelWire.read(current.ref, it, dir, tick) }
            }
        }

        override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) {
            if (epoch != generation || peer != id || update.payloadId != payloadId) return
            if (update.status == PayloadTransferUpdate.Status.FAILURE ||
                update.status == PayloadTransferUpdate.Status.CANCELED) cancel("Transfer interrupted")
        }
    }

    private fun transfer(current: Exchange, block: ((Long) -> Unit) -> List<Item>) {
        worker = scope.launch(Dispatchers.IO) {
            var previous = 0L
            val result = runCatching {
                block { count ->
                    ensureActive()
                    val now = SystemClock.elapsedRealtime()
                    if (now - previous >= 100 || count == current.ref.size) {
                        previous = now
                        scope.launch(Dispatchers.Main.immediate) {
                            if (exchange == current) {
                                lastActivity = now
                                progress = count.toFloat() / current.ref.size
                            }
                        }
                    }
                }
            }
            withContext(NonCancellable + Dispatchers.Main) {
                if (exchange != current) result.getOrNull()?.forEach { it.file.delete() }
                else if (result.isFailure) this@NearbySession.cancel("Transfer failed verification or was interrupted")
                else if (current.phase == Phase.RECEIVING) {
                    incoming = result.getOrThrow()
                    receivedKind = current.ref.kind
                    receipts.addLast(Selection(incoming, current.ref.kind))
                    lastReceiptId = current.ref.id
                    delivery++
                    control("D|${current.ref.id}")
                    finish("Received from $name", true)
                }
            }
        }
    }
}