package com.airtransfer.app.v3

import java.util.Locale

/** Receiver measures from Catch through digest verification. Sender includes the receipt round trip. */
data class TransferStats(val bytes: Long, val total: Long, val nanos: Long, val received: Boolean, val offset: Long = 0) {
    val seconds get() = nanos / 1e9
    val rate get() = if (nanos <= 0) 0.0 else (bytes - offset) / seconds / 1048576
    val remaining get() = if (rate <= 0 || bytes >= total) null
        else kotlin.math.ceil((total - bytes) / 1048576.0 / rate).toLong()

    fun summary(): String {
        val duration = if (seconds < 1) "%.0f ms".format(Locale.US, seconds * 1000)
            else "%.2f s".format(Locale.US, seconds)
        val size = if (bytes < 1048576) "$bytes B" else "%.2f MiB".format(Locale.US, bytes / 1048576.0)
        return if (offset > 0) "Resumed • $size • $duration • " + speed() else if (bytes < 65536) "$size  •  $duration" else "$size  •  $duration  •  " + speed()
    }

    fun speed() = "%.2f MiB/s".format(Locale.US, rate)
    fun live() = when {
        bytes >= total -> if (received) "Verifying…" else "Waiting for receipt…"
        nanos < 200000000L || bytes == 0L -> "Starting…"
        else -> speed() + "  •  ~" + remaining + " s left"
    }
}

internal enum class DeadlineAction { WAIT, QUERY, TIMEOUT, UNCONFIRMED }

internal class TransferDeadline(private val phase: Phase) {
    private var queried = false

    fun check(idleMs: Long, allBytes: Boolean): DeadlineAction {
        val offer = phase == Phase.WAITING || phase == Phase.OFFERED
        val awaitingReceipt = phase == Phase.SENDING && allBytes
        return when {
            awaitingReceipt && idleMs >= 60_000 -> DeadlineAction.UNCONFIRMED
            idleMs >= 60_000 || (offer && idleMs >= 15_000) -> DeadlineAction.TIMEOUT
            awaitingReceipt && idleMs >= 10_000 && !queried -> {
                queried = true
                DeadlineAction.QUERY
            }
            else -> DeadlineAction.WAIT
        }
    }
}
