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
    private val service = "com.airtransfer.app.private.v3.9"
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
    private var worker by mutableStateOf<Job?>(null)
    private var timer: Job? = null
    var lastTransfer by mutableStateOf<TransferStats?>(null)
        private set
    var live by mutableStateOf<TransferStats?>(null)
        private set
    private var started = 0L
    private var lastActivity = 0L
    private var verified = false
    private var generation = 0
    private val dir = File(context.filesDir, "handoffs").apply { mkdirs() }

    private val preferences = context.getSharedPreferences("peer-settings09", Context.MODE_PRIVATE)
    private val trust = context.getSharedPreferences("known-peers-v1", Context.MODE_PRIVATE)
    val saved = mutableStateMapOf<String, String>().apply {
        trust.all.forEach { (id, value) -> if (value is String) put(id, value) }
    }
    var remoteKey by mutableStateOf("")
        private set
    var reconnecting by mutableStateOf(false)
        private set
    private var expected: String? = null
    private var localKey = ""
    private var channel = ByteArray(0)
    private var incomingConnection = false
    private var pendingOffer: BundleRef? = null
    private var proofSent = false
    private var proofReceived: String? = null
    private var validating = false
    private var transportReady = false
    private var retry: Job? = null

    val busy get() = connected || scanning || reconnecting || peer.isNotEmpty()
    private var partial: File? = null
    private var interrupted by mutableStateOf<BundleRef?>(null)
    private var staged = emptyList<Item>()
    private var previousWorker: Job? = null
    private var priorReceipt: UUID? = null
    private var offset = 0L
    private var failures = 0
    private var pendingFailure: Job? = null
    private val recovery = Recovery(context, dir)
    private val recovered = recovery.load(saved.keys)
    var readyKey by mutableStateOf(recovery.ready?.takeIf { it in saved })
        private set
    var paused by mutableStateOf(false)
        private set
    var route by mutableStateOf("Nearby")
        private set
    private var wifi: WifiPipe? = null
    private var negotiating: Job? = null
    private var directFailed = false
    private var resumePeer: String? = null
    val recoverable get() = interrupted != null && exchange == null
    val canContinue get() = connected && recoverable
    val canPause get() = canRestore && (exchange?.phase == Phase.SENDING || worker != null)
    val protectedPath get() = partial ?: outgoing.firstOrNull()?.file ?: staged.firstOrNull()?.file
    val pausedId get() = if (paused) interrupted?.id.toString() else ""
    private var quietUntil = 0L

    init {
        if (recovered == null) recovery.clear()
        else if (recovery.last(recovered.peer) == recovered.ref.id && recovered.receiving) recovery.clear()
        else {
            paused = recovery.paused
            interrupted = recovered.ref
            resumePeer = recovered.peer
            if (recovered.receiving) partial = recovered.item.file else staged = listOf(recovered.item)
            status = "Interrupted transfer • Waiting for ${saved[recovered.peer]}"
        }
    }

    fun setReady(key: String?) {
        if (key != null && key !in saved) return
        if (key != null && busy && key != remoteKey && key != expected) return
        readyKey = key
        recovery.ready = key
        if (key == null && !connected && busy) end()
    }

    fun autoStart() {
        val target = resumePeer ?: readyKey ?: return
        if (!busy && target in saved && SystemClock.elapsedRealtime() >= quietUntil) reconnect(target)
    }

    private fun persist(current: Exchange) {
        if (!canRestore) return
        val receiving = current.phase == Phase.RECEIVING
        val item = if (receiving) Item(partial ?: return, "", "") else outgoing.single()
        if (item.file.parentFile != dir) return
        recovery.checkpoint(remoteKey, current.ref, item, receiving)
        resumePeer = remoteKey
    }

    private fun continueOffer() {
        val ref = interrupted ?: return
        if (remoteKey != resumePeer || !connected || exchange != null || staged.isEmpty()) return
        paused = false
        recovery.paused = false
        outgoing = staged
        begin(Exchange(peer, ref, Phase.OFFERED), "Restoring transfer")
        control(ref.offer())
    }

    fun resumeTransfer() {
        if (!canContinue) return
        if (staged.isNotEmpty()) continueOffer()
        else control("R|${interrupted!!.id}")
    }

    fun pauseTransfer(notify: Boolean = true) {
        val current = exchange ?: return
        if (!canRestore || notify && !canPause) return
        if (notify) control("P|${current.ref.id}")
        previousWorker = worker
        interrupted = current.ref
        staged = outgoing
        paused = true
        recovery.paused = true
        finish("Paused • Resume when ready")
    }

    fun discard() {
        val ref = interrupted ?: return
        if (connected) control("X|${ref.id}")
        clearCheckpoint()
        status = "Transfer discarded"
    }

    private fun closeWifi() {
        negotiating?.cancel()
        negotiating = null
        wifi?.let { scope.launch(Dispatchers.IO) { it.close() } }
        wifi = null
    }

    private fun acceptStream(current: Exchange) {
        val start = offset
        val ref = current.ref
        if (!directEnabled || !canRestore || ref.size - start < 524288 || directFailed) {
            control("A|${ref.id}|$start")
            return
        }
        val path = WifiPipe(context)
        wifi = path
        negotiating = scope.launch {
            val offer = withContext(Dispatchers.IO) { runCatching { path.listen() }.onFailure { failure ->
                    if (failure !is java.net.SocketException) android.util.Log.d("AirRoute", "listen • " + failure.javaClass.simpleName)
                }.getOrNull() }
            if (exchange !== current || wifi !== path) return@launch
            if (offer != null) {
                control("L|${ref.id}|$start|${offer.second}|${offer.first}")
                val input = withContext(Dispatchers.IO) { runCatching { path.accept(offer.first) }.onFailure { failure ->
                    if (failure !is java.net.SocketException) android.util.Log.d("AirRoute", "accept • " + failure.javaClass.simpleName)
                }.getOrNull() }
                if (exchange !== current || wifi !== path) return@launch
                if (input != null) {
                    route = "Wi-Fi TLS"
                    val checkpoint = partial
                    transfer(current) { tick -> input.use { ParcelWire.read(ref, it, dir, checkpoint, tick) } }
                    return@launch
                }
            }
            closeWifi()
            control("A|${ref.id}|$start")
        }
    }

    private fun sendDirect(current: Exchange, offer: LanOffer, skip: Long, certificate: String) {
        val pin = remoteKey
        if (!directEnabled || pin !in saved || wifi != null) { control("F|${current.ref.id}"); return }
        val path = WifiPipe(context)
        wifi = path
        negotiating = scope.launch {
            val output = withContext(Dispatchers.IO) { runCatching { path.connect(offer, certificate) }.onFailure { failure ->
                    if (failure !is java.net.SocketException) android.util.Log.d("AirRoute", "connect • " + failure.javaClass.simpleName)
                }.getOrNull() }
            if (exchange !== current || wifi !== path) return@launch
            if (output == null) {
                closeWifi()
                control("F|${current.ref.id}")
                return@launch
            }
            val next = current.accept(peer, current.ref.id) ?: return@launch
            offset = skip
            begin(next, "Sending over Wi-Fi")
            route = "Wi-Fi TLS"
            val items = outgoing
            val tick = reporter(next)
            worker = scope.launch(Dispatchers.IO) {
                val result = runCatching {
                    ParcelWire.source(next.ref, items, skip) { ensureActive(); tick(it) }.use {
                        it.copyTo(output, 262144)
                        output.flush()
                    }
                }
                if (result.isFailure) withContext(Dispatchers.Main) {
                    if (exchange === next) transportFailure(next)
                }
            }
        }
    }

    private fun keepAlive() {
        runCatching { context.startForegroundService(android.content.Intent(context, LinkService::class.java)) }
            .onFailure { status = "Open AirXfer to keep the connection active" }
    }

    var directEnabled by mutableStateOf(true)
    var prioritizeSpeed by mutableStateOf(false)
    private val connectionType get() = if (prioritizeSpeed) ConnectionType.DISRUPTIVE else ConnectionType.BALANCED
    private var ending = false
    fun end() {
        readyKey = null
        recovery.ready = null
        quietUntil = SystemClock.elapsedRealtime() + 5000
        if (!connected) return stop()
        if (ending) return
        ending = true
        val epoch = generation
        control("END")
        scope.launch { delay(400); if (epoch == generation) stop() }
    }

    val canRestore get() = remoteKey in saved && exchange?.let {
        outgoing.none { item -> item.file.name.startsWith("grab-") } &&
            it.ref.count == 1 && it.ref.kind in listOf(Kind.DOCUMENT, Kind.PHOTO, Kind.VIDEO) &&
            it.phase in listOf(Phase.SENDING, Phase.RECEIVING)
    } == true

    fun refreshLink() {
        if (canRestore) retryOrStop("Refreshing connection")
    }

    private fun clearCheckpoint() {
        recovery.clear()
        resumePeer = null
        paused = false
        partial?.delete()
        partial = null
        interrupted = null
        staged = emptyList()
        priorReceipt = null
    }

    private fun transportFailure(current: Exchange) {
        if (route == "Wi-Fi TLS") directFailed = true
        if (pendingFailure?.isActive == true) return
        pendingFailure = scope.launch {
            // Let an explicit remote cancellation arrive before attempting recovery.
            delay(800)
            if (exchange === current) {
                if (canRestore) refreshLink() else cancel("Transfer interrupted")
            }
        }
    }

    val unfinishedLabel get() = interrupted?.let { ref ->
        val title = staged.firstOrNull()?.name ?: "Incoming ${ref.kind.name.lowercase()}"
        "$title • ${android.text.format.Formatter.formatFileSize(context, ref.size)}"
    }.orEmpty()

    fun lastSeen(key: String): String {
        val time = preferences.getLong("seen:$key", 0L)
        return if (time == 0L) "No recent connection"
            else "Last connected " + java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(time))
    }

    fun rename(key: String, label: String) {
        if (key !in saved) return
        val safe = label.filter { !it.isISOControl() }.trim().take(32)
        if (safe.isEmpty()) return
        saved[key] = safe
        trust.edit().putString(key, safe).apply()
        if (remoteKey == key) {
            name = safe
            if (exchange == null) status = "Trusted connection • $safe"
        }
    }

    fun setDirect(enabled: Boolean) {
        directEnabled = enabled
        if (remoteKey in saved) preferences.edit().putBoolean("direct:$remoteKey", enabled).apply()
    }

    fun rememberDevice() {
        if (!connected || remoteKey.isEmpty()) return
        preferences.edit().putLong("seen:$remoteKey", System.currentTimeMillis()).apply()
        saved[remoteKey] = name
        trust.edit().putString(remoteKey, name).apply()
        status = "Trusted on this phone"
    }

    fun forget(key: String) {
        if (readyKey == key) setReady(null)
        recovery.forget(key)
        preferences.edit().remove("seen:$key").remove("direct:$key").apply()
        if (resumePeer == key) clearCheckpoint()
        saved.remove(key)
        trust.edit().remove(key).apply()
        if (remoteKey == key || expected == key) stop("Device forgotten")
        else status = "Device forgotten"
    }

    // A reconnect is a bounded, foreground search. The hint only selects a candidate.
    // A peer still needs to sign the new Nearby channel with its pinned key.
    fun reconnect(key: String) {
        if (key !in saved || scanning || connected || reconnecting) return
        if (resumePeer != null && resumePeer != key) { status = "Discard the unfinished transfer first"; return }
        reconnecting = true
        if (attempts == 0) { failures = 0; keepAlive() }
        expected = key
        val epoch = ++generation
        status = "Preparing trusted connection…"
        scope.launch {
            val hint = withContext(Dispatchers.IO) { runCatching { Identity.fingerprint(Identity.load().public) }.getOrNull() }
            if (generation != epoch) return@launch
            if (hint == null || hint == key) return@launch stop("Identity unavailable. Pair again.")
            localKey = hint
            startScan()
        }
    }

    private fun sendProof(epoch: Int) {
        val token = channel
        val inbound = incomingConnection
        val endpoint = peer
        scope.launch {
            val proof = withContext(Dispatchers.IO) {
                runCatching { Identity.sign(Identity.load(), token, inbound) }.getOrNull()
            }
            if (epoch != generation) return@launch
            if (proof == null) return@launch stop("Cannot verify this phone. Try pairing again.")
            client.sendPayload(endpoint, Payload.fromBytes(proof)).addOnSuccessListener {
                if (epoch == generation) { proofSent = true; completeHandshake() }
            }.addOnFailureListener { if (epoch == generation) stop("Could not send identity") }
        }
    }

    private fun checkProof(bytes: ByteArray, epoch: Int) {
        if (validating) return
        validating = true
        val token = channel
        val inbound = incomingConnection
        val pin = expected
        scope.launch {
            val verifiedId = withContext(Dispatchers.IO) { Identity.verify(bytes, token, inbound, pin) }
            if (generation != epoch) return@launch
            if (verifiedId == null) return@launch stop("Identity mismatch. Pair again using codes.")
            proofReceived = verifiedId
            completeHandshake()
        }
    }

    private fun completeHandshake() {
        val key = proofReceived ?: return
        if (!transportReady || !proofSent || connected) return
        if (expected != null && (expected != key || key !in saved)) return stop("Device no longer trusted")
        timer?.cancel()
        attempts = 0
        remoteKey = key
        name = saved[key] ?: name
        directEnabled = preferences.getBoolean("direct:$key", true)
        if (key in saved) preferences.edit().putLong("seen:$key", System.currentTimeMillis()).apply()
        connected = true
        reconnecting = false
        stopScanning()
        status = if (key in saved) "Trusted connection • $name" else "Ready with $name"
        lastReceiptId = priorReceipt ?: recovery.last(key)
        priorReceipt = null
        if (resumePeer != null && key != resumePeer) clearCheckpoint()
        if (paused) status = "Transfer paused • Resume when ready"
        if (interrupted != null && staged.isNotEmpty() && !paused) continueOffer()
        pendingOffer?.let { handle(peer, it.offer()) }
        pendingOffer = null
    }

    private fun discovery(epoch: Int) = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            if (generation != epoch || !scanning || peer.isNotEmpty()) return
            val pin = expected
            if (pin == null) {
                if (!info.endpointName.startsWith("AX9:")) devices[id] = ParcelWire.label(info.endpointName)
            } else if (localKey < pin && info.endpointName == "AX9:" + pin.take(20)) {
                devices[id] = saved[pin] ?: return
                select(id)
            }
        }
        override fun onEndpointLost(id: String) { if (generation == epoch) devices.remove(id) }
    }

    private fun lifecycle(epoch: Int) = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            if (epoch != generation || connected || (peer.isNotEmpty() && peer != id) || verified) {
                client.rejectConnection(id)
                return
            }
            val pin = expected
            if (pin != null && info.endpointName != "AX9:" + pin.take(20) ||
                pin == null && info.endpointName.startsWith("AX9:")) {
                client.rejectConnection(id)
                return
            }
            peer = id
            incomingConnection = info.isIncomingConnection
            channel = info.rawAuthenticationToken.copyOf()
            name = pin?.let { saved[it] } ?: ParcelWire.label(info.endpointName)
            digits = info.authenticationDigits
            if (digits.isBlank()) return stop("Could not verify device")
            status = "Compare the code on both phones"
            pairingTimeout(epoch)
            if (pin != null) verify()
        }
        override fun onConnectionResult(id: String, result: ConnectionResolution) {
            if (epoch != generation || id != peer) return
            if (!verified || !result.status.isSuccess) return retryOrStop("Pairing ended. Try again.")
            transportReady = true
            status = "Verifying device…"
            sendProof(epoch)
        }
        override fun onDisconnected(id: String) {
            if (epoch == generation && peer == id) retryOrStop("Device disconnected")
        }
    }

    private fun pairingTimeout(epoch: Int) {
        timer?.cancel()
        timer = scope.launch {
            delay(45000)
            if (epoch == generation && !connected) stop("Pairing timed out")
        }
    }

    private var attempts = 0
    private fun retryOrStop(reason: String) {
        if (ending) return stop()
        val pin = if (connected) remoteKey.takeIf { it in saved } else expected
        val again = pin != null && (pin == readyKey || attempts < 3 && failures < 5)
        val preserve = canRestore || interrupted != null
        if (connected) {
            failures++
            priorReceipt = lastReceiptId
            if (canRestore || (interrupted != null && exchange?.ref == interrupted && exchange?.phase == Phase.OFFERED)) {
                interrupted = exchange?.ref
                staged = outgoing
                previousWorker = worker
            }
        }
        val nextAttempt = (attempts + 1).coerceAtMost(3)
        stop(reason, preserve || again && priorReceipt != null)
        if (again && pin != null) {
            attempts = nextAttempt
            reconnecting = true
            expected = pin
            val epoch = generation
            status = if (pin == readyKey) "Nearby Ready • Retrying" else "Retrying connection • $attempts of 3"
            retry = scope.launch {
                previousWorker?.join()
                previousWorker = null
                delay(1500L * attempts)
                if (generation != epoch) return@launch
                while (pin == readyKey && generation == epoch) {
                    val issue = context.connectionIssue() ?: break
                    if (generation != epoch) return@launch
                    status = "Nearby Ready • $issue"
                    delay(15000)
                }
                if (generation != epoch) return@launch
                reconnecting = false
                reconnect(pin)
            }
        }
    }

    fun scan() {
        if (recoverable) { status = "Resume or discard the unfinished transfer first"; return }
        if (!busy) { clearCheckpoint(); setReady(null); failures = 0; startScan(); keepAlive() }
    }

    private fun endpoint() = if (expected == null) localName else "AX9:" + localKey.take(20)

    private fun startScan() {
        if (scanning || connected) return
        scanning = true
        val epoch = ++generation
        status = if (expected == null) "Searching nearby • $localName" else "Looking for a trusted device…"
        val failed = { _: Exception ->
            if (epoch == generation && scanning) retryOrStop("Check Nearby permissions, Bluetooth and Wi-Fi")
        }
        client.startAdvertising(endpoint(), service, lifecycle(epoch),
            AdvertisingOptions.Builder().setConnectionType(connectionType).setStrategy(Strategy.P2P_POINT_TO_POINT).build()).addOnFailureListener(failed)
        client.startDiscovery(service, discovery(epoch),
            DiscoveryOptions.Builder().setStrategy(Strategy.P2P_POINT_TO_POINT).build()).addOnFailureListener(failed)
        timer = scope.launch {
            delay(if (expected == null) 90000 else 45000)
            if (scanning && peer.isEmpty()) {
                if (expected != null && expected == readyKey) retryOrStop("Waiting for trusted phone")
                else stop("Search ended", interrupted != null)
            }
        }
    }

    fun select(id: String) {
        if (peer.isNotEmpty() || !scanning) return
        name = devices[id] ?: return
        peer = id
        val epoch = generation
        pairingTimeout(epoch)
        status = "Connecting to $name"
        client.requestConnection(endpoint(), id, lifecycle(epoch),
            ConnectionOptions.Builder().setConnectionType(connectionType).build()).addOnFailureListener {
            if (generation == epoch && !connected && !verified) retryOrStop("Could not connect")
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
    private val receipts = ArrayDeque(recovery.previews())
    fun takeDelivery(): Selection? = receipts.removeFirstOrNull()?.also(recovery::displayed)

    private fun stop(reason: String = "Session ended", preserve: Boolean = false) {
        if (!preserve) clearCheckpoint()
        ending = false
        generation++
        retry?.cancel()
        retry = null
        attempts = 0
        remoteKey = ""
        expected = null
        reconnecting = false
        channel = ByteArray(0)
        pendingOffer = null
        lastReceiptId = null
        lastTransfer = null
        proofSent = false
        proofReceived = null
        validating = false
        transportReady = false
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
        if (recoverable) { status = "Resume or discard the unfinished transfer first"; return }
        if (!connected || exchange != null || items.isEmpty()) return
        val ref = runCatching {
            BundleRef(UUID.randomUUID(), kind, items.sumOf { it.file.length() }, items.size)
        }.getOrNull() ?: run { status = "Select the item again"; return }
        clearCheckpoint()
        directFailed = false
        outgoing = items
        begin(Exchange(peer, ref, Phase.OFFERED), "Holding for $name")
        control(ref.offer())
    }

    private fun begin(next: Exchange, message: String) {
        lastTransfer = null
        exchange = next
        route = "Nearby"
        if (next.phase == Phase.SENDING || next.phase == Phase.RECEIVING) persist(next)
        if (next.phase == Phase.RECEIVING || next.phase == Phase.SENDING) {
            if (next.phase == Phase.SENDING) started = SystemClock.elapsedRealtimeNanos()
            progress = offset.toFloat() / next.ref.size
            live = TransferStats(offset, next.ref.size, 0, next.phase == Phase.RECEIVING, offset)
        }
        status = message
        lastActivity = SystemClock.elapsedRealtime()
        timer?.cancel()
        timer = scope.launch {
            val deadline = TransferDeadline(next.phase)
            while (exchange === next) {
                delay(1000)
                val idle = SystemClock.elapsedRealtime() - lastActivity
                when (deadline.check(idle, live?.bytes == next.ref.size)) {
                    DeadlineAction.QUERY -> control("Q|${next.ref.id}")
                    DeadlineAction.UNCONFIRMED -> this@NearbySession.cancel(
                        "Delivery unconfirmed. Check the other phone before retrying.")
                    DeadlineAction.TIMEOUT -> this@NearbySession.cancel("Transfer timed out")
                    DeadlineAction.WAIT -> Unit
                }
            }
        }
    }

    fun catchOffer() {
        val current = exchange ?: return
        if (current.phase != Phase.WAITING) return
        val ref = current.ref
        val retained = partial?.length() ?: 0L
        if (retained > ref.size || dir.usableSpace < ref.size - retained + 16_777_216) return cancel("Not enough space")
        if (partial == null && ref.count == 1 && remoteKey in saved &&
            ref.kind in listOf(Kind.DOCUMENT, Kind.VIDEO, Kind.PHOTO)) {
            partial = runCatching { File.createTempFile("ax-", ".data", dir) }.getOrNull()
                ?: return cancel("Cannot create a temporary file")
        }
        offset = retained
        started = SystemClock.elapsedRealtimeNanos()
        begin(current.accept(peer, ref.id) ?: return, "Receiving from $name")
        acceptStream(exchange!!)
    }

    fun cancel(reason: String = "Cancelled") {
        clearCheckpoint()
        exchange?.let { control("X|${it.ref.id}") }
        finish(reason)
    }

    private fun finish(message: String, success: Boolean = false) {
        timer?.cancel()
        closeWifi()
        pendingFailure?.cancel()
        pendingFailure = null
        offset = 0
        if (!success) payloadId?.let { client.cancelPayload(it) }
        payloadId = null
        worker?.cancel()
        worker = null
        pipe?.let { scope.launch(NonCancellable + Dispatchers.IO) { runCatching { it.close() } } }
        pipe = null
        live = null
        exchange = null
        outgoing = emptyList()
        progress = 0f
        status = message
    }

    private fun control(message: String) {
        val current = exchange
        val epoch = generation
        client.sendPayload(peer, Payload.fromBytes(message.toByteArray())).addOnFailureListener {
            if (epoch != generation) return@addOnFailureListener
            if (message.startsWith("D|")) {
                if (exchange == null && message == "D|$lastReceiptId" && lastTransfer?.received == true)
                    status = "Received. The sender may still be waiting for confirmation."
            } else if (!message.startsWith("Q|") && current != null && current === exchange) {
                clearCheckpoint()
                finish("Message failed. Try again.")
            }
        }
    }

    private fun handle(id: String, message: String) {
        if (message == "END") {
            readyKey = null
            recovery.ready = null
            return stop("Session ended")
        }
        if (lastReceiptId != null && (message == "Q|$lastReceiptId" || message.startsWith("O|$lastReceiptId|"))) {
            control("D|$lastReceiptId")
            return
        }
        val current = exchange
        if (current == null) {
            val pending = interrupted
            if (pending != null && message == "R|${pending.id}") { continueOffer(); return }
            if (pending != null && message == "X|${pending.id}") { clearCheckpoint(); status = "Other device cancelled"; return }
            val ref = BundleRef.parse(message) ?: return
            if (pending != null && pending != ref) { control("X|${ref.id}"); return }
            if (pending == ref && partial == null) { control("X|${ref.id}"); return }
            val resume = interrupted == ref && partial != null
            if (!resume) { clearCheckpoint(); directFailed = false }
            paused = false
            begin(Exchange(id, ref, Phase.WAITING), "$name • ${ref.kind.name.lowercase()} • ${ref.count} item(s)")
            if (resume) {
                val waiting = exchange
                scope.launch {
                    previousWorker?.join()
                    if (exchange === waiting) catchOffer()
                }
            }
            return
        }
        val ref = current.ref
        if (message.startsWith("O|")) {
            BundleRef.parse(message)?.takeIf { it.id != ref.id }?.let { control("X|${it.id}") }
            return
        }
        if (current.phase == Phase.OFFERED && message.startsWith("L|${ref.id}|")) {
            val fields = message.split('|', limit = 5)
            val skip = fields.getOrNull(2)?.toLongOrNull() ?: return
            if (skip !in 0..ref.size || skip > 0 && interrupted != ref) return cancel("Invalid resume point")
            val offer = fields.getOrNull(4)?.let(LanOffer::parse) ?: return
            if (remoteKey in saved && ref.count == 1 && outgoing.single().file.parentFile == dir &&
                ref.kind in listOf(Kind.DOCUMENT, Kind.PHOTO, Kind.VIDEO)) {
                resumePeer = remoteKey
                interrupted = ref
                staged = outgoing
                recovery.checkpoint(remoteKey, ref, outgoing.single(), false)
            }
            sendDirect(current, offer, skip, fields[3])
            return
        }
        when (message) {
            "F|${ref.id}" -> if (current.phase == Phase.RECEIVING && wifi != null && worker == null) {
                closeWifi()
                control("A|${ref.id}|$offset")
            }
            "P|${ref.id}" -> if (current.phase == Phase.OFFERED && interrupted == ref) {
                recovery.paused = true
                paused = true
                finish("Transfer paused")
            } else pauseTransfer(false)
            "X|${ref.id}" -> { clearCheckpoint(); finish("Other device cancelled") }
            "D|${ref.id}" -> if (current.phase == Phase.SENDING || current.phase == Phase.OFFERED && interrupted == ref) {
                if (current.phase != Phase.SENDING) { clearCheckpoint(); return finish("Already delivered", true) }
                clearCheckpoint()
                lastTransfer = TransferStats(ref.size, ref.size, SystemClock.elapsedRealtimeNanos() - started, false, offset)
                finish("Delivered to $name", true)
            }
            "A|${ref.id}|${message.substringAfterLast('|')}" -> if (current.phase == Phase.OFFERED) {
                val skip = message.substringAfterLast('|').toLongOrNull() ?: return
                if (skip !in 0..ref.size || skip > 0 && interrupted != ref) return cancel("Invalid resume point")
                closeWifi()
                offset = skip
                val next = current.accept(id, ref.id) ?: return
                begin(next, "Sending to $name")
                val source = ParcelWire.source(ref, outgoing, offset, reporter(next))
                pipe = source
                val payload = runCatching { Payload.fromStream(source) }.getOrElse {
                    return cancel("Could not prepare transfer")
                }
                payloadId = payload.id
                client.sendPayload(id, payload).addOnFailureListener {
                    if (exchange === next) cancel("Could not start transfer")
                }
            }
        }
    }

    private fun callbacks(epoch: Int) = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, payload: Payload) {
            if (epoch != generation || peer != id || !verified) return
            if (!connected) {
                if (payload.type != Payload.Type.BYTES) {
                    client.cancelPayload(payload.id)
                    return stop("Unexpected data before verification")
                }
                val proof = payload.asBytes() ?: return stop("Missing identity")
                // A fast peer may finish verification before our IO callback reaches main.
                // Buffer at most one parsed invitation. Never expose it before identity verification.
                if (proof.size > 384) return stop("Unexpected identity message")
                val message = String(proof)
                when {
                    message.startsWith("K|") -> checkProof(proof, epoch)
                    message.startsWith("O|") && pendingOffer == null -> pendingOffer = BundleRef.parse(message)
                    message == "X|${pendingOffer?.id}" -> pendingOffer = null
                    else -> stop("Unexpected pairing message")
                }
                return
            }
            if (payload.type == Payload.Type.BYTES) {
                payload.asBytes()?.takeIf { it.size <= 4096 }?.let { handle(id, String(it)) }
                return
            }
            val current = exchange
            if (wifi != null || payload.type != Payload.Type.STREAM || current?.phase != Phase.RECEIVING || payloadId != null) {
                client.cancelPayload(payload.id)
                return
            }
            val input = payload.asStream()?.asInputStream() ?: return cancel("Unreadable stream")
            pipe = input
            payloadId = payload.id
            val checkpoint = partial
            transfer(current) { tick ->
                input.use { ParcelWire.read(current.ref, it, dir, checkpoint, tick) }
            }
        }

        override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) {
            if (epoch != generation || peer != id || update.payloadId != payloadId) return
            if (update.status == PayloadTransferUpdate.Status.FAILURE ||
                update.status == PayloadTransferUpdate.Status.CANCELED) exchange?.let { transportFailure(it) }
        }
    }

    private fun reporter(current: Exchange): (Long) -> Unit {
        var previous = 0L
        return { count ->
            val now = SystemClock.elapsedRealtime()
            if (now - previous >= 150 || count == current.ref.size) {
                previous = now
                scope.launch(Dispatchers.Main.immediate) {
                    if (exchange === current) {
                        lastActivity = now
                        live = TransferStats(count, current.ref.size, SystemClock.elapsedRealtimeNanos() - started,
                            current.phase == Phase.RECEIVING, offset)
                        progress = count.toFloat() / current.ref.size
                    }
                }
            }
        }
    }

    private fun transfer(current: Exchange, block: ((Long) -> Unit) -> List<Item>) {
        val report = reporter(current)
        worker = scope.launch(Dispatchers.IO) {
            val result = runCatching {
                block { count ->
                    ensureActive()
                    report(count)
                }
            }
            withContext(NonCancellable + Dispatchers.Main) {
                if (exchange !== current) result.getOrNull()?.filter { it.file != partial }?.forEach { it.file.delete() }
                else if (result.isFailure) {
                    if (result.exceptionOrNull() is IOException) transportFailure(current)
                    else this@NearbySession.cancel("Transfer failed verification")
                }
                else if (current.phase == Phase.RECEIVING) {
                    val elapsed = SystemClock.elapsedRealtimeNanos() - started
                    lastTransfer = TransferStats(current.ref.size, current.ref.size, elapsed, true, offset)
                    if (remoteKey in saved) recovery.receipt(remoteKey, current.ref.id, Selection(result.getOrThrow(), current.ref.kind))
                    partial = null
                    clearCheckpoint()
                    if ((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) android.util.Log.i("AirBench", "bytes=${current.ref.size} nanos=$elapsed offset=$offset route=$route")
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
