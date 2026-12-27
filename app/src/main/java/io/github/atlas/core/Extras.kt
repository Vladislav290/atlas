package io.github.atlas.core

import org.json.JSONObject
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

/** Things enthusiasts all over the world put on maps. All open, none needs a key. */
enum class Extra(val ru: String, val en: String, val noteRu: String, val noteEn: String) {
    RAIN("Дождь и снег", "Rain and snow", "Радар, обновляется сам", "Radar, updates itself"),
    PLANES("Самолёты", "Aircraft", "Кто летит прямо сейчас", "Who is flying right now"),
    RAIL("Рельсы", "Railways", "Поезда, метро, трамваи", "Trains, metro, trams"),
    HIKE("Пешие тропы", "Hiking trails", "Размеченные маршруты", "Marked routes"),
    BIKE("Веломаршруты", "Cycle routes", "Местные и дальние", "Local and long ones"),
    MTB("Горный велосипед", "Mountain biking", "Трассы MTB", "MTB routes"),
    SNOW("Лыжи", "Skiing", "Трассы и подъёмники", "Runs and lifts"),
    SEA("Вода и суда", "Water", "Буи, маяки, причалы", "Buoys, lights, harbours");
    val title get() = tr(ru, en); val note get() = tr(noteRu, noteEn)
}

/** One aircraft: height in metres, speed in km/h. */
data class Plane(val id: String, val at: At, val course: Float, val name: String, val type: String, val height: Int, val speed: Int) {
    val words get() = listOf(name.ifEmpty { tr("Самолёт", "Aircraft") }, type, "${(height / 100) * 100} " + tr("м", "m"), "$speed " + tr("км/ч", "km/h")).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** The weather here and in the next hours. [rainIn]: minutes until it starts, 0 while it rains, null when it stays dry. */
data class Now(val sky: Sky2, val feels: Int, val rainIn: Int?, val dryIn: Int?, val sunrise: Instant?, val sunset: Instant?) {
    val rain get() = when {
        rainIn == null -> tr("Осадков в ближайшие 3 часа не будет", "No rain in the next 3 hours")
        rainIn == 0 && dryIn != null -> tr("Осадки закончатся примерно через $dryIn мин", "It should stop in about $dryIn min")
        rainIn == 0 -> tr("Осадки ещё не меньше 3 часов", "It goes on for at least 3 hours")
        else -> tr("Осадки начнутся примерно через $rainIn мин", "It starts in about $rainIn min")
    }
}

class Extras(private val wire: Wire) {
    /** Aircraft around a point, from the receivers of volunteers. */
    suspend fun planes(a: At, km: Double): List<Plane> = readPlanes(wire.get("https://api.adsb.lol/v2/lat/${deg(a.lat)}/lon/${deg(a.lon)}/dist/${(km / 1.852).roundToInt().coerceIn(5, 150)}"))
    /** The address of the newest radar picture. */
    suspend fun rain(): String = readRain(wire.get("https://api.rainviewer.com/public/weather-maps.json"))
    suspend fun now(a: At): Now = readNow(wire.get("https://api.open-meteo.com/v1/forecast?latitude=${deg(a.lat)}&longitude=${deg(a.lon)}&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m&minutely_15=precipitation&forecast_minutely_15=12&daily=sunrise,sunset&forecast_days=1&timezone=auto&timeformat=unixtime"), Instant.now())
    /** European air index: up to 20 is good, over 80 is bad. */
    suspend fun air(a: At): Int = JSONObject(wire.get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${deg(a.lat)}&longitude=${deg(a.lon)}&current=european_aqi")).getJSONObject("current").getInt("european_aqi")

    companion object {
        /** Two digits are a kilometre: enough for the weather, and nobody learns the house. */
        private fun deg(v: Double) = "%.2f".format(Locale.US, v)

        fun airWords(i: Int) = when { i <= 20 -> tr("воздух отличный", "air is very good"); i <= 40 -> tr("воздух хороший", "air is good"); i <= 60 -> tr("воздух средний", "air is fair"); i <= 80 -> tr("воздух плохой", "air is poor"); else -> tr("воздух очень плохой", "air is very poor") }

        fun readPlanes(t: String): List<Plane> {
            val a = JSONObject(t).optJSONArray("ac") ?: return emptyList()
            return (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { p ->
                val at = At(p.optDouble("lat"), p.optDouble("lon")); val feet = p.optDouble("alt_baro", p.optDouble("alt_geom"))
                // Those standing at the airport say "ground" instead of a height
                if (!at.ok || feet.isNaN() || p.opt("alt_baro") == "ground") return@mapNotNull null
                Plane(p.optString("hex"), at, p.optDouble("track", p.optDouble("true_heading", 0.0)).toFloat(), p.optString("flight").trim().trim('@').ifEmpty { p.optString("r") }, p.optString("t"), (feet * 0.3048).roundToInt().coerceAtLeast(0), (p.optDouble("gs", 0.0) * 1.852).roundToInt())
            }.take(200)
        }

        fun readRain(t: String): String {
            val j = JSONObject(t); val host = j.getString("host"); val past = j.getJSONObject("radar").getJSONArray("past")
            if (past.length() == 0 || !host.startsWith("https://")) throw Trouble(Why.NONE)
            return host + past.getJSONObject(past.length() - 1).getString("path") + "/512/{z}/{x}/{y}/2/1_1.png"
        }

        fun readNow(t: String, clock: Instant): Now {
            val j = JSONObject(t); val c = j.getJSONObject("current"); val m = j.optJSONObject("minutely_15"); val d = j.optJSONObject("daily")
            val steps = m?.let { x -> val at = x.getJSONArray("time"); val mm = x.getJSONArray("precipitation"); (0 until at.length()).map { at.getLong(it) to mm.optDouble(it, 0.0) } }.orEmpty().filter { it.first + 900 > clock.epochSecond }
            fun wait(at: Long) = (((at - clock.epochSecond) / 60.0 / 5).roundToInt() * 5).coerceAtLeast(5)
            val first = steps.indexOfFirst { it.second >= 0.1 }; val dry = if (first == 0) steps.firstOrNull { it.second < 0.1 }?.let { wait(it.first) } else null
            fun sun(k: String) = d?.optJSONArray(k)?.optLong(0)?.takeIf { it > 0 }?.let(Instant::ofEpochSecond)
            return Now(Sky2(c.getDouble("temperature_2m").roundToInt(), c.getInt("weather_code"), c.getDouble("wind_speed_10m").toInt()), c.optDouble("apparent_temperature", c.getDouble("temperature_2m")).roundToInt(), if (first < 0) null else if (first == 0) 0 else wait(steps[first].first), dry, sun("sunrise"), sun("sunset"))
        }
    }
}
