package com.airtransfer.app.v3

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.*

internal fun airPalette(night: Boolean) = if (night) darkColorScheme(
    background = Color(0xFF090F20), onBackground = Color(0xFFF1F5FF),
    surface = Color(0xFF141E35), onSurface = Color(0xFFF1F5FF),
    onSurfaceVariant = Color(0xFFB6C4DF), primary = Color(0xFF9DC6FF),
    onPrimary = Color(0xFF052454), secondaryContainer = Color(0xFF253E68),
    onSecondaryContainer = Color(0xFFC6E1FF), outline = Color(0xFF647698)
) else lightColorScheme(
    background = Color(0xFFF1F5FC), onBackground = Color(0xFF101C38),
    surface = Color.White, onSurface = Color(0xFF101C38),
    onSurfaceVariant = Color(0xFF465978), primary = Color(0xFF224FD1),
    onPrimary = Color.White, secondaryContainer = Color(0xFFDAE7FF),
    onSecondaryContainer = Color(0xFF123FAE), outline = Color(0xFF8192B2)
)

// Draw the curves in the draw phase. The entrance settles, so Home consumes no idle animation frames.
@Composable
internal fun AirField(reduced: Boolean, modifier: Modifier = Modifier) {
    val entrance = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) entrance.snapTo(1f) else entrance.animateTo(1f, tween(1050))
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val t = entrance.value
        drawRect(Brush.linearGradient(listOf(Color(0xFF101E49), Color(0xFF1647AB), Color(0xFF402D99))))
        drawRect(Brush.radialGradient(listOf(Color(0x9924E5FF), Color.Transparent),
            Offset(.76f*w, .50f*h), h*.86f))
        val path = Path()
        val lines = Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFF61DEFF),
            Color.White, Color(0xFFAAADFF)))
        repeat(26) { i ->
            val u = i / 25f
            path.reset()
            path.moveTo(0f, h*(.77f + .38f*u))
            path.cubicTo(w*.45f, h*(1.3f-u*.6f), w*.66f, h*(.08f + u*.76f + .4f*(1-t)), w, h*(.46f + .35f*u))
            drawPath(path, lines, alpha = .12f + .36f*u, style = Stroke(.65.dp.toPx()))
        }
        drawRect(Brush.horizontalGradient(listOf(Color(0x99102450), Color.Transparent)))
    }
}

@Composable
internal fun Portal(connected: Boolean, reduced: Boolean, practice: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 158.dp)) {
        AirField(reduced, Modifier.matchParentSize())
        Box(Modifier.align(Alignment.CenterEnd).fillMaxWidth(.39f).wrapContentWidth().widthIn(max = 168.dp).fillMaxWidth().aspectRatio(1f)) {
            Water(Modifier.fillMaxSize(), true, 0, null, reduced, true)
            Icon(Icons.Outlined.NearMe, null, Modifier.align(Alignment.Center).size(30.dp), Color.White)
        }
        Column(Modifier.fillMaxWidth(.65f).padding(start = 18.dp, top = 16.dp, bottom = 10.dp)) {
            Text(if (connected) "PAIRED" else "AIR GESTURES", fontSize = 11.sp,
                letterSpacing = 1.6.sp, color = Color(0xFFBDEBFF), fontWeight = FontWeight.Bold)
            Text(if (connected) "Ready to\nshare" else "Grab. Move.\nRelease.", color = Color.White,
                fontSize = 25.sp, lineHeight = 28.sp, letterSpacing = (-.7).sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(5.dp))
            TextButton(practice, contentPadding = PaddingValues(horizontal = 10.dp),
                colors = ButtonDefaults.textButtonColors(containerColor = Color(0x33142456), contentColor = Color.White)) {
                Text("Practice a catch", fontSize = 13.sp)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun ActionTile(icon: ImageVector, title: String, modifier: Modifier, action: () -> Unit) {
    Surface(onClick = action, modifier = modifier, shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp)
        }
    }
}

@Composable
internal fun Preference(icon: ImageVector, title: String, enabled: Boolean, change: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = change)
            .padding(horizontal = 16.dp, vertical = 5.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(title, Modifier.padding(horizontal = 12.dp).weight(1f))
        Switch(enabled, null)
    }
}

@Composable
internal fun EmptyCollection(shelf: Boolean, onHome: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(92.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(32.dp)),
            contentAlignment = Alignment.Center) {
            Icon(if (shelf) Icons.Outlined.Layers else Icons.Outlined.History, null,
                Modifier.size(44.dp), MaterialTheme.colorScheme.primary)
        }
        Text(if (shelf) "Keep items ready" else "No transfers yet", fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
        Text(if (shelf) "Choose a file or link on Home, then tap Add to Shelf to use it again during this session."
            else "Items you receive during this session will appear here. Save a copy to keep a file.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        FilledTonalButton(onHome) { Text(if (shelf) "Choose an item" else "Go to Home") }
    }
}
