package io.github.atlas.core

import org.json.JSONArray
import org.json.JSONObject

/** One instruction. It happens at point [begin] of the line; [type] is Valhalla's number of the manoeuvre. */
data class Step(
    val type: Int, val text: String, val street: String, val metres: Double, val seconds: Double, val begin: Int, val end: Int,
    /** Lanes from left to right, where the map knows them. */
    val lanes: List<Lane> = emptyList(),
    /** Not the end but a stop on the way. */
    val via: Boolean = false,
) { val end4 get() = type in 4..6 && !via }

/** Arrows painted on one lane as Valhalla's bits; [good] lanes lead where the route goes. */
data class Lane(val arrows: Int, val good: Boolean)

/** Speed limits along a part of a route: from this many metres on, so many km/h; [FREE] means none, null means unknown. */
class Limits(val from: Double, val to: Double, private val marks: List<Pair<Double, Int?>>) {
    fun at(m: Double): Int? = if (m < from || m > to) null else marks.lastOrNull { it.first <= m }?.second
    companion object { const val FREE = 999 }
}

data class Route(val ride: Ride, val line: List<At>, val metres: Double, val seconds: Double, val steps: List<Step>, val toll: Boolean = false, val stops: List<Int> = emptyList())

/** Roads, paths and cycle ways: Valhalla over OpenStreetMap data, run by FOSSGIS. */
class Roads(private val wire: Wire) {
    suspend fun ways(from: At, to: At, ride: Ride, p: Prefs, course: Float? = null, via: List<At> = emptyList()): List<Route> = read(wire.post("$BASE/route", ask(from, to, ride, p, course, via)), ride)

    /** Limits of the stretch of [r] between two distances. */
    suspend fun limits(r: Route, from: Double, to: Double): Limits {
        var run = 0.0; val part = ArrayList<At>(); var start = -1.0; var end = 0.0
        for (i in r.line.indices) { if (i > 0) run += Geo.metres(r.line[i - 1], r.line[i]); if (run >= from && run <= to) { if (start < 0) start = run; end = run; part += r.line[i] } }
        if (part.size < 2) return Limits(from, to, emptyList())
        val body = JSONObject().put("encoded_polyline", Geo.pack(part)).put("costing", "auto").put("shape_match", "walk_or_snap")
            .put("filters", JSONObject().put("action", "include").put("attributes", JSONArray(listOf("edge.speed_limit", "edge.begin_shape_index", "shape"))))
        return readLimits(wire.post("$BASE/trace_attributes", body.toString()), start, end)
    }

    companion object {
        private const val BASE = "https://valhalla1.openstreetmap.de"

        fun readLimits(text: String, from: Double, to: Double): Limits {
            val j = JSONObject(text); val line = Geo.line(j.optString("shape")); val e = j.getJSONArray("edges"); if (line.size < 2) return Limits(from, to, emptyList())
            val run = DoubleArray(line.size); for (i in 1 until line.size) run[i] = run[i - 1] + Geo.metres(line[i - 1], line[i])
            // The matched line may differ by a few metres; both ends are laid over each other
            val k = (to - from) / run.last().coerceAtLeast(1.0); val marks = ArrayList<Pair<Double, Int?>>()
            for (i in 0 until e.length()) { val x = e.getJSONObject(i); val v = when (val s = x.opt("speed_limit")) { is Number -> s.toInt().takeIf { it in 5..200 }; "unlimited" -> Limits.FREE; else -> null }; if (marks.isEmpty() || marks.last().second != v) marks += from + run[x.optInt("begin_shape_index").coerceIn(0, run.lastIndex)] * k to v }
            return Limits(from, to, marks)
        }

        fun ask(from: At, to: At, ride: Ride, p: Prefs, course: Float? = null, via: List<At> = emptyList()): String {
            fun spot(a: At) = JSONObject().put("lat", a.lat).put("lon", a.lon)
            val how = when (ride) { Ride.WALK -> "pedestrian"; Ride.BIKE -> "bicycle"; else -> "auto" }
            val start = spot(from).apply { if (course != null) put("heading", course.toInt()).put("heading_tolerance", 60) }
            return JSONObject().put("locations", JSONArray(listOf(start) + via.map(::spot) + spot(to))).put("costing", how).put("alternates", if (course == null && via.isEmpty()) 2 else 0).put("turn_lanes", true)
                .put("language", tr("ru-RU", "en-US")).put("units", "kilometers").apply {
                    if (how == "auto") put("costing_options", JSONObject().put("auto", JSONObject().put("use_tolls", if (p.noTolls) 0.0 else 0.5).put("use_highways", if (p.noMotorways) 0.0 else 1.0)))
                }.toString()
        }

        fun read(text: String, ride: Ride): List<Route> {
            val j = JSONObject(text); val more = j.optJSONArray("alternates") ?: JSONArray()
            return (listOf(j.getJSONObject("trip")) + (0 until more.length()).map { more.getJSONObject(it).getJSONObject("trip") }).map { t ->
                val legs = t.getJSONArray("legs"); val sum = t.getJSONObject("summary"); val line = ArrayList<At>(); val steps = ArrayList<Step>(); val stops = ArrayList<Int>()
                for (k in 0 until legs.length()) {
                    val leg = legs.getJSONObject(k); val ms = leg.getJSONArray("maneuvers"); val part = Geo.line(leg.getString("shape")); val base = if (line.isEmpty()) 0 else line.lastIndex
                    line += if (line.isEmpty()) part else part.drop(1)
                    for (i in 0 until ms.length()) {
                        val m = ms.getJSONObject(i); val type = m.getInt("type"); val via = type in 4..6 && k < legs.length() - 1; val ls = m.optJSONArray("lanes")
                        steps += Step(
                            type, if (via) tr("Промежуточная остановка", "Stop on the way") else m.getString("instruction"), m.optJSONArray("street_names")?.optString(0).orEmpty(), m.getDouble("length") * 1000, m.getDouble("time"), base + m.getInt("begin_shape_index"), base + m.getInt("end_shape_index"),
                            ls?.let { (0 until it.length()).map { n -> val o = it.getJSONObject(n); Lane(o.optInt("directions"), o.has("active") || o.has("valid")) } }?.takeIf { l -> l.size > 1 && l.any { it.good } && l.any { !it.good } } ?: emptyList(), via,
                        )
                    }
                    if (k < legs.length() - 1) stops += line.lastIndex
                }
                Route(ride, line, sum.getDouble("length") * 1000, sum.getDouble("time"), steps, sum.optBoolean("has_toll"), stops)
            }
        }
    }
}