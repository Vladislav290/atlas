package io.github.atlas.core

import org.json.JSONObject
import java.util.Locale

/** One public camera. [player] shows the day in motion, or the picture of this moment when [live]. */
data class Cam(val id: String, val title: String, val at: At, val place: String, val picture: String, val player: String, val live: Boolean, val page: String)

/** Cameras of windy.com, with the owner's free key. Addresses of pictures are good for ten minutes only, so nothing is kept. */
class Cams(private val wire: Wire) {
    suspend fun near(a: At, key: String, km: Int = 50): List<Cam> =
        read(wire.signed("$HOME?nearby=${"%.3f,%.3f".format(Locale.US, a.lat, a.lon)},$km&limit=50&include=images,location,player,urls", HEADER, key)).sortedBy { Geo.metres(it.at, a) }

    companion object {
        const val HOME = "https://api.windy.com/webcams/api/v3/webcams"
        const val HEADER = "x-windy-api-key"
        /** Pictures have to be asked for again after this many seconds. */
        const val STALE = 480

        private fun safe(u: String) = u.takeIf { it.startsWith("https://") && Regex("https://([\\w-]+\\.)*windy\\.com/.*").matches(it) }.orEmpty()
        /** A player is a plain address, or an object around it in older answers. */
        private fun JSONObject.player(k: String) = safe(when (val v = opt(k)) { is String -> v; is JSONObject -> v.optString("embed"); else -> "" })

        fun read(text: String): List<Cam> {
            val a = JSONObject(text).optJSONArray("webcams") ?: return emptyList()
            return (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { w ->
                val l = w.optJSONObject("location") ?: return@mapNotNull null; val at = At(l.optDouble("latitude"), l.optDouble("longitude"))
                if (!at.ok || w.optString("status", "active") != "active") return@mapNotNull null
                val p = w.optJSONObject("player") ?: JSONObject(); val live = p.player("live"); val now = w.optJSONObject("images")?.let { it.optJSONObject("current") ?: it.optJSONObject("daylight") }
                val id = w.opt("webcamId")?.toString() ?: return@mapNotNull null
                Cam(id, w.optString("title"), at, listOf(l.optString("city"), l.optString("country")).filter { it.isNotEmpty() && it != "null" }.distinct().joinToString(", "),
                    now?.let { n -> listOf("preview", "thumbnail", "icon").map { safe(n.optString(it)) }.firstOrNull { it.isNotEmpty() } }.orEmpty(),
                    live.ifEmpty { p.player("day") }, live.isNotEmpty(), safe(w.optJSONObject("urls")?.optString("detail").orEmpty()).ifEmpty { "https://www.windy.com/webcams/$id" })
            }
        }
    }
}
