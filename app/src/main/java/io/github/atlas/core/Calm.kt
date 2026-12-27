package io.github.atlas.core

/**
 * Tells whether the phone rests. A resting phone needs no satellites every second, and its dot need not tremble: GPS
 * wanders by some metres even on a table, and following that would redraw the map without end.
 */
class Calm {
    /** The middle of the last positions: it wanders far less than any single one. */
    private var middle: At? = null
    private var count = 0
    private var outside = 0
    private var since = 0L
    var still = false
        private set

    /** [now] in milliseconds. True once the phone has stayed around one place for a while. */
    fun on(h: Here, now: Long): Boolean {
        val m = middle
        if (m == null || h.speed > 1.2f) { start(h, now); return false }
        // One stray position says nothing, three in a row do
        if (Geo.metres(m, h.at) > maxOf(12f, h.acc * 1.2f)) { if (++outside >= 3) { start(h, now); return false } }
        else { outside = 0; count = (count + 1).coerceAtMost(30); middle = At(m.lat + (h.at.lat - m.lat) / count, m.lon + (h.at.lon - m.lon) / count) }
        if (now - since > REST) still = true
        return still
    }
    private fun start(h: Here, now: Long) { middle = h.at; count = 1; outside = 0; since = now; still = false }
    fun wake() { middle = null; still = false }

    companion object {
        const val REST = 25_000L
        /** Whether a new position is worth moving the dot and the map for. Who walks is followed closely, who stands is not made to tremble. */
        fun worth(shown: At?, to: At, acc: Float, speed: Float, trip: Boolean): Boolean = shown == null || Geo.metres(shown, to) > (if (trip) 0.7 else if (speed > 0.7f) 2.0 else maxOf(4.0, acc * 0.9))
    }
}