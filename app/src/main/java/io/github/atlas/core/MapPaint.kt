package io.github.atlas.core

import org.json.JSONArray
import org.json.JSONObject

/** The colours of the map, taken from the colours of the app. All are #RRGGBB. */
data class MapPaint(
    val dark: Boolean, val ground: String, val town: String, val green: String, val wood: String, val water: String, val waterInk: String,
    val road: String, val main: String, val motor: String, val edge: String, val house: String, val roof: String, val rail: String, val ink: String, val soft: String, val halo: String,
) {
    /** OpenStreetMap in the style of the app: calm ground, clear roads, names in the ink of the theme. */
    fun dress(all: List<JSONObject>): List<JSONObject> {
        val out = all.filter { it.optString("id") !in DROP }
        for (l in out) {
            val id = l.optString("id"); val layer = l.optString("source-layer"); val p = l.optJSONObject("paint") ?: JSONObject().also { l.put("paint", it) }
            when (l.optString("type")) {
                "background" -> p.put("background-color", ground)
                "fill" -> { p.remove("fill-pattern"); p.remove("fill-outline-color"); p.put("fill-color", when {
                    layer == "water" -> water; layer == "park" -> green; id == "landcover_wood" -> wood; id == "landcover_sand" || id == "landcover_ice" -> town; layer == "landcover" -> green
                    id in GREEN -> green; layer == "building" -> house; layer == "transportation" || layer == "aeroway" -> town; else -> town
                }); if (id == "park" || layer == "landcover") p.put("fill-opacity", 0.75) }
                "line" -> { p.put("line-color", when {
                    layer == "waterway" -> water; layer == "park" -> green; layer == "boundary" -> soft; layer == "aeroway" -> edge
                    "rail" in id -> rail; "casing" in id -> edge; "motorway" in id -> motor; "trunk" in id || "secondary" in id || "link" in id -> main; "path" in id -> edge; else -> road
                }); if (layer == "boundary") p.put("line-opacity", 0.5) }
                "symbol" -> {
                    p.put("text-color", when { layer == "waterway" || layer == "water_name" -> waterInk; layer == "place" -> ink; else -> soft }).put("text-halo-color", halo).put("text-halo-width", if (layer == "place") 1.6 else 1.2)
                    if (layer == "poi") p.put("icon-opacity", if (dark) 0.75 else 0.9)
                }
            }
        }
        // Rounded ends and joints, as everywhere else in the app
        for (l in out) if (l.optString("type") == "line" && l.optString("source-layer") == "transportation" && "rail" !in l.optString("id") && "tunnel" !in l.optString("id")) (l.optJSONObject("layout") ?: JSONObject().also { l.put("layout", it) }).put("line-join", "round").put("line-cap", if ("bridge" in l.optString("id")) "butt" else "round")
        return out
    }

    companion object {
        private val DROP = setOf("natural_earth", "landcover_wetland", "park_outline", "building-3d")
        private val GREEN = setOf("landuse_pitch", "landuse_track", "landuse_cemetery")
        /** Only for tests and as a last resort. */
        val PLAIN = MapPaint(false, "#F7F8FC", "#EEF1F8", "#D5E8D2", "#C4DEC2", "#B5DAF0", "#3C6C8C", "#FFFFFF", "#E3EAF8", "#B9CDF2", "#D5DAE5", "#E6EAF2", "#CBD3E2", "#B4BAC8", "#1A1C22", "#4A4F5C", "#FBFCFF")
    }
}
