package com.airtransfer.app.v3

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.*
import android.os.*
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.savedstate.*
import com.airtransfer.app.AirTransferApp
import com.airtransfer.app.MainActivity
import com.airtransfer.app.gesture.*
import java.io.File
import kotlinx.coroutines.*

class GrabService : LifecycleService(), SavedStateRegistryOwner {
    companion object {
        const val SETUP = "com.airtransfer.app.v3.GESTURES"
        var active by mutableStateOf(false)
            private set
    }
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = saved.savedStateRegistry
    private val session get() = (application as AirTransferApp).nearby
    private val main = Handler(Looper.getMainLooper())
    private var window: GestureWindow? = null
    private var engine: GestureEngine? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var latest: Image? = null
    private var mode = Mode.PREVIEW
    private var target = ""
    private var transaction: Exchange? = null
    private var stopped = false
    private var busy = false
    private var releaseReady = false
    private var initialDelivery = 0
    private var player: Playing? = null
    private var openVideo = false
    private var staged: File? = null
    private var localFrame: Bitmap? = null
    private val lock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = end()
    }

    override fun onCreate() {
        saved.performAttach()
        saved.performRestore(null)
        super.onCreate()
        registerReceiver(lock, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    private fun refreshTile() = TileService.requestListeningState(this, ComponentName(this, Tile::class.java))
    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        getSystemService(PowerManager::class.java).isInteractive && Settings.canDrawOverlays(this)

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val requested = Mode.values().firstOrNull { it.name == intent?.action }
        if (requested == null || stopped) {
            end()
            return START_NOT_STICKY
        }
        if (active) return START_NOT_STICKY
        mode = requested
        target = intent?.getStringExtra("target").orEmpty()
        try {
            openVideo = mode == Mode.RECEIVE && intent?.getBooleanExtra("openVideo", false) == true
            if (mode != Mode.PREVIEW) foreground()
            check(unlocked())
            if (pairedMode()) check(session.connected && session.peer == target)
            active = true
            initialDelivery = session.delivery
            refreshTile()
            lifecycleScope.launch {
                while (!stopped) {
                    delay(500)
                    if (!unlocked() || (pairedMode() && (!session.connected || session.peer != target))) end()
                }
            }
            lifecycleScope.launch { delay(60000); end() }
            when (mode) {
                Mode.SEND, Mode.LOCAL -> startCapture(requireNotNull(intent?.getParcelableExtra<Intent>("permission")))
                Mode.RECEIVE -> watchOffers()
                Mode.YOUTUBE -> {
                    requireNotNull(intent)
                    val expected = requireNotNull(intent.getParcelableExtra<android.media.session.MediaSession.Token>("player"))
                    player = requireNotNull(playing(intent.getStringExtra("video"))?.takeIf {
                        it.token == expected && it.title == intent.getStringExtra("title") &&
                            it.supplied == intent.getBooleanExtra("supplied", false)
                    })
                    listen(false)
                }
                Mode.PRACTICE, Mode.PREVIEW -> lifecycleScope.launch {
                    delay(700)
                    val sample = withContext(Dispatchers.Default) { lake() }
                    if (!attach()) return@launch
                    if (mode == Mode.PREVIEW) {
                        window?.show("AirXfer  •  Preview", light = true)
                        delay(2200)
                        reveal(sample, "Preview complete")
                    } else {
                        window?.show("AirXfer  •  Show a fist")
                        listen(true, sample)
                    }
                }
            }
        } catch (e: Exception) { fail("Unable to start. Check permissions and pairing.") }
        return START_NOT_STICKY
    }

    private fun foreground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("air-overlay", "Gestures", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 2, Intent(this, GrabService::class.java), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java)
            .setAction(SETUP), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, "air-overlay").setSmallIcon(com.airtransfer.app.R.drawable.ic_air)
            .setContentTitle("AirXfer • " + mode.name.lowercase()).setContentText("Camera active • Tap Stop to end")
            .setOngoing(true).setContentIntent(open).addAction(0, "Stop", stop).build()
        if (Build.VERSION.SDK_INT >= 30) {
            val screen = if (mode.usesScreen) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            startForeground(31, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or screen)
        } else if (Build.VERSION.SDK_INT == 29 && mode.usesScreen)
            startForeground(31, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else if (Build.VERSION.SDK_INT == 29) startForeground(31, notification, 0)
        else startForeground(31, notification)
    }

    private fun pairedMode() = mode.needsPeer
    private fun attach(): Boolean {
        if (stopped || !unlocked()) { end(); return false }
        if (window != null) return true
        return runCatching {
            window = GestureWindow(this).also { it.attach() }
            true
        }.getOrElse { fail("Overlay unavailable"); false }
    }

    private fun listen(receiver: Boolean, sample: Bitmap? = null) {
        engine?.stop()
        releaseReady = false
        val current = GestureEngine(this, this) { event ->
            main.post {
                if (stopped || !unlocked()) return@post
                when (event) {
                    GestureEvent.ReceiverFistArrived -> if (receiver && !busy) {
                        android.util.Log.d("AirGesture", "Stable fist")
                        releaseReady = true
                        window?.show("Open your hand", light = true)
                    }
                    GestureEvent.CatchTriggered -> if (receiver && releaseReady && !busy) {
                        android.util.Log.d("AirGesture", "Open palm confirmed")
                        busy = true
                        engine?.stop()
                        engine = null
                        if (sample != null) reveal(sample, "Practice complete")
                        else if (transaction == session.exchange && transaction?.phase == Phase.WAITING) {
                            window?.show("Receiving")
                            session.catchOffer()
                        } else end()
                    }
                    is GestureEvent.ScreenGrabbed -> if (!receiver && !busy) {
                        if (mode == Mode.YOUTUBE) grabMoment() else capture()
                    }
                    GestureEvent.Aborted -> if (!receiver && busy) {
                        if (mode == Mode.LOCAL) {
                            val frame = localFrame
                            localFrame = null
                            engine?.stop()
                            engine = null
                            if (frame != null) reveal(frame, "Local preview • Not shared") else end()
                        } else if (session.exchange?.phase != Phase.SENDING) end()
                    }
                    GestureEvent.Cancelled -> if (receiver && !busy) {
                        window?.show("Show a fist")
                        listen(true, sample)
                    }
                    else -> Unit
                }
            }
        }
        engine = current
        current.onUnavailable = { main.post { if (engine === current) fail("Camera unavailable") } }
        if (receiver) current.setReceiverExpecting(true)
        current.start()
    }

    private fun watchOffers() {
        lifecycleScope.launch {
            snapshotFlow { session.exchange }.collect { offer ->
                if (stopped) return@collect
                if (transaction == null && offer?.phase == Phase.WAITING && offer.peer == target) {
                    transaction = offer
                    if (attach()) {
                        window?.show(session.name + " • " + offer.ref.kind.name.lowercase() + " • Show a fist")
                        listen(true)
                    }
                } else if (transaction != null && offer?.ref?.id != transaction?.ref?.id) {
                    if (session.delivery > initialDelivery && busy) {
                        val item = session.incoming.firstOrNull()
                        val preview = if (item != null && item.mime.startsWith("image/")) withContext(Dispatchers.IO) {
                            previewBitmap(item.file, 1280)
                        } else null
                        if (!stopped && unlocked()) {
                            window?.show("Received • Open AirXfer to view", wave = true, picture = preview)
                            if (openVideo && session.receivedKind == Kind.LINK && item != null) {
                                val url = withContext(Dispatchers.IO) { runCatching { item.file.readText() }.getOrNull() }
                                delay(850)
                                if (!stopped && unlocked() && url != null) openMoment(url)
                            } else delay(2200)
                        }
                    }
                    end()
                }
            }
        }
    }

    private fun reveal(sample: Bitmap, text: String) {
        window?.show(text, wave = true, picture = sample)
        lifecycleScope.launch { delay(1700); end() }
    }

    @Suppress("DEPRECATION")
    private fun startCapture(token: Intent) {
        val media = requireNotNull(getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(Activity.RESULT_OK, token))
        projection = media
        media.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { if (projection === media) end() }
        }, main)
        val metrics = android.util.DisplayMetrics()
        getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        val frames = ImageReader.newInstance(metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 3)
        reader = frames
        frames.setOnImageAvailableListener({
            if (!stopped && !busy && reader === it) it.acquireLatestImage()?.let { image ->
                latest?.close()
                latest = image
            }
        }, main)
        display = media.createVirtualDisplay("AirXfer", frames.width, frames.height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, frames.surface, null, main)
        lifecycleScope.launch { delay(800); if (!stopped) listen(false) }
    }

    private fun capture() {
        if (mode == Mode.SEND && (session.peer != target || session.exchange != null)) return end()
        val image = latest ?: return fail("No screen frame available")
        busy = true
        latest = null
        val width = image.width
        val height = image.height
        val bitmap = try {
            val plane = image.planes[0]
            Bitmap.createBitmap(plane.rowStride / plane.pixelStride, height, Bitmap.Config.ARGB_8888)
                .also { it.copyPixelsFromBuffer(plane.buffer) }
        } catch (e: Exception) { return fail("Screen unavailable") }
        finally { image.close() }
        // Close projection before adding any feedback, so the ring can never be in the shared image.
        closeCapture()
        if (!attach()) { bitmap.recycle(); return }
        if (mode == Mode.LOCAL) {
            localFrame = Bitmap.createBitmap(bitmap, 0, 0, width, height)
            if (localFrame !== bitmap) bitmap.recycle()
            window?.show("Open your hand • Local only", light = true)
            return
        }
        window?.show("Holding for " + session.name, light = true)
        lifecycleScope.launch {
            val file = File(cacheDir, "handoffs/grab-" + java.util.UUID.randomUUID() + ".jpg")
            staged = file
            try {
                withContext(Dispatchers.IO) {
                    val clean = Bitmap.createBitmap(bitmap, 0, 0, width, height)
                    file.outputStream().use { check(clean.compress(Bitmap.CompressFormat.JPEG, 91, it)) }
                    clean.recycle()
                }
                offerItem(Item(file, "Screenshot.jpg", "image/jpeg"), Kind.PHOTO)
            } catch (e: Exception) { if (!stopped) fail("Screen grab failed") }
            finally { bitmap.recycle(); file.delete() }
        }
    }

    private suspend fun offerItem(item: Item, kind: Kind) {
        if (stopped || !unlocked() || !session.connected || session.peer != target || session.exchange != null)
            return end()
        session.offer(listOf(item), kind)
        transaction = session.exchange ?: return end()
        snapshotFlow { session.exchange }.collect { current ->
            if (current?.ref?.id != transaction?.ref?.id) {
                window?.show(session.status)
                delay(850)
                end()
            } else if (current?.phase == Phase.SENDING) {
                engine?.stop()
                engine = null
                window?.show("Sending to " + session.name, wave = true)
            }
        }
    }

    private fun grabMoment() {
        val expected = player ?: return fail("Check playback again")
        val now = refreshMoment(expected) ?: return fail("Playback changed. Check the video again.")
        if (!attach()) return
        busy = true
        window?.show("YouTube • " + Moment.format(now.seconds), light = true)
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val dir = File(cacheDir, "handoffs").apply { mkdirs() }
                    File.createTempFile("moment-", ".txt", dir).apply { writeText(now.url()) }
                }
                staged = file
                offerItem(Item(file, "www.youtube.com", "text/plain"), Kind.LINK)
            } catch (e: Exception) {
                if (!stopped) fail("Could not share this moment")
            } finally { staged?.delete() }
        }
    }

    private fun closeCapture() {
        display?.release()
        display = null
        latest?.close()
        latest = null
        reader?.close()
        reader = null
        val old = projection
        projection = null
        old?.stop()
    }

    private fun fail(reason: String) {
        Toast.makeText(this, reason, Toast.LENGTH_SHORT).show()
        end()
    }

    private fun end() {
        if (stopped) return
        stopped = true
        window?.close()
        engine?.stop()
        engine = null
        closeCapture()
        if (transaction != null && session.exchange?.ref?.id == transaction?.ref?.id) session.cancel()
        localFrame = null
        staged?.delete()
        stopSelf()
    }

    override fun onDestroy() {
        end()
        unregisterReceiver(lock)
        active = false
        refreshTile()
        super.onDestroy()
    }
}
