package com.airtransfer.app.v3

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import androidx.lifecycle.*
import com.airtransfer.app.gesture.GestureEngine
import com.airtransfer.app.gesture.GestureEvent
import kotlinx.coroutines.*

@Composable
fun Studio(store: ContentStore, find: (String?) -> Unit, setupOpen: Boolean, screen: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val owner = LocalLifecycleOwner.current
    val session = store.nearby
    val exchange = session.exchange
    val phase = exchange?.phase
    val waiting = phase == Phase.WAITING
    val held = phase == Phase.OFFERED
    var page by rememberSaveable { mutableIntStateOf(0) }
    var practice by remember { mutableStateOf(false) }
    var sample by remember { mutableStateOf<Bitmap?>(null) }
    var openOffer by remember { mutableStateOf<java.util.UUID?>(null) }
    var arrival by remember { mutableStateOf(false) }
    var demo by remember { mutableStateOf(false) }
    LaunchedEffect(practice, waiting) {
        if (practice && sample == null) sample = withContext(Dispatchers.Default) { lake() }
    }
    var gestures by remember { mutableStateOf(false) }
    var ring by remember { mutableStateOf(false) }
    var pulse by remember { mutableIntStateOf(0) }
    var foreground by remember { mutableStateOf(true) }
    var preview by remember { mutableStateOf<Selection?>(null) }
    var returnPage by rememberSaveable { mutableIntStateOf(0) }
    fun closePreview() {
        preview = null
        page = returnPage
        returnPage = 0
    }
    androidx.activity.compose.BackHandler(enabled = page != 0 || preview != null) {
        if (preview != null && page == 0) closePreview() else page = 0
    }
    val prefs = remember { ctx.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    var relaxed by remember { mutableStateOf(prefs.getBoolean("reduced", false)) }
    var dark by remember { mutableStateOf(if (prefs.contains("dark")) prefs.getBoolean("dark", false) else null) }
    var notes by remember { mutableStateOf("") }
    var textDialog by rememberSaveable { mutableStateOf(false) }
    val night = dark ?: isSystemInDarkTheme()
    val reduced = relaxed || Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val colors = airPalette(night)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) { preview = null; store.load(it) }
    }
    var cameraError by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        cameraError = !it
        gestures = it
        if (!it) session.status = "Camera off • Tap controls available"
    }
    fun tick() { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
    fun release() {
        if (practice || session.exchange?.phase == Phase.WAITING) {
            tick()
            if (practice) pulse++
            ring = false
            if (practice) {
                demo = true
                practice = false
                gestures = false
                session.status = "Practice complete"
            } else {
                arrival = true
                session.catchOffer()
            }
        }
    }
    fun grab() {
        store.selection?.let {
            if (session.connected && session.exchange == null) {
                tick()
                preview = null
                session.offer(it.items, it.kind)
            }
        }
    }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) foreground = true
            if (event == Lifecycle.Event.ON_PAUSE) foreground = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(store.selection) {
        if (store.selection != null) {
            demo = false
            practice = false
            ring = false
            preview = null
            page = 0
        }
    }
    LaunchedEffect(session.digits, waiting) {
        if (session.digits.isNotEmpty()) page = 1
        if (waiting) { openOffer = null; arrival = false; demo = false; page = 0; practice = false; preview = null }
    }
    LaunchedEffect(session.delivery, foreground) {
        if (!foreground) return@LaunchedEffect

        while (true) {
            val received = session.takeDelivery() ?: break

            gestures = false
            if (store.history.firstOrNull() != received) store.history.add(0, received)
            returnPage = 0
            preview = received
            page = 0
            tick()
        }
    }
    val action by rememberUpdatedState<(GestureEvent) -> Unit> { event ->
        when (event) {
            GestureEvent.ReceiverFistArrived -> if (waiting || practice) { ring = true; tick() }
            GestureEvent.CatchTriggered -> if (ring) release()
            is GestureEvent.ScreenGrabbed -> if (!waiting && !practice) grab()
            GestureEvent.Aborted -> if (session.exchange?.phase == Phase.OFFERED) session.cancel()
            GestureEvent.Cancelled -> ring = false
            GestureEvent.PalmArmed -> if (!practice && !waiting) session.status = "Close your hand to grab"
            else -> Unit
        }
    }
    val sensing = !setupOpen && gestures && foreground && page == 0 && !GrabService.active && !textDialog &&
        !demo && preview == null && (practice || waiting || held || (session.connected && store.selection != null && phase == null))
    DisposableEffect(sensing, practice, waiting, exchange?.ref?.id.takeIf { waiting }) {
        var live = true
        val engine = if (sensing) {
            GestureEngine(ctx, owner) { event ->
                view.post { if (live) action(event) }
            }.also {
                it.onUnavailable = {
                    view.post {
                        if (live) {
                            gestures = false
                            cameraError = true
                            session.status = "Camera unavailable • Use tap controls"
                        }
                    }
                }
                if (waiting || practice) it.setReceiverExpecting(true)
                it.start()
            }
        } else null

        onDispose {
            live = false
            engine?.stop()
            ring = false
        }
    }
    LaunchedEffect(gestures, phase, practice) {
        if (gestures && phase == null) { delay(60000); gestures = false }
    }

    val fullScreen = practice || demo || arrival || phase != null
    SideEffect {
        val window = (ctx as? Activity)?.window
        if (window != null) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !night && !fullScreen
            controller.isAppearanceLightNavigationBars = !night && !fullScreen
        }
    }
    MaterialTheme(colorScheme = colors) {
        val active = if (demo || waiting || practice || phase == Phase.RECEIVING) null else preview ?: store.selection
        val picture = active?.items?.firstOrNull()?.takeIf { it.mime.startsWith("image/") }
        val bitmap by key(picture) {
            produceState<Bitmap?>(null) {
                if (picture != null) value = withContext(Dispatchers.IO) {
                    previewBitmap(picture.file, 1080)
                }
            }
        }

        val ready = revealReady(arrival, preview != null, picture != null, bitmap != null)
        LaunchedEffect(phase, session.delivery, arrival, preview, bitmap) {
            if (arrival && phase == null) {
                delay(if (preview == null) 650 else if (picture != null && bitmap == null) 2500 else 1100)
                val optIn = openOffer
                openOffer = null
                val received = preview
                if (foreground && optIn != null && optIn == session.lastReceiptId && received?.kind == Kind.LINK) {
                    val link = withContext(Dispatchers.IO) { runCatching { received.items.single().file.readText() }.getOrNull() }
                    if (foreground && preview === received && link != null && session.lastReceiptId == optIn) ctx.openMoment(link)
                }
                arrival = false
            }
        }
        if (practice || demo || waiting || arrival || phase == Phase.RECEIVING) {
            val local = practice || demo
            val arrived = demo || (arrival && preview != null)
            val result = if (demo) sample else if (arrived) bitmap else null
            fun leave() {
                openOffer = null
                if (session.exchange != null) session.cancel()
                practice = false
                gestures = false
                ring = false
                demo = false
                arrival = false
            }
            androidx.activity.compose.BackHandler { leave() }
            Box(Modifier.fillMaxSize().background(Color(0xFF081420))) {
                if (local) sample?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = .47f)
                }
                Water(Modifier.fillMaxSize(), ring, if (ready) pulse + 1 else pulse, result, reduced, true, stage = true, fit = !local)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                    Color.Black.copy(.62f), Color.Transparent, Color.Transparent, Color.Black.copy(.77f)))))
                val wide = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
                Column(Modifier.safeDrawingPadding().fillMaxWidth(if (wide) .32f else 1f)
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * (if (wide) .88f else .34f)).dp)
                    .verticalScroll(rememberScrollState()).padding(if (wide) 8.dp else 18.dp)
                    .background(Color(0x66122038), RoundedCornerShape(18.dp))
                    .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (local) "AIRXFER   /   PRACTICE" else session.name,
                        color = Color.White, letterSpacing = 2.sp, fontSize = 12.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(when {
                        demo -> "Caught it"
                        arrived -> "Received"
                        ring -> "Open your hand"
                        practice || waiting -> if (gestures) "Show a closed fist" else if (cameraError) "Camera off • Tap below" else "Ready to catch"
                        else -> "Receiving"
                    }, fontSize = 25.sp, fontWeight = FontWeight.Medium, color = Color.White)
                    if (waiting && exchange != null) Text(exchange.ref.kind.name.lowercase() + "  •  " +
                        android.text.format.Formatter.formatFileSize(ctx, exchange.ref.size), color = Color.White)
                }
                Column(Modifier.align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter)
                    .safeDrawingPadding().fillMaxWidth(if (wide) .32f else 1f)
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * (if (wide) .94f else .45f)).dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (wide) 12.dp else 32.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (waiting && exchange?.ref?.kind == Kind.LINK) {
                        TextButton({ openOffer = if (openOffer == null) exchange.ref.id else null }) {
                            Text(if (openOffer == null) "Open YouTube after catch • Off" else "Open YouTube after catch • On",
                                color = Color.White)
                        }
                    }
                    if (practice || waiting) {
                        TextButton({ if (gestures) gestures = false else camera.launch(Manifest.permission.CAMERA) }) {
                            Text(if (gestures) "Turn off gestures" else "Use hand gestures", color = Color.White)
                        }
                    }
                    when {
                        demo -> MainButton("Try again") { demo = false; practice = true; ring = false }
                        practice -> MainButton(if (ring) "Release" else "Show ring") {
                            if (ring) release() else { ring = true; tick() }
                        }
                        waiting -> MainButton("Catch") { release() }
                        phase == Phase.RECEIVING -> {
                            LinearProgressIndicator({ session.progress }, Modifier.fillMaxWidth())
                            Text("${(session.progress * 100).toInt()}%  •  " + session.route, color = Color.White)
                            Text(session.live?.live().orEmpty(), color = Color.White)
                        }
                    }
                    if (session.canPause) TextButton({ session.pauseTransfer() }) { Text("Pause", color = Color.White) }
                    TextButton({ leave() }) {
                        Text(when {
                            demo || arrived -> "Done"
                            practice -> "End practice"
                            waiting -> "Decline"
                            else -> "Cancel"
                        }, color = Color.White)
                    }
                }
            }
            return@MaterialTheme
        }
        if (held || phase == Phase.SENDING) {
            HeldCard(bitmap, session.name, phase == Phase.SENDING, session.progress, reduced, session.route + "\n" + session.live?.live().orEmpty(), if (session.canRestore) ({ session.pauseTransfer() }) else null, if (session.canRestore) session::refreshLink else null) { session.cancel() }
            return@MaterialTheme
        }
        Scaffold(modifier = Modifier.imePadding(), bottomBar = {
            NavigationBar(containerColor = colors.surface) {
                val icons = listOf(Icons.Outlined.Home, Icons.Outlined.Devices, Icons.Outlined.Layers, Icons.Outlined.History)
                listOf("Home", "Devices", "Shelf", "History").forEachIndexed { index, title ->
                    NavigationBarItem(page == index, { page = index }, { Icon(icons[index], null) }, label = { Text(title) })
                }
            }
        }) { padding ->
            val scroll = key(page, store.selection, preview) { rememberScrollState() }
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(scroll)
                .padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (page == 0) {
                        Icon(androidx.compose.ui.res.painterResource(com.airtransfer.app.R.drawable.ic_air), null, Modifier.size(32.dp), tint = colors.primary)
                        Spacer(Modifier.width(9.dp))
                    }
                    Text(listOf("AirXfer", "Devices", "Air Shelf", "History")[page], Modifier.weight(1f),
                        fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp)
                    IconButton({ dark = !night; prefs.edit().putBoolean("dark", !night).apply() }) {
                        Icon(if (night) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, "Switch theme")
                    }
                }
                if (page < 2 && (page == 1 || session.status != "Choose a device or try a practice catch")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (session.connected) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                            null, Modifier.size(17.dp), colors.primary)
                        Text(session.status, Modifier.padding(start = 7.dp), color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (session.recoverable) {
                    Text(session.unfinishedLabel, style = MaterialTheme.typography.titleMedium)
                    Row {
                        if (session.connected) Button({ session.resumeTransfer() }) { Text("Resume transfer") }
                        TextButton({ session.discard() }) { Text("Discard") }
                    }
                }
                if (page == 0 || page == 3) session.lastTransfer?.let { stats ->
                    Surface(shape = RoundedCornerShape(14.dp), color = colors.secondaryContainer) {
                        Text((if (stats.received) "Received" else "Sent") + " • " + session.route + "\n" + stats.summary(),
                            Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (exchange != null && page != 0) TextButton({ page = 0 }) { Text("View handoff") }
                when (page) {
                    0 -> {

                        val startPractice = { practice = true; cameraError = false; ring = false }
                        if (session.recoverable) {
                            Text("Resume this transfer or discard it before starting another.")
                        } else if (active == null && !store.preparing) {
                            Box(Modifier.clip(RoundedCornerShape(26.dp))) {
                                Portal(session.connected, reduced, startPractice)
                            }
                        } else {
                            Surface(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    val shown = bitmap
                                    if (shown != null) {
                                        Water(Modifier.fillMaxWidth().height(180.dp), false, 0, shown, reduced, night, fit = true)
                                    } else {
                                        Icon(if (active?.kind == Kind.LINK) Icons.Outlined.Link else Icons.Outlined.InsertDriveFile,
                                            null, Modifier.size(38.dp), tint = colors.primary)
                                    }
                                    Text(active?.title ?: "Preparing your selection", fontSize = 20.sp,
                                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                                }
                            }
                        }
                        when {
                            session.recoverable -> Unit
                            preview != null -> {
                                Review(preview!!)
                                TextButton({ closePreview() }) { Text("Done") }
                            }
                            else -> {
                                if (active != null && active.kind in listOf(Kind.LINK, Kind.TEXT)) {
                                    key(active) { LinkEditor(active, onEdit = { gestures = false }) { store.load(emptyList(), it) } }
                                }
                                if (!session.connected) MainButton("Find a device") { page = 1; if (session.saved.isEmpty()) find(null) }
                                if (store.selection != null) {
                                    if (session.connected) MainButton("Grab for " + session.name) { grab() }
                                    if (gestures) Text("Show your palm, then close your fist.")
                                    Row {
                                        TextButton({
                                            store.selection?.let { if (it !in store.shelf) store.shelf.add(it) }
                                            page = 2
                                        }) { Text("Add to Shelf") }
                                        TextButton({
                                            store.selection = null
                                            session.status = if (session.connected) "Ready with " + session.name else "Choose a device or try a practice catch"
                                        }) { Text("Clear") }
                                    }
                                }
                                if (store.preparing) LinearProgressIndicator(Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ActionTile(Icons.Outlined.FolderOpen, "Files", Modifier.weight(1f)) { picker.launch(arrayOf("*/*")) }
                                    ActionTile(Icons.Outlined.Link, "Link or text", Modifier.weight(1f)) { textDialog = true }
                                }
                                ActionTile(Icons.Outlined.PlayCircle, "YouTube moment", Modifier.fillMaxWidth()) {
                                    gestures = false
                                    screen(true)
                                }
                                ActionTile(Icons.Outlined.Phonelink,
                                    if (GrabService.active) "Stop system gestures" else "Gestures over other apps",
                                    Modifier.fillMaxWidth()) { gestures = false; screen(false) }
                                if (active != null) TextButton(startPractice) { Text("Practice a catch") }
                            }
                        }
                        Surface(shape = RoundedCornerShape(20.dp)) {
                            Column {
                                Preference(Icons.Outlined.PanTool, "Hand gestures", gestures) { enabled ->
                                    if (enabled) camera.launch(Manifest.permission.CAMERA) else gestures = false
                                }
                                if (gestures) Text(if (sensing) "Camera active • Tap controls also work" else "Camera waits for a selection or offer",
                                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outline.copy(.22f))
                                Preference(Icons.Outlined.Waves, "Reduce motion", relaxed) {
                                    relaxed = it
                                    prefs.edit().putBoolean("reduced", it).apply()
                                }
                            }
                        }
                    }
                    1 -> {
                        Surface(shape = RoundedCornerShape(22.dp)) {
                            Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Smartphone, null, Modifier.size(36.dp), colors.primary)
                                Column(Modifier.padding(start = 14.dp)) {
                                    Text("THIS PHONE", fontSize = 11.sp, color = colors.primary, letterSpacing = 1.sp)
                                    Text(session.localName, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (session.connected) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Direct Wi-Fi", Modifier.weight(1f))
                                Switch(session.directEnabled, session::setDirect, enabled = session.exchange == null)
                            }
                            Text("Use encrypted local Wi-Fi for large files when available. Nearby stays connected.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (Build.VERSION.SDK_INT >= 28 &&
                            ctx.getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted) {
                            Text("Android restricts AirXfer in the background. Check battery settings for this app.")
                            TextButton({ runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + ctx.packageName))) } }) { Text("App settings") }
                        }
                        if (!session.busy) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Prioritize speed", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                                Switch(session.prioritizeSpeed, { session.prioritizeSpeed = it })
                            }
                            if (session.prioritizeSpeed) Text("May interrupt internet access. Enable on both phones before pairing.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        when {
                            session.digits.isNotEmpty() -> {
                                Text(session.name)
                                Text(session.digits, Modifier.fillMaxWidth().background(colors.secondaryContainer,
                                    RoundedCornerShape(22.dp)).padding(16.dp), fontSize = 38.sp, letterSpacing = 5.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = colors.onSecondaryContainer)
                                Text("Confirm only if both phones show this code.")
                                MainButton("Codes match") { session.verify() }
                            }
                            session.connected -> {
                                MainButton("Share with " + session.name) { page = 0 }
                                if (session.remoteKey !in session.saved) {
                                    OutlinedButton({ session.rememberDevice() }, Modifier.fillMaxWidth()) {
                                        Text("Trust this device")
                                    }
                                    Text("Tap Trust on both phones to reconnect without comparing codes next time.")
                                } else Text("Trusted • " + session.remoteKey.take(8))
                            }
                            session.reconnecting -> {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(if (session.readyKey != null) "Nearby Ready • Waiting for your trusted phone" else "Tap Reconnect on the other phone too.")
                            }
                            session.peer.isEmpty() && session.scanning -> {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text("Open Devices on both phones. Select the other phone on one side only.")
                                session.devices.forEach { (id, name) ->
                                    OutlinedButton({ session.select(id) }, Modifier.fillMaxWidth()) { Text(name) }
                                }
                            }
                            !session.scanning && !session.reconnecting -> MainButton("Search nearby") { find(null) }
                        }
                        if (session.connected || session.scanning || session.reconnecting) TextButton({ gestures = false; session.end() }) { Text("End session") }
                        if (session.saved.isNotEmpty()) {
                            Text("Trusted devices", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                            session.saved.toList().sortedByDescending { it.first == session.readyKey }.forEach { (key, label) ->
                                androidx.compose.runtime.key(key) {
                                    var rename by remember { mutableStateOf(false) }
                                    var draft by remember(label) { mutableStateOf(label) }
                                    var confirm by remember { mutableStateOf(false) }
                                    Surface(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp)) {
                                            Text(label, fontWeight = FontWeight.Medium)
                                            Text("Key • " + key.take(8), style = MaterialTheme.typography.bodySmall)
                                            if (!session.connected && !session.scanning && !session.reconnecting) {
                                                Button({ find(key) }, Modifier.fillMaxWidth()) { Text("Reconnect") }
                                            }
                                            if (!session.busy || session.remoteKey == key || session.readyKey == key) {
                                                TextButton({
                                                    if (session.readyKey == key) session.setReady(null)
                                                    else {
                                                        session.setReady(key)
                                                        if (!session.busy) find(key)
                                                    }
                                                }) { Text(if (session.readyKey == key) "Turn off Nearby Ready" else "Enable Nearby Ready") }
                                            }
                                            if (key != session.remoteKey) Text(session.lastSeen(key), style = MaterialTheme.typography.bodySmall)
                                            Row {
                                                TextButton({ draft = label; rename = true }) { Text("Rename") }
                                                TextButton({ confirm = true }) { Text("Forget") }
                                            }
                                        }
                                    }
                                    if (rename) AlertDialog(onDismissRequest = { rename = false },
                                        title = { Text("Device name") },
                                        text = { OutlinedTextField(draft, { draft = it.take(32) }, singleLine = true,
                                            label = { Text("Name on this phone") }) },
                                        confirmButton = { TextButton({ session.rename(key, draft); rename = false },
                                            enabled = draft.isNotBlank()) { Text("Save") } },
                                        dismissButton = { TextButton({ rename = false }) { Text("Cancel") } })
                                    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
                                        title = { Text("Forget $label?") },
                                        text = { Text("This removes the saved key on this phone and ends any connection to this device. Compare codes to pair again.") },
                                        confirmButton = { TextButton({ confirm = false; session.forget(key) }) { Text("Forget device") } },
                                        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
                                }
                            }
                            Text("Enable Nearby Ready on both phones to connect automatically on launch and stay available in the background. You still choose what to catch.")
                        } else if (!session.connected) Text("Compare codes first. Save only phones you recognize.")
                    }
                    else -> {
                        val list = if (page == 2) store.shelf else store.history
                        Text(if (page == 2) "Saved for this session" else "Received this session")
                        if (list.isEmpty()) EmptyCollection(page == 2) { page = 0 }
                        list.toList().forEach { entry ->
                            Surface(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(entry.title, fontWeight = FontWeight.Medium)
                                    if (entry.kind == Kind.LINK || entry.kind == Kind.TEXT) {
                                        val detail by produceState("", entry) {
                                            value = withContext(Dispatchers.IO) {
                                                runCatching { entry.items.first().file.readText().take(220) }.getOrDefault("")
                                            }
                                        }
                                        Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    }
                                    Row {
                                        TextButton({ returnPage = page; preview = entry; page = 0 }) { Text("View") }
                                        TextButton({ store.selection = entry; preview = null; page = 0 }) { Text("Use") }
                                        TextButton({ list.remove(entry) }) { Text("Remove") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (textDialog) AlertDialog(onDismissRequest = { textDialog = false }, title = { Text("Share a link or text") },
            text = { OutlinedTextField(notes, { notes = it }, placeholder = { Text("Paste here") }) },
            confirmButton = { TextButton({ store.load(emptyList(), notes); notes = ""; textDialog = false },
                enabled = notes.isNotBlank()) { Text("Prepare") } },
            dismissButton = { TextButton({ textDialog = false }) { Text("Cancel") } })
    }
}

@Composable
private fun MainButton(label: String, action: () -> Unit) {
    Button(action, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = RoundedCornerShape(18.dp)) { Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun LinkEditor(selection: Selection, onEdit: () -> Unit, update: (String) -> Unit) {
    val text by produceState("", selection) {
        value = withContext(Dispatchers.IO) { runCatching { selection.items.first().file.readText() }.getOrDefault("") }
    }
    var changing by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf("") }
    Surface(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(text, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            val embedded = remember(text) { Moment.fromText(text) }
            if (embedded != null && webLink(text) == null) {
                TextButton({ onEdit(); update(embedded) }) { Text("Use YouTube link only") }
            }
            Moment.start(text)?.let { Text("Starts at " + Moment.format(it), color = MaterialTheme.colorScheme.primary) }
            if (LinkTools.video(text)) {
                TextButton({ onEdit(); time = Moment.start(text)?.let { Moment.format(it) }.orEmpty(); changing = true }) { Text("Set YouTube start time") }
                if (changing) {
                    val url = LinkTools.at(text, time)
                    fun applyTime() {
                        if (url != null) {
                            changing = false
                            update(url)
                        }
                    }
                    AlertDialog(onDismissRequest = { changing = false }, title = { Text("Start video at") },
                        text = {
                            OutlinedTextField(time, { time = it.take(10) }, singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { applyTime() }),
                                isError = time.isNotEmpty() && url == null,
                                label = { Text("m:ss or h:mm:ss") }, placeholder = { Text("4:32") })
                        },
                        confirmButton = { Button({ applyTime() }, enabled = url != null) { Text("Apply time") } },
                        dismissButton = { TextButton({ changing = false }) { Text("Cancel") } })
                }
            }
        }
    }
}

@Composable
private fun Review(selection: Selection) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf<Item?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val item = saving
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || item == null || uri == null) {
            saving = null
        } else scope.launch {
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    require(uri.scheme == "content")
                    item.file.inputStream().use { input ->
                        requireNotNull(context.contentResolver.openOutputStream(uri, "w")).use { output ->
                            input.copyTo(output, 65536)
                        }
                    }
                }.isSuccess
            }
            saving = null
            Toast.makeText(context, if (copied) "Copy saved" else "Could not save copy", Toast.LENGTH_SHORT).show()
        }
    }
    fun open(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "No compatible app", Toast.LENGTH_SHORT).show()
        }
    }
    if (selection.kind == Kind.TEXT || selection.kind == Kind.LINK) {
        val text by produceState("", selection) {
            value = withContext(Dispatchers.IO) { runCatching { selection.items.first().file.readText() }.getOrDefault("") }
        }
        var expanded by remember(selection) { mutableStateOf(false) }
        androidx.compose.foundation.text.selection.SelectionContainer { Text(if (expanded) text else text.take(4096)) }
        if (text.length > 4096) TextButton({ expanded = !expanded }) { Text(if (expanded) "Show less" else "Show all") }
        val clipboard = LocalClipboardManager.current
        TextButton({
            clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
        }, enabled = text.isNotBlank()) { Text(if (selection.kind == Kind.LINK) "Copy link" else "Copy full text") }
        webLink(text)?.let { url ->
            val seconds = Moment.start(url)
            val label = if (seconds != null) "Open YouTube at " + Moment.format(seconds) else "Open " + Uri.parse(url).host
            MainButton(label) {
                if (seconds != null) context.openMoment(url)
                else open(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
            }
        }
    } else selection.items.forEach { item ->
        OutlinedButton({
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", item.file)
            open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }) { Text("Open " + item.name) }
        TextButton(enabled = saving == null, onClick = {
            saving = item
            save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = item.mime
                putExtra(Intent.EXTRA_TITLE, item.name)
            })
        }) { Text(if (saving == item) "Saving…" else "Save copy") }
    }
}
