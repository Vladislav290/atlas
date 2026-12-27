package io.github.atlas.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** A running trip: feeds positions to the [Guide], speaks, knows the limits, and finds a new way when the road was left. */
class Session(
    private val scope: CoroutineScope, private val roads: Roads, private val prefs: () -> Prefs, private val say: (String) -> Unit,
    /** Told once each time the limit is clearly broken. */
    private val fast: () -> Unit = {},
    /** Time of a way with the traffic of this moment; null when nobody can tell. */
    private val live: suspend (Route) -> Live? = { null },
    /** A trip is over; [arrived] when its goal was reached. */
    private val over2: (Drive, arrived: Boolean, at: At?) -> Unit = { _, _, _ -> },
    private val feel: (Nav) -> Unit,
) {
    val nav = MutableStateFlow<Nav?>(null)
    val route = MutableStateFlow<Route?>(null)
    val seeking = MutableStateFlow(false)
    /** A way around the jam, with the seconds it saves. It is only offered; the driver decides. */
    val better = MutableStateFlow<Pair<Route, Double>?>(null)
    private var pace = 1.0
    private var paceAt = 0L
    private var paceJob: Job? = null
    private var refused = 0L
    private var began = 0L
    private var run = 0.0
    private var top = 0f
    var to: Spot? = null
        private set
    /** Stops still ahead of us. */
    var via: List<Spot> = emptyList()
        private set
    private var guide: Guide? = null
    private var search: Job? = null
    private var tried = 0L
    private var limits: Limits? = null
    private var limitJob: Job? = null
    private var limitTried = 0L
    private var over = 0
    private var last: Here? = null

    fun start(r: Route, dest: Spot, from: Here) {
        search?.cancel(); seeking.value = false; to = dest; via = emptyList(); tried = 0; began = System.currentTimeMillis(); run = 0.0; top = 0f; refused = 0
        take(r); on(from)
    }

    private fun take(r: Route) { guide = Guide(r); route.value = r; limitJob?.cancel(); limits = null; limitTried = 0; over = 0; paceJob?.cancel(); pace = 1.0; paceAt = 0; better.value = null }

    fun stop() {
        val r = route.value; val n = nav.value
        if (r != null && began > 0 && run > 200) over2(Drive(began, System.currentTimeMillis(), to?.name.orEmpty(), r.ride, run, if (r.ride == Ride.CAR) (top * 3.6f).toInt() else 0), n?.arrived == true, last?.at)
        began = 0; paceJob?.cancel(); better.value = null; search?.cancel(); limitJob?.cancel(); seeking.value = false; guide = null; route.value = null; nav.value = null; to = null; via = emptyList(); limits = null; last = null }

    fun on(h: Here) {
        val g = guide ?: return
        if (nav.value?.arrived == true) return
        last?.let { l -> val d = Geo.metres(l.at, h.at); if (h.acc < 40 && d > 3 && d < 500) { run += d; if (h.acc < 20) top = maxOf(top, h.speed) } }
        last = h
        var n = g.on(h)
        val left = g.route.stops.size - g.passed(n)
        if (via.size > left) via = via.takeLast(left)
        if (g.route.ride == Ride.CAR && !n.stray) { n = speed(n, h); wantLimits(g, n, h); wantPace(g, n, h) }
        if (pace != 1.0) n = n.copy(seconds = n.seconds * pace)
        nav.value = n
        if (n.turn) feel(n)
        n.say?.let(say)
        if (n.stray && h.acc < 60 && h.time - tried > 9_000 && search?.isActive != true) { tried = h.time; again(h, g, via) }
    }

    private fun speed(n: Nav, h: Here): Nav {
        val limit = limits?.at(n.done) ?: return n.also { over = 0 }
        // GPS speed swings by a few km/h: only three clear seconds count, and one warning is enough until it is over
        if (h.speed * 3.6 > limit + 6) over++ else over = 0
        if (over == 3) fast()
        return n.copy(limit = limit, fast = over >= 3)
    }

    /** Every four minutes the jams are asked about, and once they cost real time, whether another way is quicker. */
    private fun wantPace(g: Guide, n: Nav, h: Here) {
        if (n.left < 2_000 || paceJob?.isActive == true || (paceAt != 0L && h.time - paceAt < 240_000)) return
        paceAt = h.time; val dest = to ?: return
        paceJob = scope.launch {
            val rest = Traffic.rest(g.route, n.done); val now = runCatching { live(rest) }.getOrNull() ?: return@launch
            if (guide !== g) return@launch
            pace = (now.seconds / n.seconds.coerceAtLeast(60.0)).coerceIn(0.5, 6.0)
            if (now.delay < 300 || via.isNotEmpty() || h.time - refused < 1_200_000 && refused != 0L) { if (now.delay < 300) better.value = null; return@launch }
            val other = runCatching { roads.ways(h.at, dest.at, g.route.ride, prefs()) }.getOrDefault(emptyList()).mapNotNull { r -> runCatching { live(r) }.getOrNull()?.let { r to it.seconds } }.minByOrNull { it.second }
            if (guide !== g || other == null || !Traffic.worth(now.seconds, other.second)) return@launch
            val saved = now.seconds - other.second; better.value = other.first to saved
            say(tr("Впереди затор. Есть путь быстрее на ${Say.time(saved)}.", "Traffic ahead. Another way is ${Say.time(saved)} faster."))
        }
    }
    fun takeBetter() { val b = better.value ?: return; val h = last ?: return; take(b.first); on(h); say(tr("Объезжаем.", "Going around.")) }
    fun refuseBetter() { better.value = null; refused = last?.time ?: 0 }

    /** The next forty kilometres are fetched when the known ones run out, so long trips cost nothing in advance. */
    private fun wantLimits(g: Guide, n: Nav, h: Here) {
        val known = limits?.takeIf { n.done >= it.from }?.to ?: 0.0
        if (known >= g.total - 50 || known - n.done > 4_000 || limitJob?.isActive == true || h.time - limitTried < 20_000 && limitTried != 0L) return
        limitTried = h.time
        limitJob = scope.launch { runCatching { roads.limits(g.route, (n.done - 200).coerceAtLeast(0.0), n.done + 40_000) }.getOrNull()?.let { if (guide === g) limits = it } }
    }

    /** Drives by [s] first; the rest of the trip stays. */
    fun visit(s: Spot): Boolean { val g = guide ?: return false; val h = last ?: return false; search?.cancel(); again(h, g, listOf(s) + via, tr("Заезжаем: ", "Going by ") + s.name); return true }
    fun skip() { val g = guide ?: return; val h = last ?: return; if (via.isEmpty()) return; search?.cancel(); again(h, g, via.drop(1)) }

    private fun again(h: Here, old: Guide, by: List<Spot>, words: String = tr("Маршрут перестроен.", "Route updated.")) {
        val dest = to ?: return
        seeking.value = true
        search = scope.launch {
            // Without a network the old line simply stays; the next position tries again
            val r = runCatching { roads.ways(h.at, dest.at, old.route.ride, prefs(), h.course, by.map { it.at }) }.getOrNull()?.firstOrNull()
            seeking.value = false
            if (r != null && guide === old) { via = by; take(r); say(words) } else if (r == null && by.size != via.size) say(tr("Не получилось построить заезд.", "The stop could not be added."))
        }
    }
}