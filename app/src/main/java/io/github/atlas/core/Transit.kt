package io.github.atlas.core

import org.json.JSONObject
import java.time.Instant

data class Stop(val name: String, val at: At, val time: Instant?, val planned: Instant?, val track: String, val id: String = "") {
    val late get() = if (time != null && planned != null) (time.epochSecond - planned.epochSecond) / 60 else 0
}

data class Leg(
    val mode: String, val line: String, val towards: String, val company: String, val from: Stop, val to: Stop, val between: Int,
    val path: List<At>, val metres: Double, val live: Boolean, val cancelled: Boolean, val color: String?, val trip: String = "",
) {
    val walk get() = mode == "WALK"
    val minutes get() = if (from.time != null && to.time != null) (to.time.epochSecond - from.time.epochSecond) / 60 else 0
}

data class Trip(val legs: List<Leg>, val start: Instant, val end: Instant, val changes: Int) {
    val seconds get() = (end.epochSecond - start.epochSecond).toDouble()
    val rides get() = legs.filter { !it.walk }
}

data class Departure(val time: Instant, val planned: Instant?, val mode: String, val line: String, val towards: String, val company: String, val track: String, val live: Boolean, val cancelled: Boolean)

/** Trains, trams and buses. Transitous joins the open timetables of ÖBB, Deutsche Bahn, Salzburg and hundreds of others. */
class Transit(private val wire: Wire) {
    suspend fun trips(from: At, to: At, at: Instant? = null, arrive: Boolean = false): List<Trip> = readTrips(
        wire.get("$BASE/v5/plan?fromPlace=${from.lat},${from.lon}&toPlace=${to.lat},${to.lon}&numItineraries=5" + (if (at != null) "&time=$at" else "") + if (arrive) "&arriveBy=true" else ""),
    )

    suspend fun board(at: At): List<Departure> = readBoard(wire.get("$BASE/v5/stoptimes?center=${at.lat},${at.lon}&radius=250&n=24"))

    /** The same trip with the times, platforms and cancellations of this minute. */
    suspend fun live(t: Trip): Trip {
        val legs = t.legs.map { l -> if (l.walk || l.trip.isEmpty()) l else runCatching { readLive(wire.get("$BASE/v5/trip?tripId=${enc(l.trip)}"), l) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(l) }
        // The walk before a ride and the end of the trip move together with it
        return t.copy(legs = legs, end = legs.last().to.time?.let { e -> val last = legs.lastOrNull { !it.walk }; val was = t.legs.lastOrNull { !it.walk }; if (last?.to?.time != null && was?.to?.time != null) e.plusSeconds(if (legs.last().walk) last.to.time.epochSecond - was.to.time.epochSecond else 0) else e } ?: t.end)
    }

    suspend fun stops(text: String): List<Spot> = readStops(wire.get("$BASE/v1/geocode?text=${enc(text)}&language=${tr("ru", "en")}"))

    companion object {
        private const val BASE = "https://api.transitous.org/api"
        private fun JSONObject.time(k: String) = optString(k).ifEmpty { null }?.let { runCatching { Instant.parse(it) }.getOrNull() }
        private fun JSONObject.text(k: String) = if (isNull(k)) "" else optString(k)

        private fun stop(j: JSONObject, leaves: Boolean): Stop {
            val a = if (leaves) "departure" else "arrival"; val b = if (leaves) "scheduledDeparture" else "scheduledArrival"
            return Stop(j.text("name"), At(j.getDouble("lat"), j.getDouble("lon")), j.time(a), j.time(b), j.text("track"), j.text("stopId"))
        }

        fun readTrips(text: String): List<Trip> {
            val a = JSONObject(text).optJSONArray("itineraries") ?: return emptyList()
            return (0 until a.length()).map { i ->
                val t = a.getJSONObject(i); val ls = t.getJSONArray("legs")
                Trip((0 until ls.length()).map { k ->
                    val l = ls.getJSONObject(k); val g = l.optJSONObject("legGeometry")
                    Leg(
                        l.getString("mode"), l.text("displayName").ifEmpty { l.text("routeShortName") }.replace(Regex("""\s*\(\d+\)$"""), ""), l.text("headsign"), l.text("agencyName"), stop(l.getJSONObject("from"), true), stop(l.getJSONObject("to"), false),
                        l.optJSONArray("intermediateStops")?.length() ?: 0, g?.let { Geo.line(it.optString("points"), it.optInt("precision", 6)) } ?: emptyList(), l.optDouble("distance", 0.0),
                        l.optBoolean("realTime"), l.optBoolean("cancelled"), l.text("routeColor").takeIf { Regex("[0-9A-Fa-f]{6}").matches(it) }?.let { "#$it" }, l.text("tripId"),
                    )
                // A walk of no length only joins two platforms
                }.filterIndexed { n, l -> !l.walk || l.minutes > 0 || n == 0 && ls.length() == 1 }, t.time("startTime")!!, t.time("endTime")!!, t.optInt("transfers"))
            }.distinctBy { t -> Triple(t.rides.map { it.line to it.from.planned }, t.end, t.changes) }.sortedBy { it.end }
        }

        fun readLive(text: String, l: Leg): Leg {
            val x = JSONObject(text).getJSONArray("legs").getJSONObject(0); val mid = x.optJSONArray("intermediateStops")
            val all = listOf(x.getJSONObject("from")) + (0 until (mid?.length() ?: 0)).map { mid!!.getJSONObject(it) } + x.getJSONObject("to")
            fun at(s: Stop, leaves: Boolean): Stop? = (all.firstOrNull { it.text("stopId") == s.id && s.id.isNotEmpty() } ?: all.firstOrNull { it.text("name") == s.name })?.let { j -> stop(j, leaves).let { n -> if (n.time == null) null else n.copy(name = s.name, at = s.at, id = s.id, track = n.track.ifEmpty { s.track }) } }
            val a = at(l.from, true); val b = at(l.to, false)
            val gone = x.optBoolean("cancelled") || all.any { (it.text("stopId") == l.from.id || it.text("stopId") == l.to.id) && it.optBoolean("cancelled") }
            return l.copy(from = a ?: l.from, to = b ?: l.to, live = x.optBoolean("realTime"), cancelled = gone)
        }

        fun readBoard(text: String): List<Departure> {
            val a = JSONObject(text).optJSONArray("stopTimes") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val s = a.getJSONObject(i); val p = s.getJSONObject("place"); val t = p.time("departure") ?: return@mapNotNull null
                Departure(t, p.time("scheduledDeparture"), s.getString("mode"), s.text("displayName").ifEmpty { s.text("routeShortName") }, s.text("headsign"), s.text("agencyName"), p.text("track"), s.optBoolean("realTime"), s.optBoolean("cancelled") || s.optBoolean("tripCancelled"))
            // Border trains stand in the timetables of both railways: keep one, the one with live times if there is any
            }.sortedByDescending { it.live }.distinctBy { Triple(it.planned ?: it.time, it.line, it.towards) }.sortedBy { it.time }
        }

        fun readStops(text: String): List<Spot> { val a = org.json.JSONArray(text); return (0 until a.length()).map { i ->
            val s = a.getJSONObject(i); val areas = s.optJSONArray("areas")
            val town = areas?.let { r -> (0 until r.length()).map { r.getJSONObject(it) }.firstOrNull { it.optBoolean("default") }?.text("name") }.orEmpty()
            Spot(At(s.getDouble("lat"), s.getDouble("lon")), s.text("name"), listOf(town, s.text("country")).filter { it.isNotEmpty() }.joinToString(", "), s.text("type") == "STOP")
        } }
    }
}