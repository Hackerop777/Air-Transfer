package com.airtransfer.app.v3

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

internal fun sampleFactor(width: Int, height: Int, limit: Int): Int {
    require(limit > 0)
    val side = maxOf(width, height).toLong()
    var factor = 1
    while (side > limit.toLong() * factor && factor < (1 shl 30)) factor *= 2
    return factor
}

// Called on Dispatchers.IO. Read bounds before allocating any preview pixels.
internal fun previewBitmap(file: File, limit: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val sample = sampleFactor(bounds.outWidth, bounds.outHeight, limit)
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}
