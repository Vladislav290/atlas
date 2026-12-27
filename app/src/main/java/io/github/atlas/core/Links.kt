package io.github.atlas.core

import java.net.URI
import java.net.URLDecoder

/** What a shared link or text means for the map. */
sealed interface Link {
    /** A known point. [go] asks for the way there at once. */
    data class Place(val spot: Spot, val go: Boolean = false) : Link
    /** Words that have to be searched for. */
    data class Ask(val text: String, val go: Boolean = false) : Link
    /** A short link that only its own server can unfold. */
    data class Follow(val url: String) : Link
}

object Links {
    private const val NUM = """(-?\d{1,3}(?:\.\d+)?)"""
    private val pair = Regex("""^\s*$NUM\s*[,;]\s*$NUM\s*$""")
    private val at = Regex("""@$NUM,$NUM""")
    private val pin = Regex("""!3d$NUM!4d$NUM""")
    private val label = Regex("""^\s*$NUM\s*,\s*$NUM\s*\((.*)\)\s*$""")
    private val url = Regex("""(?:https?://|geo:|google\.navigation:)\S+""", RegexOption.IGNORE_CASE)
    private val short = setOf("maps.app.goo.gl", "goo.gl", "g.co", "maps.apple")

    fun shortHost(host: String?) = host?.lowercase() in short

    fun read(text: String): Link? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val found = url.find(t)?.value?.trimEnd('.', ',', ')', '"') ?: return point(t)?.let { Link.Place(dot(it)) } ?: Link.Ask(t.take(200))
        return if (found.startsWith("http", true)) web(found) else geo(t.substring(t.indexOf(found)))
    }

    private fun point(s: String?): At? = s?.let { pair.find(it) }?.let { At(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }?.takeIf { it.ok }
    private fun dot(a: At, name: String = "") = Spot(a, name.ifBlank { tr("Точка на карте", "Point on the map") })
    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
    private fun query(s: String?): Map<String, String> = s.orEmpty().split('&').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.take(it) to decode(p.substring(it + 1)) } }.toMap()

    /** Coordinates, "lat,lon(name)" or an address. */
    private fun words(s: String?, name: String = "", go: Boolean = false): Link? {
        if (s.isNullOrBlank()) return null
        label.find(s)?.let { m -> val a = At(m.groupValues[1].toDouble(), m.groupValues[2].toDouble()); if (a.ok) return Link.Place(dot(a, m.groupValues[3]), go) }
        return point(s)?.let { Link.Place(dot(it, name), go) } ?: Link.Ask(s.trim(), go)
    }

    private fun geo(s: String): Link? {
        val body = s.substringAfter(':')
        if (s.startsWith("google.navigation", true)) return words(query(body.removePrefix("//").removePrefix("?"))["q"], go = true)
        val q = query(body.substringAfter('?', ""))["q"]
        val here = point(body.substringBefore('?').substringBefore(';'))
        return words(q) ?: here?.takeIf { it.lat != 0.0 || it.lon != 0.0 }?.let { Link.Place(dot(it)) }
    }

    private fun web(s: String): Link? {
        val u = runCatching { URI(s.replace("|", "%7C").replace(" ", "%20")) }.getOrNull() ?: return null
        val host = u.host?.lowercase()?.removePrefix("www.") ?: return null
        val path = u.rawPath.orEmpty(); val q = query(u.rawQuery)
        return when {
            host in short -> Link.Follow(s)
            Regex("""^(maps\.)?google\.[a-z.]{2,6}$""").matches(host) -> google(path, q)
            host == "maps.apple.com" -> {
                val name = q["name"] ?: q["q"].orEmpty()
                q["daddr"]?.let { return words(it, go = true) } ?: q["destination"]?.let { return words(it, go = true) }
                (point(q["coordinate"]) ?: point(q["ll"]))?.let { Link.Place(dot(it, if (point(name) == null) name else "")) } ?: words(q["address"] ?: q["q"])
            }
            host == "openstreetmap.org" -> {
                val marked = if (q["mlat"] != null) point("${q["mlat"]},${q["mlon"]}") else null
                val shown = u.rawFragment?.let { Regex("""map=[\d.]+/$NUM/$NUM""").find(it) }?.let { At(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
                (marked ?: shown)?.takeIf { it.ok }?.let { Link.Place(dot(it)) }
            }
            else -> null
        }
    }

    private fun google(path: String, q: Map<String, String>): Link? {
        (q["destination"] ?: q["daddr"])?.let { return words(it, go = true) }
        val parts = path.split('/').filter { it.isNotEmpty() }.map(::decode)
        // The pin itself (!3d!4d) is more exact than the middle of the screen (@)
        fun MatchResult.at() = At(groupValues[1].toDouble(), groupValues[2].toDouble()).takeIf { it.ok }
        val exact = pin.findAll(path).lastOrNull()?.at(); val seen = at.find(path)?.at()
        val dir = parts.indexOf("dir")
        if (dir >= 0) {
            val to = parts.drop(dir + 1).takeWhile { !it.startsWith("@") && !it.startsWith("data=") }.lastOrNull()
            return if (exact != null) Link.Place(dot(exact, to.orEmpty()), true) else words(to, go = true)
        }
        val name = parts.indexOf("place").takeIf { it >= 0 }?.let { parts.getOrNull(it + 1) }?.takeIf { !it.startsWith("@") }.orEmpty()
        val best = exact ?: seen?.takeIf { name.isNotEmpty() }
        if (best != null) return Link.Place(dot(best, if (point(name) == null) name else ""))
        return words(q["query"] ?: q["q"] ?: q["ll"]) ?: words(name) ?: parts.indexOf("search").takeIf { it >= 0 }?.let { words(parts.getOrNull(it + 1)) } ?: seen?.let { Link.Place(dot(it)) }
    }
}