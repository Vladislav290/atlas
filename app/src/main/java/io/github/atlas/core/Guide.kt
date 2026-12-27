package io.github.atlas.core

import kotlin.math.max

/** Everything the driving screen shows at one moment. */
data class Nav(
    val next: Step, val toNext: Double, val after: Step?, val left: Double, val seconds: Double, val at: At, val course: Float,
    val say: String? = null, val turn: Boolean = false, val stray: Boolean = false, val arrived: Boolean = false,
    /** Metres driven along the line, the limit here, and whether we are clearly above it. */
    val done: Double = 0.0, val limit: Int? = null, val fast: Boolean = false,
)

/** Follows a route: where on the line we are, what comes next, when to speak. Knows nothing about Android. */
class Guide(val route: Route) {
    private val line = route.line
    private val run = DoubleArray(line.size).also { for (i in 1 until line.size) it[i] = it[i - 1] + Geo.metres(line[i - 1], line[i]) }
    private val said = HashSet<Int>()
    private var done = -1.0
    private var strays = 0
    val total get() = run.last()

    private class Hit(val off: Double, val done: Double, val at: At, val seg: Int)

    private fun nearest(p: At, from: Double, to: Double): Hit? {
        var best: Hit? = null
        for (i in 0 until line.size - 1) {
            if (run[i + 1] < from) continue
            if (run[i] > to) break
            val (q, t) = Geo.onto(p, line[i], line[i + 1]); val d = Geo.metres(p, q)
            if (best == null || d < best.off) best = Hit(d, run[i] + (run[i + 1] - run[i]) * t, q, i)
        }
        return best
    }

    fun on(h: Here): Nav {
        val allowed = max(if (route.ride == Ride.CAR) 45.0 else 30.0, h.acc * 1.4)
        // Look only a little ahead: roads that cross or run back beside themselves must not make us jump
        var hit = if (done < 0) nearest(h.at, 0.0, total)!! else nearest(h.at, done - 60, done + max(300.0, h.speed * 15.0)) ?: nearest(h.at, 0.0, total)!!
        if (hit.off > allowed) {
            strays++
            if (strays >= 3) nearest(h.at, 0.0, total)?.takeIf { it.off <= allowed }?.let { hit = it; strays = 0 }
        } else strays = 0
        if (hit.off <= allowed || done < 0) done = hit.done

        val n = route.steps.indexOfFirst { run[it.begin] > done + 4 }.let { if (it < 0) route.steps.lastIndex else it }
        val next = route.steps[n]; val to = (run[next.begin] - done).coerceAtLeast(0.0); val left = total - done
        val now = route.steps[(n - 1).coerceAtLeast(0)]; val len = run[now.end] - run[now.begin]
        val seconds = route.steps.drop(n).sumOf { it.seconds } + if (len > 0) now.seconds * (to / len).coerceIn(0.0, 1.0) else 0.0
        val arrived = left < (if (route.ride == Ride.CAR) 25.0 else 12.0)
        val course = Geo.bearing(line[hit.seg], line[hit.seg + 1])
        return Nav(next, to, route.steps.getOrNull(n + 1), left, seconds, if (strays == 0) hit.at else h.at, if (strays == 0) course else h.course ?: course, stray = strays >= 3, arrived = arrived, done = done).let {
            if (strays > 0) it else speak(it, n, h.speed)
        }
    }

    /** How many stops on the way lie behind. */
    fun passed(v: Nav) = route.stops.count { run[it] <= v.done + 30 }

    private fun speak(v: Nav, n: Int, speed: Float): Nav {
        if (v.arrived) return if (said.add(-2)) v.copy(say = tr("Вы на месте", "You have arrived"), turn = true) else v
        val car = route.ride == Ride.CAR
        val near = max(if (car) 40.0 else 15.0, speed * 6.0); val far = max(if (car) 250.0 else 60.0, speed * 24.0)
        val first = said.add(-1)
        // The end is announced ahead, and then once more when it is really reached
        if (v.next.end4) return if (v.toNext <= far && said.add(n * 2)) v.copy(say = tr("Через ", "In ") + Say.spoken(v.toNext) + tr(" вы будете на месте", " you will arrive")) else v
        val soon = v.after?.takeIf { !it.end4 && v.next.metres < 90 && v.next.type !in 1..6 }
        return when {
            v.toNext <= near && said.add(n * 2 + 1) -> { said.add(n * 2); v.copy(say = v.next.text + if (soon != null) tr(" Затем ", " Then ") + low(soon.text) else "", turn = true) }
            v.toNext <= far && v.toNext > near && said.add(n * 2) -> v.copy(say = ahead(v.toNext, v.next.text))
            first -> v.copy(say = if (v.toNext > far) ahead(v.toNext, v.next.text) else null)
            else -> v
        }
    }

    companion object {
        private fun low(s: String) = s.replaceFirstChar { it.lowercase() }
        fun ahead(m: Double, text: String) = tr("Через ", "In ") + Say.spoken(m) + tr(" ", ", ") + low(text)
    }
}