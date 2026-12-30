package com.airtransfer.app.v3

import android.content.Intent
import android.os.*
import kotlinx.coroutines.launch
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import com.airtransfer.app.MainActivity

class QuickPanel : ComponentActivity() {
    private val store by viewModels<ContentStore>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(.42f)
        if (Build.VERSION.SDK_INT >= 31) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = 48 }
        }
        setContent {
            val session = store.nearby
            var access by remember { mutableStateOf(false) }
            var gestures by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            fun start(key: String?) {
                scope.launch {
                    if (connectionIssue() != null) access = true
                    else if (key != null) session.reconnect(key) else session.scan()
                }
            }
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xff9bdfff))) {
                Box(Modifier.fillMaxSize().clickable { finish() }, contentAlignment = Alignment.Center) {
                    Surface(contentColor = Color.White, shape = RoundedCornerShape(32.dp), color = Color(0xed202838),
                        modifier = Modifier.padding(20.dp).widthIn(max = 400.dp).fillMaxWidth().fillMaxHeight(.72f).clickable(enabled = true) {}) {
                        Column(Modifier.padding(horizontal = 22.dp, vertical = 18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(painterResource(com.airtransfer.app.R.drawable.ic_air), null, Modifier.size(30.dp), Color(0xff70e4ff))
                                Text("  AirXfer", Modifier.weight(1f), fontSize = 24.sp, color = Color.White)
                                Switch(session.busy, { if (it) start(null) else session.end() })
                            }
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(session.status, color = Color(0xffc4d4ed))
                                session.live?.let {
                                    LinearProgressIndicator({ session.progress }, Modifier.fillMaxWidth())
                                    Text("${(session.progress * 100).toInt()}% • ${session.route}")
                                    Text(it.live())
                                }
                                if (session.canContinue) Button({ session.resumeTransfer() }) { Text("Resume transfer") }
                                if (session.canPause) Row {
                                    TextButton({ session.pauseTransfer() }) { Text("Pause") }
                                    TextButton({ session.cancel() }) { Text("Cancel transfer") }
                                }
                                when {
                                    session.digits.isNotBlank() -> {
                                        Text(session.digits, fontSize = 32.sp)
                                        Text("Confirm only if both phones show this code.")
                                        Button({ session.verify() }) { Text("Codes match") }
                                    }
                                    session.exchange?.phase == Phase.WAITING -> {
                                        Text("Incoming ${session.exchange?.ref?.kind?.name?.lowercase()} • ${android.text.format.Formatter.formatFileSize(this@QuickPanel, session.exchange?.ref?.size ?: 0L)} • ${session.name}")
                                        Row {
                                            Button({ session.catchOffer() }) { Text("Catch") }
                                            TextButton({ session.cancel() }) { Text("Decline") }
                                        }
                                    }
                                    session.connected -> {
                                        if (session.remoteKey !in session.saved)
                                            TextButton({ session.rememberDevice() }) { Text("Trust this device") }
                                        if (session.remoteKey in session.saved) TextButton({
                                            session.setReady(if (session.readyKey == null) session.remoteKey else null)
                                        }) { Text(if (session.readyKey == null) "Enable Nearby Ready" else "Turn off Nearby Ready") }
                                        TextButton({ session.end() }) { Text("End session") }
                                    }
                                    session.busy -> session.devices.forEach { (id, label) ->
                                        TextButton({ session.select(id) }) { Text(label) }
                                    }
                                    else -> {
                                        if (session.saved.isNotEmpty()) Text("Trusted devices", color = Color(0xffd0def2), style = MaterialTheme.typography.labelLarge)
                                        session.saved.forEach { (key, label) ->
                                            TextButton({ start(key) }) { Text("$label  •  ${key.take(8)}") }
                                        }
                                        Button({ start(null) }, Modifier.fillMaxWidth()) { Text("Search nearby") }
                                    }
                                }
                                OutlinedButton({ gestures = true }, Modifier.fillMaxWidth()) { Text("Hand gestures") }
                                TextButton({ access = true }) { Text("Permissions and radios") }
                            }
                            FilledTonalButton({
                                startActivity(Intent(this@QuickPanel, MainActivity::class.java))
                                finish()
                            }, Modifier.fillMaxWidth()) { Text("Open AirXfer") }
                        }
                    }
                }
                if (access) AccessPanel { access = false }
                if (gestures) OverlaySetup(store, false) { gestures = false }
            }
        }
    }
}
