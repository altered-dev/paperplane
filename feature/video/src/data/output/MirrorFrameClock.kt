package io.github.jqssun.airplay.renderer

/** Maps sender presentation timestamps to the local Surface clock for one decoder. */
internal class MirrorFrameClock {
    private var anchorUs = 0L
    private var anchorNs = 0L
    private var lastUs = 0L

    fun releaseAt(ptsUs: Long, nowNs: Long): Long {
        if (ptsUs <= 0) {
            anchorUs = 0
            return nowNs
        }
        val sinceAnchorUs = ptsUs - anchorUs
        val elapsedUs = (nowNs - anchorNs) / 1_000
        // Clock sync and route changes can jump by an epoch. Compare before converting to nanoseconds.
        if (anchorUs == 0L || ptsUs < lastUs ||
            sinceAnchorUs !in (elapsedUs - MAX_SKEW_US)..(elapsedUs + MAX_SKEW_US)) {
            anchorUs = ptsUs
            anchorNs = nowNs
            lastUs = ptsUs
            return nowNs
        }
        lastUs = ptsUs
        return anchorNs + sinceAnchorUs * 1_000
    }

    private companion object {
        const val MAX_SKEW_US = 250_000L
    }
}
