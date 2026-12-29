package com.airtransfer.app.v3

import android.graphics.*

// A local practice scene gives the wave a visible texture without accessing personal photos.
fun lake(): Bitmap {
    val bitmap = Bitmap.createBitmap(960, 640, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    brush.shader = LinearGradient(0f, 0f, 0f, 640f, intArrayOf(0xff254374.toInt(),
        0xff97ceea.toInt(), 0xffffdcaf.toInt(), 0xff468aaa.toInt(), 0xff102b48.toInt()),
        floatArrayOf(0f, .32f, .54f, .57f, 1f), Shader.TileMode.CLAMP)
    canvas.drawPaint(brush)
    brush.shader = null
    brush.color = 0xffffefd1.toInt()
    canvas.drawCircle(560f, 238f, 68f, brush)
    for (layer in 0..2) {
        val path = Path().apply {
            moveTo(0f, 360f)
            for (x in 0..960 step 3) {
                val y = 246 + layer * 43 + 47 * kotlin.math.sin(x * .009 + layer) +
                    10 * kotlin.math.sin(x * .04) - kotlin.math.abs(x - 480) * .14
                lineTo(x.toFloat(), y.toFloat())
            }
            lineTo(960f, 360f)
            close()
        }
        brush.color = intArrayOf(0xff658eaa.toInt(), 0xff365f80.toInt(), 0xff173f5d.toInt())[layer]
        canvas.drawPath(path, brush)
    }
    val random = java.util.Random(37)
    repeat(230) {
        val y = 365f + random.nextFloat() * 275f
        val x = 560f + (random.nextFloat() - .5f) * (y - 250f)
        brush.color = 0x55ffedcf
        brush.strokeWidth = 1 + random.nextFloat() * 3f
        canvas.drawLine(x, y, x + random.nextFloat() * 38, y, brush)
    }
    return bitmap
}
