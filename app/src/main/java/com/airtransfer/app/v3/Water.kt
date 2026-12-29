package com.airtransfer.app.v3

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.*

@RequiresApi(33)
private class WaterLens {
    private val lens = RuntimeShader("""
        uniform shader image;
        uniform float2 center;
        uniform float radius;
        uniform float spread;
        uniform float force;
        half4 main(float2 point) {
            float2 delta = point - center;
            float dist = length(delta);
            float x = (dist-radius)/spread;
            float envelope = exp(-x*x*0.55);
            float wave = sin(x*5.0)*envelope*force;
            float2 uv = point + delta/max(1.0,dist)*wave*spread*0.28;
            half4 color = image.eval(uv);
            float glint = cos(x*5.0)*envelope*force;
            color.rgb += half3(0.14,0.18,0.21)*half(glint)*color.a;
            return color;
        }
    """)
    fun paint(image: BitmapShader, center: Offset, radius: Float, spread: Float, force: Float): Shader {
        lens.setInputShader("image", image)
        lens.setFloatUniform("center", center.x, center.y)
        lens.setFloatUniform("radius", radius)
        lens.setFloatUniform("spread", spread)
        lens.setFloatUniform("force", force)
        return lens
    }
}

@Composable
fun Water(modifier: Modifier, ring: Boolean, pulse: Int, image: Bitmap?, reduced: Boolean, dark: Boolean, stage: Boolean = false, fit: Boolean = false, overApps: Boolean = false) {
    val appear = remember { Animatable(if (ring && reduced) 1f else 0f) }
    val arc = remember { Animatable(0f) }
    LaunchedEffect(ring, reduced) {
        if (!ring || reduced) {
            appear.snapTo(if (ring) 1f else 0f)
            arc.snapTo(0f)
        } else {
            appear.animateTo(1f, tween(240, easing = LinearOutSlowInEasing))
            if (stage) arc.animateTo(360f, infiniteRepeatable(tween(3000, easing = LinearEasing)))
        }
    }
    val entry = remember { pulse }
    // Start at the ring on the first drawn frame, before effects have a chance to run.
    val wave = remember(pulse, reduced) { Animatable(if (pulse > entry && !reduced) 0f else 1f) }
    LaunchedEffect(wave) {
        if (wave.value == 0f) wave.animateTo(1f, tween(760, easing = LinearEasing))
    }
    val lens = remember(reduced, stage) {
        if (stage && !reduced && Build.VERSION.SDK_INT >= 33) runCatching { WaterLens() }.getOrNull() else null
    }
    val texture = remember(image) { image?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) } }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
    val matrix = remember { Matrix() }
    Canvas(modifier) {
        val t = wave.value
        val r = size.minDimension * (if (stage) .213f else .295f)
        val max = center.getDistance()
        val radius = revealRadius(t, r, max)
        val blue = if (dark) Color(0xFF8CEBFF) else Color(0xFF358EB4)
        if (texture != null && image != null && (!ring || stage)) {
            val scale = if (fit) minOf(size.width / image.width, size.height / image.height)
                else maxOf(size.width / image.width, size.height / image.height)
            matrix.setScale(scale, scale)
            matrix.postTranslate(center.x - image.width * scale / 2, center.y - image.height * scale / 2)
            texture.setLocalMatrix(matrix)
            val canvas = drawContext.canvas.nativeCanvas
            paint.shader = if (Build.VERSION.SDK_INT >= 33 && lens != null && t < 1 && canvas.isHardwareAccelerated)
                lens.paint(texture, center, radius, 25.dp.toPx(), 1f - t) else texture
            canvas.save()
            if (fit) {
                val dx = image.width * scale / 2
                val dy = image.height * scale / 2
                canvas.clipRect(center.x - dx, center.y - dy, center.x + dx, center.y + dy)
            }
            canvas.drawCircle(center.x, center.y, radius, paint)
            canvas.restore()
        }
        if (t < 1f) {
            repeat(3) { index ->
                val a = (1f - t) / (index + 1)
                val crest = radius - index * (12 + 34*t).dp.toPx()
                if (crest > 0) {
                    if (overApps) drawCircle(Color.Black.copy(alpha = a * .36f), crest, style = Stroke(5.dp.toPx()))
                    drawCircle((if (index == 1) Color(0xFF9383FF) else blue).copy(alpha = a * .32f), crest, style = Stroke(12.dp.toPx()))
                    drawCircle(Color.White.copy(alpha = a), crest, style = Stroke(2.dp.toPx()))
                }
            }
        }
        val alpha = if (t < 1f) 0f else appear.value
        val sizeR = r * (.60f + .40f * alpha + .022f * sin(arc.value * PI.toFloat() / 180f))
        if (alpha > 0) {
            if (overApps) {
                // Keep a clear inner edge even over white pages. The centre remains transparent.
                for (i in 9 downTo 1) {
                    drawCircle(Color(0xFF041525).copy(alpha = .12f * alpha), sizeR,
                        style = Stroke((8 + i * 2).dp.toPx()))
                }
                drawCircle(Color(0xFF123144).copy(alpha = .8f * alpha), sizeR, style = Stroke(8.dp.toPx()))
            }
            val width = minOf(5.dp.toPx(), sizeR * .085f)
            val cyan = Color(0xFF64EFFF)
            val violet = Color(0xFFAE9AFF)
            val spectrum = Brush.sweepGradient(listOf(cyan, Color.White, violet, cyan), center)
            for (i in 6 downTo 1) {
                drawCircle(spectrum, sizeR, alpha = alpha * (.05f + .19f / i), style = Stroke(width * (1f + i)))
            }
            drawCircle(spectrum, sizeR, alpha = alpha, style = Stroke(width * 1.45f))
            drawCircle(Color.White.copy(alpha = alpha), sizeR, style = Stroke(width * .78f))
            if (stage && !reduced) {
                repeat(2) { i ->
                    val orbit = sizeR + width * 2.4f
                    drawArc(if (i == 0) cyan else violet, arc.value + i * 180f, 58f, false,
                        center - Offset(orbit, orbit), androidx.compose.ui.geometry.Size(orbit*2, orbit*2),
                        alpha = alpha * .9f, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        } else if (!stage && image == null && t == 1f) {
            for (i in 0..3) drawCircle(blue.copy(alpha = .38f - i * .08f), r * (1f + i * .19f), style = Stroke(1.dp.toPx()))
        }
    }
}