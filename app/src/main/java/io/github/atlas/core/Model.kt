package io.github.atlas.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.*

/** Russian for those who read it, English for everyone else. */
var russian: Boolean = Locale.getDefault().language in setOf("ru", "uk", "be", "kk")
fun tr(ru: String, en: String) = if (russian) ru else en

data class At(val lat: Double, val lon: Double) {
    val ok get() = lat in -90.0..90.0 && lon in -180.0..180.0
}

/** A place somebody can go to. */
data class Spot(val at: At, val name: String, val note: String = "", val stop: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().put("a", at.lat).put("o", at.lon).put("n", name).put("t", note).put("s", stop)
    companion object { fun of(j: JSONObject) = Spot(At(j.getDouble("a"), j.getDouble("o")), j.getString("n"), j.optString("t"), j.optBoolean("s")) }
}

/** Where this phone is. [course] is known only while moving. */
data class Here(val at: At, val acc: Float, val speed: Float = 0f, val course: Float? = null, val time: Long = 0, val alt: Double? = null)

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }
/** Those from GOOGLE on need the owner's own key. */
enum class MapKind { AUTO, DETAIL, LIGHT, BRIGHT, DARK, NIGHT, SATELLITE, TOPO, CLASSIC, CYCLOSM, MATERIAL, GOOGLE, MAPBOX, MAPBOX_PHOTO, MAPTILER, MAPTILER_PHOTO, MAPTILER_TRAILS, MAPTILER_WINTER, TOMTOM, TOMTOM_NIGHT, TOMTOM_PHOTO }

/** Paid or registered services; everything else in the app is open and works without them. */
enum class Service(val title: String, val page: String) {
    GOOGLE("Google Maps", "https://console.cloud.google.com/google/maps-apis/credentials"), TOMTOM("TomTom", "https://developer.tomtom.com/user/me/apps"),
    MAPBOX("Mapbox", "https://account.mapbox.com/access-tokens/"), APPLE("Apple MapKit JS", "https://developer.apple.com/account/resources/services/maps-tokens"),
    CHARGE("Open Charge Map", "https://openchargemap.org/site/profile/applications"), TANKER("Tankerkönig", "https://creativecommons.tankerkoenig.de"), MAPILLARY("Mapillary", "https://www.mapillary.com/dashboard/developers"),
    WINDY("Windy Webcams", "https://api.windy.com/keys"), MAPTILER("MapTiler", "https://cloud.maptiler.com/account/keys/"),
}
enum class Ride { CAR, TRANSIT, WALK, BIKE }

data class Prefs(
    val theme: ThemeMode = ThemeMode.SYSTEM, val hue: Int = 258, val map: MapKind = MapKind.AUTO, val buildings: Boolean = true, val relief: Boolean = false,
    val hz: Int = 120, val haptics: Boolean = true, val sounds: Boolean = true, val speak: Boolean = true, val voice: String = "", val rate: Float = 1f,
    val ride: Ride = Ride.CAR, val noTolls: Boolean = false, val noMotorways: Boolean = false,
    val brain: Maker = Maker.GEMINI, val keys: Map<Maker, String> = emptyMap(), val models: Map<Maker, String> = emptyMap(), val recent: List<Spot> = emptyList(),
    val tokens: Map<Service, String> = emptyMap(), val starred: List<Spot> = emptyList(), val jams: Boolean = false, val fuel: Fuel = Fuel.DIESEL,
    /** When each key was last changed, and whether the owner's other phones get them. */
    val stamps: Map<String, Long> = emptyMap(), val together: Boolean = true,
    /** Extra layers on the map, and where the car stands. */
    val extras: Set<Extra> = emptySet(), val parked: Spot? = null,
    val home: Spot? = null, val work: Spot? = null,
) {
    fun toJson(): String = JSONObject().put("th", theme.name).put("hu", hue).put("mp", map.name).put("b3", buildings).put("rl", relief).put("hz", hz)
        .put("hp", haptics).put("sn", sounds).put("sp", speak).put("vo", voice).put("ra", rate.toDouble()).put("rd", ride.name).put("nt", noTolls).put("nm", noMotorways)
        .put("br", brain.name).put("ks", JSONObject(keys.mapKeys { it.key.name })).put("ms", JSONObject(models.mapKeys { it.key.name }))
        .put("rc", JSONArray(recent.map { it.toJson() })).put("tk", JSONObject(tokens.mapKeys { it.key.name })).put("st", JSONArray(starred.map { it.toJson() })).put("jm", jams).put("fu", fuel.name).put("sm", JSONObject(stamps)).put("tg", together).put("ex", JSONArray(extras.map { it.name })).also { j -> parked?.let { j.put("pk", it.toJson()) }; home?.let { j.put("hm", it.toJson()) }; work?.let { j.put("wk", it.toJson()) } }.toString()

    companion object {
        private inline fun <reified T : Enum<T>> JSONObject.pick(k: String, d: T) = enumValues<T>().firstOrNull { it.name == optString(k) } ?: d
        private fun JSONObject.byMaker(k: String) = optJSONObject(k)?.let { o -> Maker.entries.mapNotNull { m -> o.optString(m.name).ifEmpty { null }?.let { m to it } }.toMap() } ?: emptyMap()
        private fun spots(j: JSONObject, k: String) = j.optJSONArray(k)?.let { a -> (0 until a.length()).map { Spot.of(a.getJSONObject(it)) } } ?: emptyList()
        fun of(text: String): Prefs {
            val j = JSONObject(text); val d = Prefs()
            return Prefs(
                j.pick("th", d.theme), j.optInt("hu", d.hue), j.pick("mp", d.map), j.optBoolean("b3", true), j.optBoolean("rl"), j.optInt("hz", 120),
                j.optBoolean("hp", true), j.optBoolean("sn", true), j.optBoolean("sp", true), j.optString("vo"), j.optDouble("ra", 1.0).toFloat(),
                j.pick("rd", d.ride), j.optBoolean("nt"), j.optBoolean("nm"), j.pick("br", d.brain), j.byMaker("ks"), j.byMaker("ms"),
                spots(j, "rc"), j.optJSONObject("tk")?.let { o -> Service.entries.mapNotNull { m -> o.optString(m.name).ifEmpty { null }?.let { m to it } }.toMap() } ?: emptyMap(), spots(j, "st"), j.optBoolean("jm"), j.pick("fu", d.fuel),
                j.optJSONObject("sm")?.let { o -> o.keys().asSequence().associateWith { o.getLong(it) } } ?: emptyMap(), j.optBoolean("tg", true),
                j.optJSONArray("ex")?.let { a -> (0 until a.length()).mapNotNull { i -> Extra.entries.firstOrNull { it.name == a.optString(i) } }.toSet() } ?: emptySet(), j.optJSONObject("pk")?.let(Spot::of), j.optJSONObject("hm")?.let(Spot::of), j.optJSONObject("wk")?.let(Spot::of),
            )
        }
    }
}

object Geo {
    private const val R = 6_371_008.8

    fun metres(a: At, b: At): Double {
        val p1 = Math.toRadians(a.lat); val p2 = Math.toRadians(b.lat)
        val h = sin((p2 - p1) / 2).pow(2) + cos(p1) * cos(p2) * sin(Math.toRadians(b.lon - a.lon) / 2).pow(2)
        return 2 * R * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    fun bearing(a: At, b: At): Float {
        val p1 = Math.toRadians(a.lat); val p2 = Math.toRadians(b.lat); val d = Math.toRadians(b.lon - a.lon)
        return ((Math.toDegrees(atan2(sin(d) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(d))) + 360) % 360).toFloat()
    }

    /** Nearest point of the segment a-b, and how far along it lies (0..1). */
    fun onto(p: At, a: At, b: At): Pair<At, Double> {
        val k = cos(Math.toRadians(p.lat))
        val bx = (b.lon - a.lon) * k; val by = b.lat - a.lat; val px = (p.lon - a.lon) * k; val py = p.lat - a.lat
        val len = bx * bx + by * by
        val t = if (len == 0.0) 0.0 else ((px * bx + py * by) / len).coerceIn(0.0, 1.0)
        return At(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t) to t
    }

    /** A circle of [r] metres as lon/lat pairs. */
    fun ring(c: At, r: Double, n: Int = 48): List<At> = (0..n).map {
        val a = 2 * PI * it / n; val la = Math.toDegrees(r / R)
        At(c.lat + la * cos(a), c.lon + la * sin(a) / cos(Math.toRadians(c.lat)))
    }

    /** The opposite of [line]. */
    fun pack(l: List<At>, digits: Int = 6): String {
        val k = 10.0.pow(digits); val s = StringBuilder(); var la = 0L; var lo = 0L
        fun put(v: Long) { var x = if (v < 0) (v shl 1).inv() else v shl 1; while (x >= 32) { s.append((((x and 31) or 32) + 63).toInt().toChar()); x = x shr 5 }; s.append((x + 63).toInt().toChar()) }
        for (a in l) { val y = (a.lat * k).roundToLong(); val z = (a.lon * k).roundToLong(); put(y - la); put(z - lo); la = y; lo = z }
        return s.toString()
    }

    /** Shortest distance from a point to a line. */
    fun off(p: At, line: List<At>): Double = (0 until line.size - 1).minOfOrNull { metres(p, onto(p, line[it], line[it + 1]).first) } ?: Double.MAX_VALUE

    /** Google's compact line format; both services here use six digits. */
    fun line(s: String, digits: Int = 6): List<At> {
        val k = 10.0.pow(digits); val out = ArrayList<At>(s.length / 4); var i = 0; var la = 0L; var lo = 0L
        fun next(): Long { var r = 0L; var sh = 0; while (true) { val b = s[i++].code - 63; r = r or ((b and 31).toLong() shl sh); sh += 5; if (b < 32) break }; return if (r and 1L == 1L) (r shr 1).inv() else r shr 1 }
        while (i < s.length) { la += next(); lo += next(); out += At(la / k, lo / k) }
        return out
    }
}

object Say {
    fun plural(n: Long, one: String, few: String, many: String) = when { n % 100 in 11..14 -> many; n % 10 == 1L -> one; n % 10 in 2..4 -> few; else -> many }

    /** Round enough to be read at a glance. */
    private fun round(m: Double): Long = when { m < 20 -> 10; m < 100 -> (m / 10).roundToLong() * 10; m < 1000 -> (m / 50).roundToLong() * 50; else -> (m / 100).roundToLong() * 100 }

    fun metres(m: Double): String {
        val r = round(m)
        return when {
            r < 1000 -> "$r " + tr("м", "m")
            r < 20_000 -> { val t = String.format(Locale.US, "%.1f", r / 1000.0).removeSuffix(".0"); (if (russian) t.replace('.', ',') else t) + " " + tr("км", "km") }
            else -> "${(m / 1000).roundToLong()} " + tr("км", "km")
        }
    }

    /** The same distance in words for the voice. */
    fun spoken(m: Double): String {
        val r = round(m)
        if (r < 1000) return "$r " + tr(plural(r, "метр", "метра", "метров"), "metres")
        val whole = r / 1000; val tenth = (r % 1000) / 100
        return if (tenth == 0L || r >= 10_000) "$whole " + tr(plural(whole, "километр", "километра", "километров"), if (whole == 1L) "kilometre" else "kilometres")
        else tr("$whole,$tenth километра", "$whole.$tenth kilometres")
    }

    fun time(sec: Double): String {
        val m = (sec / 60).roundToLong().coerceAtLeast(1)
        return if (m < 60) "$m " + tr("мин", "min") else "${m / 60} " + tr("ч", "h") + if (m % 60 > 0) " ${m % 60} " + tr("мин", "min") else ""
    }

    fun transfers(n: Int) = if (n == 0) tr("без пересадок", "direct") else "$n " + tr(plural(n.toLong(), "пересадка", "пересадки", "пересадок"), if (n == 1) "change" else "changes")
}