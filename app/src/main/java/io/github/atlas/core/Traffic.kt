package io.github.atlas.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** How long a way takes right now: [seconds] with the traffic of this moment, [delay] of them because of jams. */
data class Live(val seconds: Double, val delay: Double)

/** The time of our own route with today's traffic, from TomTom with the owner's key. The route itself stays ours. */
class Traffic(private val wire: Wire) {
    suspend fun time(r: Route, key: String): Live? {
        val pts = thin(r.line); if (pts.size < 2) return null
        fun s(a: At) = "%.5f,%.5f".format(Locale.US, a.lat, a.lon)
        val body = JSONObject().put("supportingPoints", JSONArray(pts.map { JSONObject().put("latitude", it.lat).put("longitude", it.lon) }))
        return read(wire.post("https://api.tomtom.com/routing/1/calculateRoute/${s(pts.first())}:${s(pts.last())}/json?traffic=true&travelMode=car&computeTravelTimeFor=all&key=${enc(key)}", body.toString()))
    }

    companion object {
        /** Enough points to keep the service on our way, few enough for one small question. */
        fun thin(line: List<At>, most: Int = 140): List<At> { if (line.size <= most) return line; val k = (line.size - 1).toDouble() / (most - 1); return (0 until most).map { line[(it * k).toInt().coerceAtMost(line.lastIndex)] }.dropLast(1) + line.last() }
        fun read(t: String): Live? = JSONObject(t).optJSONArray("routes")?.optJSONObject(0)?.optJSONObject("summary")?.let { s -> Live(s.getDouble("travelTimeInSeconds"), s.optDouble("trafficDelayInSeconds", 0.0).coerceAtLeast(0.0)) }

        /** What is left of [r] after [done] metres. */
        fun rest(r: Route, done: Double): Route {
            var run = 0.0; var i = 1
            while (i < r.line.size - 1 && run + Geo.metres(r.line[i - 1], r.line[i]) < done) { run += Geo.metres(r.line[i - 1], r.line[i]); i++ }
            val k = (1 - done / r.metres.coerceAtLeast(1.0)).coerceIn(0.0, 1.0); return r.copy(line = r.line.drop(i - 1), metres = r.metres * k, seconds = r.seconds * k)
        }

        /** Another way is worth a word only if it saves real time: five minutes, and a tenth of the rest. */
        fun worth(now: Double, other: Double) = now - other > 300 && now - other > now * 0.1
    }
}

/** One finished trip of the diary. */
data class Drive(val from: Long, val to: Long, val name: String, val ride: Ride, val metres: Double, val top: Int) {
    val seconds get() = (to - from) / 1000.0
    fun toJson(): JSONObject = JSONObject().put("f", from).put("t", to).put("n", name).put("r", ride.name).put("m", metres).put("v", top)
    companion object { fun of(j: JSONObject) = Drive(j.getLong("f"), j.getLong("t"), j.optString("n"), Ride.entries.firstOrNull { it.name == j.optString("r") } ?: Ride.CAR, j.optDouble("m", 0.0), j.optInt("v")) }
}

/** Finished trips, newest first. Only times, distances and names of goals, no track; it never leaves the phone. */
object Diary {
    const val MOST = 500
    fun read(t: String?): List<Drive> = t?.let { runCatching { JSONArray(it).let { a -> (0 until a.length()).map { i -> Drive.of(a.getJSONObject(i)) } } }.getOrNull() } ?: emptyList()
    fun write(l: List<Drive>): String = JSONArray(l.take(MOST).map { it.toJson() }).toString()
}