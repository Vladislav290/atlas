package io.github.atlas.core

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class Fuel(val ru: String, val en: String, val at: String, val de: String) {
    DIESEL("Дизель", "Diesel", "DIE", "diesel"), E5("Super 95", "Super 95", "SUP", "e5"), E10("E10", "E10", "", "e10"), CNG("Газ CNG", "CNG", "GAS", "");
    val title get() = tr(ru, en)
}

data class Plug(val type: String, val kw: Double, val count: Int)

/** A petrol station with its [price], or a charging place with its [plugs]. Null means nobody knows. */
data class Station(
    val id: String, val at: At, val name: String, val address: String, val price: Double? = null, val open: Boolean? = null,
    val plugs: List<Plug> = emptyList(), val works: Boolean? = null, val cost: String = "", val credit: String = "",
) { val kw get() = plugs.maxOfOrNull { it.kw } ?: 0.0 }

/** Prices reported by the stations themselves: Austria through E-Control without a key, Germany through Tankerkönig with one. */
class Fuels(private val wire: Wire) {
    suspend fun near(at: At, f: Fuel, german: String?): List<Station> {
        val out = ArrayList<Station>(); var failed: Trouble? = null
        suspend fun ask(what: suspend () -> List<Station>) { try { out += what() } catch (e: CancellationException) { throw e } catch (e: Trouble) { failed = e } }
        if (austria(at) && f.at.isNotEmpty()) ask { readAustria(wire.get("https://api.e-control.at/sprit/1.0/search/gas-stations/by-address?latitude=${at.lat}&longitude=${at.lon}&fuelType=${f.at}&includeClosed=true")) }
        if (germany(at) && f.de.isNotEmpty() && german != null) ask { readGermany(wire.get("https://creativecommons.tankerkoenig.de/json/list.php?lat=${at.lat}&lng=${at.lon}&rad=10&sort=dist&type=all&apikey=${enc(german)}"), f) }
        val near = out.filter { Geo.metres(it.at, at) < 25_000 }
        if (near.isEmpty()) failed?.let { throw it }
        return near.distinctBy { "%.4f,%.4f".format(java.util.Locale.US, it.at.lat, it.at.lon) }
    }

    companion object {
        fun austria(a: At) = a.lat in 46.3..49.1 && a.lon in 9.4..17.3
        fun germany(a: At) = a.lat in 47.2..55.1 && a.lon in 5.8..15.1
        fun known(a: At) = austria(a) || germany(a)

        fun readAustria(t: String): List<Station> { val a = JSONArray(t); return (0 until a.length()).map { i ->
            val s = a.getJSONObject(i); val l = s.getJSONObject("location"); val price = s.optJSONArray("prices")?.optJSONObject(0)?.optDouble("amount")?.takeIf { it > 0 }
            Station("at" + s.opt("id"), At(l.getDouble("latitude"), l.getDouble("longitude")), s.optString("name").trim(), listOf(l.optString("address"), l.optString("city")).filter { it.isNotBlank() }.joinToString(", "), price, if (s.has("open")) s.getBoolean("open") else null, credit = "E-Control")
        } }

        fun readGermany(t: String, f: Fuel): List<Station> {
            val j = JSONObject(t); if (!j.optBoolean("ok")) throw Trouble(Why.KEY, j.optString("message"))
            val a = j.optJSONArray("stations") ?: return emptyList()
            return (0 until a.length()).map { i -> val s = a.getJSONObject(i)
                Station("de" + s.getString("id"), At(s.getDouble("lat"), s.getDouble("lng")), s.optString("brand").ifBlank { s.optString("name") }.trim(), listOf((s.optString("street") + " " + s.optString("houseNumber")).trim(), s.optString("place")).filter { it.isNotBlank() }.joinToString(", "), s.optDouble(f.de).takeIf { it > 0 }, s.optBoolean("isOpen"), credit = "Tankerkönig, CC BY 4.0")
            }
        }
    }
}

/** Charging places all over the world, gathered by the people of Open Charge Map. */
class Chargers(private val wire: Wire) {
    suspend fun near(at: At, key: String): List<Station> = read(wire.get("https://api.openchargemap.io/v3/poi/?output=json&latitude=${at.lat}&longitude=${at.lon}&distance=15&distanceunit=km&maxresults=60&key=${enc(key)}"))

    companion object {
        private fun JSONObject.text(k: String) = if (isNull(k)) "" else optString(k).trim()
        fun read(t: String): List<Station> { val a = JSONArray(t); return (0 until a.length()).mapNotNull { i ->
            val s = a.getJSONObject(i); val l = s.optJSONObject("AddressInfo") ?: return@mapNotNull null; val c = s.optJSONArray("Connections") ?: JSONArray(); val from = s.optJSONObject("DataProvider")
            val plugs = (0 until c.length()).map { c.getJSONObject(it) }.map { x -> Plug(short(x.optJSONObject("ConnectionType")?.text("Title").orEmpty()), x.optDouble("PowerKW").takeIf { it > 0 } ?: 0.0, x.optInt("Quantity", 1).coerceAtLeast(1)) }
                .groupBy { it.type to it.kw }.map { (k, v) -> Plug(k.first, k.second, v.sumOf { it.count }) }.sortedByDescending { it.kw }
            Station(
                "oc" + s.opt("ID"), At(l.getDouble("Latitude"), l.getDouble("Longitude")), s.optJSONObject("OperatorInfo")?.text("Title")?.takeIf { it.isNotEmpty() && !it.startsWith("(") } ?: l.text("Title"),
                listOf(l.text("AddressLine1"), l.text("Town")).filter { it.isNotEmpty() }.joinToString(", "), plugs = plugs, works = s.optJSONObject("StatusType")?.let { if (it.isNull("IsOperational")) null else it.optBoolean("IsOperational") },
                cost = s.text("UsageCost"), credit = listOf(from?.text("Title").orEmpty().ifEmpty { "Open Charge Map" }, from?.text("License").orEmpty().let { l -> Regex("\\((CC[^)]+)\\)").find(l)?.groupValues?.get(1) ?: l.take(60) }).filter { it.isNotEmpty() }.joinToString(", "),
            )
        } }
        private fun short(t: String) = when { "CCS" in t -> "CCS"; "CHAdeMO" in t -> "CHAdeMO"; "Type 2" in t -> "Type 2"; "Tesla" in t || "NACS" in t -> "Tesla"; "Schuko" in t -> "Schuko"; else -> t.substringBefore(" (").ifEmpty { "?" } }
    }
}

data class Sky2(val degrees: Int, val code: Int, val wind: Int) {
    val words get() = when (code) { 0 -> tr("ясно", "clear"); 1, 2 -> tr("облачно с прояснениями", "partly cloudy"); 3 -> tr("пасмурно", "overcast"); 45, 48 -> tr("туман", "fog"); in 51..57 -> tr("морось", "drizzle"); in 61..67, in 80..82 -> tr("дождь", "rain"); in 71..77, 85, 86 -> tr("снег", "snow"); in 95..99 -> tr("гроза", "thunderstorm"); else -> "" }
    override fun toString() = "$degrees° " + words + if (wind >= 30) tr(", ветер $wind км/ч", ", wind $wind km/h") else ""
}

data class Story(val title: String, val text: String, val picture: String, val page: String)

/** Weather by Open-Meteo and short texts from Wikipedia about a place. Both need no key. */
class About(private val wire: Wire) {
    suspend fun weather(a: At): Sky2 = readWeather(wire.get("https://api.open-meteo.com/v1/forecast?latitude=${"%.2f".format(java.util.Locale.US, a.lat)}&longitude=${"%.2f".format(java.util.Locale.US, a.lon)}&current=temperature_2m,weather_code,wind_speed_10m"))
    /**
     * The article called like the place, if it lies there: a town is not told by what stands in its middle.
     * Else the article nearest to the point.
     */
    suspend fun story(s: Spot): Story? = (if (s.name.count { it.isLetter() } > 1) named(s) else null) ?: story(s.at)

    private suspend fun named(s: Spot): Story? {
        val own = if (russian) quiet { readNamed(titled(s.name, "ru"), s.at) } else null
        own?.story?.let { return it }
        val en = quiet { readNamed(titled(s.name, "en"), s.at) } ?: return null
        val ru = if (russian && en.russian.isNotEmpty()) quiet { readNamed(titled(en.russian, "ru"), s.at) }?.story else null
        return ru ?: en.story
    }
    private suspend fun titled(name: String, l: String) = wiki("https://$l.wikipedia.org/w/api.php?action=query&format=json&redirects=1&titles=${enc(name.replace('|', ' '))}&prop=extracts%7Cpageimages%7Cinfo%7Ccoordinates%7Cpageprops%7Clanglinks&ppprop=disambiguation&lllang=ru&inprop=url&exintro=1&explaintext=1&exsentences=3&piprop=thumbnail&pithumbsize=500")
    private val known = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, String>(32, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 60 })
    /** Wikipedia lets an unknown app ask ten times a minute: nothing is asked twice, and a refusal is waited out once. */
    private suspend fun wiki(url: String): String = known[url] ?: (try { wire.get(url) } catch (e: Trouble) { if (e.why != Why.BUSY) throw e; kotlinx.coroutines.delay(7_000); wire.get(url) }).also { known[url] = it }
    private suspend fun <T> quiet(f: suspend () -> T): T? = try { f() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    /** In the reader's language, else in English: many places have only that one, and one of the two may be busy. */
    suspend fun story(a: At): Story? = (if (russian) runCatching { story(a, "ru") }.onFailure { if (it is CancellationException) throw it }.getOrNull() else null) ?: story(a, "en")
    private suspend fun story(a: At, l: String): Story? { return readStory(wiki("https://$l.wikipedia.org/w/api.php?action=query&format=json&generator=geosearch&ggscoord=${a.lat}%7C${a.lon}&ggsradius=130&ggslimit=5&prop=extracts%7Cpageimages%7Cinfo&inprop=url&exintro=1&explaintext=1&exsentences=3&exlimit=5&piprop=thumbnail&pithumbsize=500")) }

    companion object {
        fun readWeather(t: String): Sky2 { val c = JSONObject(t).getJSONObject("current"); return Sky2(Math.round(c.getDouble("temperature_2m")).toInt(), c.getInt("weather_code"), c.getDouble("wind_speed_10m").toInt()) }
        class Named(val story: Story?, val russian: String)
        /** An article with the right name but far away, or a list of namesakes, is not about this place. */
        fun readNamed(t: String, at: At): Named {
            val ps = JSONObject(t).optJSONObject("query")?.optJSONObject("pages") ?: return Named(null, "")
            val p = ps.keys().asSequence().map { ps.getJSONObject(it) }.firstOrNull() ?: return Named(null, "")
            val c = p.optJSONArray("coordinates")?.optJSONObject(0)
            if (c == null || p.optJSONObject("pageprops")?.has("disambiguation") == true || Geo.metres(At(c.getDouble("lat"), c.getDouble("lon")), at) > 15_000) return Named(null, "")
            return Named(p.takeIf { it.optString("extract").length > 40 }?.let(::tell), p.optJSONArray("langlinks")?.optJSONObject(0)?.optString("*").orEmpty())
        }
        private fun tell(p: JSONObject) = Story(p.getString("title"), p.getString("extract").replace("\u0301", "").trim(), p.optJSONObject("thumbnail")?.optString("source").orEmpty(), p.optString("fullurl"))
        fun readStory(t: String): Story? {
            val ps = JSONObject(t).optJSONObject("query")?.optJSONObject("pages") ?: return null
            return ps.keys().asSequence().map { ps.getJSONObject(it) }.sortedBy { it.optInt("index", 99) }.firstOrNull { it.optString("extract").length > 40 }?.let(::tell)
        }
    }
}