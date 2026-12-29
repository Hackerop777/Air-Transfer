package com.airtransfer.app.v3

/** A short pull inward, then a single expanding front that reaches the farthest corner. */
internal fun revealRadius(progress: Float, ring: Float, corner: Float): Float {
    val t = progress.coerceIn(0f, 1f)
    val turn = .09f
    val minimum = .856f * ring
    if (t < turn) {
        val remaining = 1f - t / turn
        return minimum + (ring - minimum) * remaining * remaining
    }
    val remaining = (1f - t) / (1f - turn)
    return corner - (corner - minimum) * remaining * remaining
}

internal fun revealReady(arrival: Boolean, hasReceipt: Boolean, photo: Boolean, decoded: Boolean) =
    arrival && hasReceipt && (!photo || decoded)
