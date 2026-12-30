package com.airtransfer.app.v3

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun HeldCard(bitmap: Bitmap?, name: String, sending: Boolean, progress: Float, reduced: Boolean, details: String, pause: (() -> Unit)?, refresh: (() -> Unit)?, cancel: () -> Unit) {
    val shrink = remember { Animatable(if (reduced) .48f else 1f) }
    val conceal = remember { Animatable(if (reduced || bitmap == null) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduced) {
            shrink.animateTo(.48f, tween(430))
            delay(160)
            conceal.animateTo(1f, tween(240))
        }
    }
    BackHandler { cancel() }
    Box(Modifier.fillMaxSize().background(Color(0xFF09142E))) {
        AirField(reduced || sending, Modifier.matchParentSize().alpha(.5f))
        val short = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 62.dp).verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = if (short) 4.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 14.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (sending) "SENDING" else "IN YOUR HAND", color = Color(0xFFABEAFF), letterSpacing = 2.sp)
            Text(name, color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center)
            Box(Modifier.widthIn(max = if (short) 112.dp else 310.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                Water(Modifier.fillMaxSize(), true, 0, null, reduced || sending, true, stage = true)
                Box(Modifier.fillMaxSize(.82f).scale(shrink.value)
                    .clip(RoundedCornerShape((46 * conceal.value + 4).toInt()))
                    .background(Color(0xFF12234C)), contentAlignment = Alignment.Center) {
                    if (bitmap != null && conceal.value < 1f) Image(bitmap.asImageBitmap(), null,
                        Modifier.fillMaxSize().alpha(1f - conceal.value), contentScale = ContentScale.Fit)
                }
                Icon(Icons.Outlined.Lock, "Private handoff", Modifier.size(38.dp).alpha(conceal.value), tint = Color.White)
            }
            if (sending) {
                LinearProgressIndicator({ progress }, Modifier.fillMaxWidth(.75f))
                Text("${(progress * 100).toInt()}%  •  $details", color = Color.White, textAlign = TextAlign.Center)
            } else Text("Open your hand over the other phone", color = Color.White, textAlign = TextAlign.Center)
        }
        Row(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 8.dp)) {
            if (pause != null) OutlinedButton(pause) { Text("Pause", color = Color.White) }
            if (refresh != null) OutlinedButton(refresh) { Text("Refresh link", color = Color.White) }
            OutlinedButton(cancel) {
            Text("Cancel", color = Color.White) }
        }
    }
}
