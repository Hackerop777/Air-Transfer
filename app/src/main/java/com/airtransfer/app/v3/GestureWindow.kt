package com.airtransfer.app.v3

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Non-interactive during short-lived gesture sessions. Never request focus or intercept touches. */
class GestureWindow(private val owner: GrabService) {
    private val windows = owner.getSystemService(WindowManager::class.java)
    private val view = ComposeView(owner).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
    }
    private var ring by mutableStateOf(false)
    private var pulse by mutableIntStateOf(0)
    private var image by mutableStateOf<Bitmap?>(null)
    private var label by mutableStateOf("")
    private var mounted = false

    fun attach() {
        check(Settings.canDrawOverlays(owner))
        val params = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            alpha = if (Build.VERSION.SDK_INT >= 31) minOf(.78f, owner.getSystemService(
                android.hardware.input.InputManager::class.java).maximumObscuringOpacityForTouch) else .85f
            title = "AirXfer gesture feedback"
        }
        val reduced = owner.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE).getBoolean("reduced", false) ||
            !android.animation.ValueAnimator.areAnimatorsEnabled()
        view.setContent {
            Box(Modifier.fillMaxSize()) {
                Water(Modifier.fillMaxSize(), ring, pulse, image, reduced, true, stage = true, fit = true, overApps = true)
                if (label.isNotEmpty()) Text(label, color = Color.White, modifier = Modifier
                    .align(Alignment.BottomCenter).padding(bottom = 98.dp, start = 24.dp, end = 24.dp)
                    .background(Color(0xFF0C2030), RoundedCornerShape(24.dp)).padding(16.dp, 10.dp))
            }
        }
        windows.addView(view, params)
        mounted = true
    }

    fun show(message: String, light: Boolean = false, wave: Boolean = false, picture: Bitmap? = null) {
        ring = light
        label = message
        image = picture
        if (wave) pulse++
    }

    fun close() {
        if (mounted) runCatching { windows.removeViewImmediate(view) }
        mounted = false
        image = null
        view.disposeComposition()
    }
}