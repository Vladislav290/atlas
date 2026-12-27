package io.github.atlas.core

import org.json.JSONArray
import org.json.JSONObject

/** What the map should look like. [kind] is never AUTO here. */
data class MapLook(val kind: MapKind, val black: Boolean = false, val buildings: Boolean = true, val relief: Boolean = false, val country: String = "", val russian: Boolean = true, val sheet: String = "", val jams: String = "", val sheetCredit: String = "", val works: String = "", val extras: Set<Extra> = emptySet(), val rain: String = "", val paint: MapPaint? = null) {
    val foreign get() = kind >= MapKind.GOOGLE
    val tiler get() = kind in MapKind.MAPTILER..MapKind.MAPTILER_WINTER
    val tomtom get() = kind >= MapKind.TOMTOM
    val dark get() = kind == MapKind.MATERIAL && paint?.dark == true || kind == MapKind.DARK || kind == MapKind.NIGHT || kind == MapKind.SATELLITE || kind == MapKind.MAPBOX_PHOTO || kind == MapKind.MAPTILER_PHOTO || kind == MapKind.TOMTOM_NIGHT || kind == MapKind.TOMTOM_PHOTO

    /** The style file this look starts from. */
    val base get() = when (kind) {
        MapKind.BRIGHT -> "bright"; MapKind.LIGHT -> "positron"; MapKind.DARK -> "dark"; MapKind.NIGHT -> "fiord"; else -> "liberty"
    }

    companion object {
        fun of(p: Prefs, dark: Boolean, country: String, russian: Boolean = true, sheet: String = "", jams: String = "", sheetCredit: String = "", works: String = "", rain: String = "", paint: MapPaint? = null): MapLook {
            val own = if (paint != null) MapKind.MATERIAL else if (dark) MapKind.DARK else MapKind.DETAIL
            val l = MapLook(if (p.map != MapKind.AUTO) p.map else own, p.theme == ThemeMode.AMOLED, p.buildings, p.relief, country, russian, sheet, jams, sheetCredit, works, p.extras, rain, paint)
            // Without a working key the own map is shown, not an empty one
            return if (l.foreign && sheet.isEmpty()) l.copy(kind = own) else l
        }
    }
}

/** Builds the final map style out of an open base style: 3D houses, hill shading, true black, aerial photos, Russian place names. */
object StyleForge {
    private const val PLANET = "https://tiles.openfreemap.org/planet"

    private class Photo(val url: String, val maxZoom: Int, val credit: String)

    private val EUROPE = Photo("https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/{z}/{y}/{x}.jpg", 14, "Sentinel-2 cloudless by EOX")
    private fun wmts(base: String, layer: String, style: String, set: String, m: String = "{z}") =
        "$base?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=$layer&STYLE=$style&TILEMATRIXSET=$set&FORMAT=image/jpeg&TILEMATRIX=$m&TILEROW={y}&TILECOL={x}"

    /** Open aerial photos of the national map offices, 20 to 30 cm per pixel. Elsewhere the Sentinel satellites have to do. */
    private val NATIONAL = mapOf(
        "at" to Photo("https://mapsneu.wien.gv.at/basemap/bmaporthofoto30cm/normal/google3857/{z}/{y}/{x}.jpeg", 19, "basemap.at"),
        "ch" to Photo("https://wmts.geo.admin.ch/1.0.0/ch.swisstopo.swissimage/default/current/3857/{z}/{x}/{y}.jpeg", 19, "swisstopo"),
        "cz" to Photo("https://ags.cuzk.gov.cz/arcgis1/rest/services/ORTOFOTO_WM/MapServer/tile/{z}/{y}/{x}", 19, "ČÚZK"),
        "fr" to Photo(wmts("https://data.geopf.fr/wmts", "ORTHOIMAGERY.ORTHOPHOTOS", "normal", "PM"), 19, "IGN-F/Géoportail"),
        "nl" to Photo("https://service.pdok.nl/hwh/luchtfotorgb/wmts/v1_0/Actueel_orthoHR/EPSG:3857/{z}/{x}/{y}.jpeg", 19, "Beeldmateriaal.nl / PDOK"),
        "es" to Photo(wmts("https://www.ign.es/wmts/pnoa-ma", "OI.OrthoimageCoverage", "default", "GoogleMapsCompatible"), 19, "PNOA © IGN"),
        "pl" to Photo(wmts("https://mapy.geoportal.gov.pl/wss/service/PZGIK/ORTO/WMTS/StandardResolution", "ORTOFOTOMAPA", "default", "EPSG:3857", "EPSG:3857:{z}"), 19, "GUGiK"),
    )

    private val CREDITS = mapOf(Extra.RAIN to "RainViewer", Extra.PLANES to "adsb.lol (ODbL)", Extra.HIKE to "waymarkedtrails.org (CC BY-SA)", Extra.BIKE to "waymarkedtrails.org (CC BY-SA)", Extra.MTB to "waymarkedtrails.org (CC BY-SA)", Extra.SNOW to "opensnowmap.org (CC BY-SA)", Extra.SEA to "OpenSeaMap (CC BY-SA)")
    private val SHEETS = listOf(Extra.HIKE to "https://tile.waymarkedtrails.org/hiking/{z}/{x}/{y}.png", Extra.BIKE to "https://tile.waymarkedtrails.org/cycling/{z}/{x}/{y}.png", Extra.MTB to "https://tile.waymarkedtrails.org/mtb/{z}/{x}/{y}.png", Extra.SNOW to "https://tiles.opensnowmap.org/pistes/{z}/{x}/{y}.png", Extra.SEA to "https://tiles.openseamap.org/seamark/{z}/{x}/{y}.png")

    fun sharpPhotos(country: String) = country.lowercase() in NATIONAL

    fun credit(look: MapLook): String {
        val osm = "© OpenStreetMap"
        val map = when (look.kind) {
            MapKind.TOPO -> "$osm, SRTM | OpenTopoMap (CC-BY-SA)"
            MapKind.CLASSIC -> osm
            MapKind.CYCLOSM -> "CyclOSM (OpenStreetMap France) · $osm"
            MapKind.TOMTOM, MapKind.TOMTOM_NIGHT, MapKind.TOMTOM_PHOTO -> "© TomTom · $osm"
            MapKind.GOOGLE -> look.sheetCredit.ifEmpty { "Google Maps" } + " · $osm"
            MapKind.MAPBOX, MapKind.MAPBOX_PHOTO -> "© Mapbox" + (if (look.kind == MapKind.MAPBOX_PHOTO) " © Maxar" else "") + " · $osm"
            MapKind.MAPTILER, MapKind.MAPTILER_PHOTO, MapKind.MAPTILER_TRAILS, MapKind.MAPTILER_WINTER -> "© MapTiler © OpenStreetMap contributors"
            MapKind.SATELLITE -> listOfNotNull(NATIONAL[look.country.lowercase()]?.credit, EUROPE.credit, "OpenFreeMap © OpenMapTiles", osm).joinToString(" · ")
            else -> "OpenFreeMap © OpenMapTiles · $osm"
        }
        return map + (if (look.relief) " · Mapzen terrain" else "") + (if ("tomtom" in look.jams && !look.tomtom) " · © TomTom" else "") + look.extras.mapNotNull { CREDITS[it] }.distinct().joinToString("") { " · $it" }
    }

    /** Puts [new] below the houses and the names, so that both stay readable. */
    private fun under(all: List<JSONObject>, new: List<JSONObject>): List<JSONObject> { val at = all.indexOfFirst { it.optString("id") == "houses" || it.optString("type") == "symbol" }.let { if (it < 0) all.size else it }; return all.take(at) + new + all.drop(at) }

    fun forge(baseText: String, look: MapLook): String {
        val style = JSONObject(baseText)
        val sources = style.getJSONObject("sources")
        var layers = (0 until style.getJSONArray("layers").length()).map { style.getJSONArray("layers").getJSONObject(it) }
        fun raster(p: Photo) = JSONObject().put("type", "raster").put("tiles", JSONArray(listOf(p.url))).put("tileSize", 256).put("maxzoom", p.maxZoom).put("attribution", p.credit)
        fun picture(id: String) = JSONObject().put("id", id).put("type", "raster").put("source", id)

        when (look.kind) {
            MapKind.TOPO, MapKind.CLASSIC, MapKind.CYCLOSM -> {
                val topo = look.kind == MapKind.TOPO
                sources.put("sheet", raster(Photo(if (topo) "https://tile.opentopomap.org/{z}/{x}/{y}.png" else if (look.kind == MapKind.CYCLOSM) "https://a.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png" else "https://tile.openstreetmap.org/{z}/{x}/{y}.png", if (topo) 17 else 19, credit(look))))
                layers = listOf(JSONObject().put("id", "ground").put("type", "background").put("paint", JSONObject().put("background-color", "#e9e5dc")), picture("sheet"))
            }
            MapKind.SATELLITE -> {
                sources.put("space", raster(EUROPE))
                val sharp = NATIONAL[look.country.lowercase()]
                if (sharp != null) sources.put("photo", raster(sharp))
                val names = layers.filter { it.optString("type") == "symbol" && it.optString("source-layer") in setOf("place", "transportation_name", "water_name") }.onEach { l ->
                    val paint = l.optJSONObject("paint") ?: JSONObject().also { l.put("paint", it) }
                    paint.put("text-color", "#ffffff").put("text-halo-color", "rgba(0,0,0,0.75)").put("text-halo-width", 1.6).put("text-halo-blur", 0.4)
                }
                val roads = JSONObject().put("id", "photo-roads").put("type", "line").put("source", "openmaptiles").put("source-layer", "transportation").put("minzoom", 11)
                    .put("filter", JSONArray("""["in",["get","class"],["literal",["motorway","trunk","primary","secondary","tertiary"]]]"""))
                    .put("paint", JSONObject().put("line-color", "rgba(255,236,190,0.55)").put("line-width", JSONArray("""["interpolate",["exponential",1.5],["zoom"],11,0.7,18,9]""")))
                layers = listOf(JSONObject().put("id", "ground").put("type", "background").put("paint", JSONObject().put("background-color", "#0b1210")), picture("space")) +
                    listOfNotNull(if (sharp != null) picture("photo").put("minzoom", 10) else null) + roads + names
            }
            MapKind.GOOGLE, MapKind.MAPBOX, MapKind.MAPBOX_PHOTO, MapKind.MAPTILER, MapKind.MAPTILER_PHOTO, MapKind.MAPTILER_TRAILS, MapKind.MAPTILER_WINTER, MapKind.TOMTOM, MapKind.TOMTOM_NIGHT, MapKind.TOMTOM_PHOTO -> {
                val google = look.kind == MapKind.GOOGLE || look.kind == MapKind.TOMTOM_PHOTO
                sources.put("sheet", raster(Photo(look.sheet, if (look.kind == MapKind.TOMTOM_PHOTO) 19 else if (google) 21 else 20, credit(look))).put("tileSize", if (google) 256 else 512))
                layers = listOf(JSONObject().put("id", "ground").put("type", "background").put("paint", JSONObject().put("background-color", "#e9e5dc")), picture("sheet"))
            }
            else -> Unit
        }
        val paint = if (look.kind == MapKind.MATERIAL) look.paint ?: MapPaint.PLAIN else null
        if (paint != null) layers = paint.dress(layers)
        // The open dark style is meant as a backdrop; here streets and names have to be readable at night
        if (look.kind == MapKind.DARK) for (l in layers) {
            val paint = l.optJSONObject("paint") ?: continue
            val id = l.optString("id")
            when {
                l.optString("type") == "line" && id.startsWith("highway") -> paint.put("line-color", when { "motorway" in id && "casing" !in id -> "#6b6149"; "major" in id && "casing" !in id -> "#4b5558"; "casing" in id -> "#15191a"; else -> "#343b3e" })
                l.optString("type") == "line" && id.startsWith("railway") -> paint.put("line-color", "#2b3133")
                l.optString("type") == "symbol" && paint.has("text-color") -> paint.put("text-color", if (l.optString("source-layer") == "place") "#dfe9e6" else "#9fb0ab").put("text-halo-color", "rgba(0,0,0,0.85)").put("text-halo-width", 1.2)
                id == "water" -> paint.put("fill-color", "#12303a")
                id == "waterway" -> paint.put("line-color", "#12303a")
            }
        }
        if (look.black && look.kind == MapKind.DARK) for (l in layers) {
            val paint = l.optJSONObject("paint") ?: continue
            when {
                l.optString("type") == "background" -> paint.put("background-color", "#000000")
                l.optString("id") == "water" -> paint.put("fill-color", "#0a2229")
                l.optString("source-layer") in setOf("landuse", "landcover", "park") -> paint.put("fill-color", "#050a07")
            }
        }
        if (look.russian) for (l in layers) if (l.optString("source-layer") == "place") l.optJSONObject("layout")?.takeIf { it.has("text-field") }
            ?.put("text-field", JSONArray("""["coalesce",["get","name:ru"],["get","name:latin"],["get","name"]]"""))

        if (look.relief && look.kind != MapKind.TOPO) {
            sources.put("hills", JSONObject().put("type", "raster-dem").put("tiles", JSONArray(listOf("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"))).put("encoding", "terrarium").put("tileSize", 256).put("maxzoom", 14))
            val shade = JSONObject().put("id", "hills").put("type", "hillshade").put("source", "hills").put(
                "paint",
                JSONObject().put("hillshade-exaggeration", if (look.dark) 0.65 else 0.45).put("hillshade-shadow-color", if (look.dark) "#000000" else "#4a4338")
                    .put("hillshade-highlight-color", if (look.dark) "#5d6b66" else "#ffffff").put("hillshade-accent-color", if (look.dark) "#101614" else "#8a8272"),
            )
            val at = layers.indexOfFirst { it.optString("type") in setOf("line", "symbol", "fill-extrusion") || it.optString("id").startsWith("building") }.let { if (it < 0) layers.size else it }
            layers = layers.take(at) + shade + layers.drop(at)
        }

        layers = layers.filter { it.optString("type") != "fill-extrusion" }
        if (look.buildings) {
            if (!sources.has("openmaptiles")) sources.put("openmaptiles", JSONObject().put("type", "vector").put("url", PLANET))
            val (low, high) = when {
                paint != null -> paint.house to paint.roof
                look.kind == MapKind.SATELLITE -> "#d8d4cb" to "#f4f1ea"
                look.black && look.kind == MapKind.DARK -> "#14181a" to "#3a464a"
                look.kind == MapKind.DARK -> "#23282b" to "#4a565b"
                look.kind == MapKind.NIGHT -> "#4a5674" to "#7f90b5"
                look.kind == MapKind.LIGHT -> "#e3e6e6" to "#c3cccd"
                else -> "#e8e1d6" to "#cdbfae"
            }
            val houses = JSONObject().put("id", "houses").put("type", "fill-extrusion").put("source", "openmaptiles").put("source-layer", "building").put("minzoom", 14)
                .put("filter", JSONArray("""["!",["has","hide_3d"]]""")).put(
                    "paint",
                    JSONObject().put("fill-extrusion-color", JSONArray("""["interpolate",["linear"],["coalesce",["get","render_height"],5],0,"$low",60,"$high"]"""))
                        // They grow out of the ground while zooming in
                        .put("fill-extrusion-height", JSONArray("""["interpolate",["linear"],["zoom"],14,0,15.2,["coalesce",["get","render_height"],5]]"""))
                        .put("fill-extrusion-base", JSONArray("""["interpolate",["linear"],["zoom"],14,0,15.2,["coalesce",["get","render_min_height"],0]]"""))
                        .put("fill-extrusion-opacity", if (look.kind == MapKind.SATELLITE) 0.55 else 0.9),
                )
            val at = layers.indexOfFirst { it.optString("type") == "symbol" }.let { if (it < 0) layers.size else it }
            layers = layers.take(at) + houses + layers.drop(at)
        }
        if (look.jams.isNotEmpty()) {
            sources.put("jams", raster(Photo(look.jams, 20, "")).put("tileSize", if ("tileSize=512" in look.jams) 512 else 256))
            if (look.works.isNotEmpty()) sources.put("works", raster(Photo(look.works, 20, "")).put("tileSize", 512))
            layers = under(layers, listOfNotNull(picture("jams").put("paint", JSONObject().put("raster-opacity", 0.9)), if (look.works.isNotEmpty()) picture("works") else null))
        }
        val more = ArrayList<JSONObject>()
        for ((e, url) in SHEETS) if (e in look.extras) { val id = "extra-${e.name.lowercase()}"; sources.put(id, raster(Photo(url, 18, ""))); more += picture(id).put("paint", JSONObject().put("raster-opacity", 0.9)) }
        if (Extra.RAIL in look.extras) {
            // The railways are in the open map data already; here they only get a colour that is seen from far away
            if (!sources.has("openmaptiles")) sources.put("openmaptiles", JSONObject().put("type", "vector").put("url", PLANET))
            fun rail(id: String, color: Any, wide: String) = JSONObject().put("id", id).put("type", "line").put("source", "openmaptiles").put("source-layer", "transportation").put("minzoom", 7)
                .put("filter", JSONArray("""["in",["get","class"],["literal",["rail","transit"]]]""")).put("layout", JSONObject().put("line-join", "round").put("line-cap", "round"))
                .put("paint", JSONObject().put("line-color", color).put("line-width", JSONArray(wide)))
            more += rail("rail-edge", if (look.dark) "#0b0f10" else "#ffffff", """["interpolate",["exponential",1.4],["zoom"],7,2.2,12,4.5,17,9]""")
            more += rail("rail-line", JSONArray("""["match",["get","subclass"],"tram","#ea7317","subway","#3b82f6","light_rail","#22a06b","funicular","#8b5cf6","#e0344b"]"""), """["interpolate",["exponential",1.4],["zoom"],7,1.1,12,2.6,17,5.5]""")
        }
        if (Extra.RAIN in look.extras && look.rain.isNotEmpty()) { sources.put("rain", raster(Photo(look.rain, 7, "")).put("tileSize", 512)); more += picture("rain").put("paint", JSONObject().put("raster-opacity", 0.65).put("raster-fade-duration", 300)) }
        layers = under(layers, more)
        val used = layers.mapNotNull { it.optString("source").ifEmpty { null } }.toSet()
        for (k in sources.keys().asSequence().toList()) if (k !in used) sources.remove(k)
        return style.put("layers", JSONArray(layers)).toString()
    }
}