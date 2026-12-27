package io.github.atlas.core

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

/** One street photo. [azimuth] is where its middle looks; a [round] one shows everything around. */
data class Shot(val id: String, val at: At, val azimuth: Float, val round: Boolean, val small: String, val big: String, val author: String, val licence: String, val year: String, val source: String = "Panoramax", val page: String = "https://api.panoramax.xyz/?focus=pic&pic=$id")

/** Open street photos: Panoramax joins the servers of OpenStreetMap, the French IGN and others. No key. */
class Street(private val wire: Wire) {
    suspend fun around(at: At, metres: Int = 120): List<Shot> = read(wire.get("https://api.panoramax.xyz/api/search?place_position=${at.lon},${at.lat}&place_distance=0-$metres&limit=100"))

    /** Mapillary has more photos but wants a free token of the owner. */
    suspend fun mapillary(at: At, token: String): List<Shot> {
        val (a, b) = Area.box(at, 0.12)
        return readMapillary(wire.get("https://graph.mapillary.com/images?access_token=${enc(token)}&fields=id,computed_geometry,geometry,compass_angle,computed_compass_angle,is_pano,thumb_2048_url,captured_at,creator&limit=100&bbox=${a.lon},${a.lat},${b.lon},${b.lat}"))
    }

    companion object {
        fun readMapillary(text: String): List<Shot> {
            val d = JSONObject(text).optJSONArray("data") ?: return emptyList()
            return (0 until d.length()).mapNotNull { i ->
                val s = d.getJSONObject(i); val c = (s.optJSONObject("computed_geometry") ?: s.optJSONObject("geometry"))?.optJSONArray("coordinates") ?: return@mapNotNull null
                val url = s.optString("thumb_2048_url").takeIf { it.startsWith("https://") } ?: return@mapNotNull null; val id = s.getString("id")
                Shot(id, At(c.getDouble(1), c.getDouble(0)), s.optDouble("computed_compass_angle", s.optDouble("compass_angle", 0.0)).toFloat(), s.optBoolean("is_pano"), url, url, s.optJSONObject("creator")?.optString("username").orEmpty(), "CC BY-SA 4.0",
                    s.optLong("captured_at").takeIf { it > 0 }?.let { java.time.Instant.ofEpochMilli(it).toString().take(4) }.orEmpty(), "Mapillary", "https://www.mapillary.com/app/?pKey=$id")
            }
        }

        fun read(text: String): List<Shot> {
            val fs = JSONObject(text).optJSONArray("features") ?: return emptyList()
            return (0 until fs.length()).mapNotNull { i ->
                val f = fs.getJSONObject(i); val p = f.getJSONObject("properties"); val c = f.getJSONObject("geometry").getJSONArray("coordinates"); val a = f.getJSONObject("assets")
                fun url(k: String) = a.optJSONObject(k)?.optString("href").orEmpty().takeIf { it.startsWith("https://") }
                val sd = url("sd") ?: return@mapNotNull null
                val ls = f.optJSONArray("links"); val lic = ls?.let { l -> (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.optString("rel") == "license" } }?.optString("title").orEmpty()
                Shot(
                    f.getString("id"), At(c.getDouble(1), c.getDouble(0)), p.optDouble("view:azimuth", 0.0).toFloat(), p.optJSONObject("pers:interior_orientation")?.optInt("field_of_view") == 360, sd, url("hd") ?: sd,
                    f.optJSONArray("providers")?.optJSONObject(0)?.optString("name").orEmpty(), Regex("""\((.+)\)""").find(lic)?.groupValues?.get(1) ?: lic, p.optString("datetime").take(4),
                )
            }
        }

        /** The best photo of a place: one that shows everything around, unless a flat one is much closer. */
        fun best(all: List<Shot>, at: At) = all.minByOrNull { Geo.metres(it.at, at) + if (it.round) 0 else 60 }

        /** The next photo when walking on in the direction of view. */
        fun ahead(all: List<Shot>, from: Shot, look: Float): Shot? = all.filter { it.id != from.id && it.round == from.round }.mapNotNull { s ->
            val d = Geo.metres(from.at, s.at); val off = abs((Geo.bearing(from.at, s.at) - look + 540) % 360 - 180)
            if (d in 3.0..45.0 && off < 50) s to abs(d - 10) + off * 0.3 else null
        }.minByOrNull { it.second }?.first
    }
}

/** A closure, road works or a jam on a German motorway, from the motorway company itself. */
data class Jam(val title: String, val towards: String, val text: String, val at: At)

class Motorways(private val wire: Wire) {
    suspend fun on(r: Route): List<Jam> = names(r).flatMap { n -> runCatching { read(wire.get("https://verkehr.autobahn.de/o/autobahn/$n/services/warning")) }.getOrDefault(emptyList()) }.filter { Geo.off(it.at, r.line) < 60 }.distinctBy { it.text }

    companion object {
        /** Motorways of the route, only where it runs through Germany: Austria has an A1 and an A8 as well. */
        fun names(r: Route): List<String> = if (r.line.none { it.lon in 5.8..15.1 && it.lat in 47.2..55.1 }) emptyList()
        else r.steps.flatMap { Regex("""\bA ?(\d{1,3})\b""").findAll(it.street + " " + it.text).map { m -> "A" + m.groupValues[1] } }.distinct().take(6)

        fun read(text: String): List<Jam> {
            val a = JSONObject(text).optJSONArray("warning") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val w = a.getJSONObject(i); val c = w.optJSONObject("coordinate") ?: return@mapNotNull null
                if (w.optBoolean("future")) return@mapNotNull null
                val d = w.optJSONArray("description")
                val body = d?.let { (0 until it.length()).map { k -> it.optString(k).trim() } }.orEmpty().filter { it.isNotEmpty() && !it.startsWith("Beginn") && !it.startsWith("Ende") && !it.startsWith("Ereignisnummer") }
                Jam(w.optString("title").trim(), w.optString("subtitle").trim().replace("->", "→"), body.joinToString(" "), At(c.optDouble("lat"), c.optDouble("long")))
            }
        }
    }
}

/** Sizes of a saved area. OpenFreeMap allows 3000 tiles and 50 MB per download started by the user. */
object Area {
    const val MAX_TILES = 3000
    const val MAX_BYTES = 50L * 1024 * 1024
    const val DEEP = 14

    /** Corners south-west and north-east of a square with [km] from the middle to each side. */
    fun box(c: At, km: Double): Pair<At, At> { val la = km / 111.2; val lo = la / cos(Math.toRadians(c.lat)); return At(c.lat - la, c.lon - lo) to At(c.lat + la, c.lon + lo) }

    fun tiles(c: At, km: Double): Int {
        val (a, b) = box(c, km)
        return (0..DEEP).sumOf { z ->
            val n = 2.0.pow(z); fun x(lon: Double) = floor((lon + 180) / 360 * n).toInt()
            fun y(lat: Double): Int { val r = Math.toRadians(lat); return floor((1 - ln(tan(r) + 1 / cos(r)) / Math.PI) / 2 * n).toInt() }
            (x(b.lon) - x(a.lon) + 1) * (y(a.lat) - y(b.lat) + 1)
        }
    }
}

/** What people look for on the way. */
enum class Need(val ru: String, val en: String, val tag: String) {
    FUEL("Заправки", "Fuel", "amenity:fuel"), CHARGE("Зарядки", "Charging", "amenity:charging_station"), SHOP("Супермаркеты", "Supermarkets", "shop:supermarket"), PHARMACY("Аптеки", "Pharmacies", "amenity:pharmacy"),
    CAFE("Кафе", "Cafés", "amenity:cafe"), FOOD("Рестораны", "Restaurants", "amenity:restaurant"), CASH("Банкоматы", "Cash machines", "amenity:atm"), PARK("Парковки", "Parking", "amenity:parking"),
    WC("Туалеты", "Toilets", "amenity:toilets"), WATER("Питьевая вода", "Drinking water", "amenity:drinking_water"), VIEW("Красивые виды", "Viewpoints", "tourism:viewpoint");
    val title get() = tr(ru, en)
}