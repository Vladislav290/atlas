package io.github.atlas.core

import org.json.JSONObject

/** Places and addresses: Photon by Komoot over OpenStreetMap, then the stops of public transport. */
class Search(private val wire: Wire, private val transit: Transit) {
    /**
     * Photon does not know places by their Russian names. Nominatim does, but forbids being asked at every letter:
     * it is used only for a [whole] question.
     */
    suspend fun find(text: String, near: At?, whole: Boolean = false): List<Spot> {
        if (cyrillic(text)) {
            val box = near?.let { "&viewbox=%.1f,%.1f,%.1f,%.1f".format(java.util.Locale.US, it.lon - 4, it.lat + 3, it.lon + 4, it.lat - 3) }.orEmpty()
            val found = if (whole) readNames(wire.get("https://nominatim.openstreetmap.org/search?q=${enc(text)}&format=jsonv2&limit=8&accept-language=ru,de$box")) else emptyList()
            return found.ifEmpty { transit.stops(text) }.sortedBy { if (near != null && Geo.metres(it.at, near) > 600_000) 1 else 0 }
        }
        val here = near?.let { "&lat=${"%.2f".format(java.util.Locale.US, it.lat)}&lon=${"%.2f".format(java.util.Locale.US, it.lon)}" }.orEmpty()
        val places = read(wire.get("https://photon.komoot.io/api/?q=${enc(text)}&limit=8$here"))
        return places.ifEmpty { transit.stops(text) }
    }

    /** The nearest places of one kind. Those without a name of their own are called by the kind. */
    suspend fun near(n: Need, at: At): List<Spot> = read(wire.get("https://photon.komoot.io/reverse?lat=${at.lat}&lon=${at.lon}&limit=25&radius=6&osm_tag=${n.tag}"), n.title).sortedBy { Geo.metres(it.at, at) }

    /** What stands at this point. */
    suspend fun name(at: At): Spot? = read(wire.get("https://photon.komoot.io/reverse?lat=${at.lat}&lon=${at.lon}&limit=1")).firstOrNull()?.copy(at = at)

    companion object {
        fun cyrillic(s: String) = s.any { it in '\u0400'..'\u04FF' }

        fun readNames(text: String): List<Spot> { val a = org.json.JSONArray(text); return (0 until a.length()).map { a.getJSONObject(it) }.map { x ->
            val full = x.optString("display_name").split(", "); val name = x.optString("name").ifEmpty { full.first() }
            Spot(At(x.getDouble("lat"), x.getDouble("lon")), name, (full - name).let { if (it.size > 3) it.take(1) + it.takeLast(2) else it }.joinToString(", "), x.optString("type") in STOPS)
        } }

        private val STOPS = setOf("station", "halt", "tram_stop", "bus_stop", "platform", "stop_position", "bus_station")

        fun read(text: String, nameless: String = ""): List<Spot> {
            val fs = JSONObject(text).optJSONArray("features") ?: return emptyList()
            return (0 until fs.length()).map { i ->
                val f = fs.getJSONObject(i); val p = f.getJSONObject("properties"); val c = f.getJSONObject("geometry").getJSONArray("coordinates")
                val street = listOf(p.optString("street"), p.optString("housenumber")).filter { it.isNotEmpty() }.joinToString(" ")
                val name = p.optString("name").ifEmpty { nameless.ifEmpty { street } }
                val note = listOf(if (street == name) "" else street, p.optString("city").ifEmpty { p.optString("county") }, p.optString("country")).filter { it.isNotEmpty() && it != name }.distinct().joinToString(", ")
                Spot(At(c.getDouble(1), c.getDouble(0)), name, note, p.optString("osm_value") in STOPS)
            }.filter { it.name.isNotEmpty() }.distinctBy { Triple(it.name, it.note, it.stop) }
        }
    }
}