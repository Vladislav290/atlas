package io.github.atlas.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.atlas.core.*
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.abs

/** One coloured line on the map. */
data class Strip(val line: List<At>, val color: Color, val dashed: Boolean = false, val faint: Boolean = false)

/** A wish to move the camera; a new [n] repeats it. */
data class Focus(val n: Int, val points: List<At>, val zoom: Double = 16.0)

/** A small sign on the map, for example a price. */
data class Tag(val id: String, val at: At, val text: String, val color: Color, val ink: Color)

data class MapView3(
    val look: MapLook, val here: Here?, val nav: Nav?, val pin: At?, val strips: List<Strip>, val focus: Focus?, val follow: Boolean, val tilt: Float, val hz: Int, val top: Dp, val bottom: Dp, val tags: List<Tag> = emptyList(), val air: List<Plane> = emptyList(),
    /** Another page covers the map: nothing on it moves. */
    val covered: Boolean = false,
)

/** Tests put a drawn stand-in here: the real map needs a GPU and the network. */
val LocalMapStandIn = staticCompositionLocalOf<(@Composable (MapView3, Modifier) -> Unit)?> { null }

private fun At.ll() = LatLng(lat, lon)
private fun At.pt() = Point.fromLngLat(lon, lat)
private fun hex(c: Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)
private val none get() = FeatureCollection.fromFeatures(emptyList<Feature>())

@Composable
fun MapPane(v: MapView3, accent: Color, modifier: Modifier = Modifier, onTilt: (Float) -> Unit, onHand: () -> Unit, onHold: (At) -> Unit, onCentre: (At, Double) -> Unit, onTag: (String) -> Unit = {}) {
    LocalMapStandIn.current?.let { it(v, modifier); return }
    val c = LocalContext.current; val density = LocalDensity.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val tilted by rememberUpdatedState(onTilt); val hand by rememberUpdatedState(onHand); val hold by rememberUpdatedState(onHold); val centre by rememberUpdatedState(onCentre); val tagged by rememberUpdatedState(onTag)
    val view = remember {
        MapLibre.getInstance(c)
        MapView(c, MapLibreMapOptions.createFromAttributes(c).logoEnabled(false).attributionEnabled(false).compassEnabled(false).maxPitchPreference(MAX_TILT.toDouble())
            .camera(CameraPosition.Builder().target(LatLng(47.8, 13.04)).zoom(4.5).build())).apply { onCreate(null) }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart(); Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause(); Lifecycle.Event.ON_STOP -> view.onStop(); else -> Unit
            }
        }
        owner.lifecycle.addObserver(watch)
        view.getMapAsync { m ->
            var byHand = false
            m.addOnCameraMoveStartedListener { why -> byHand = why == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE; if (byHand) hand() }
            m.addOnCameraMoveListener { if (byHand) tilted(m.cameraPosition.tilt.toFloat()) }
            m.addOnCameraIdleListener { m.cameraPosition.target?.let { centre(At(it.latitude, it.longitude), m.cameraPosition.zoom) } }
            m.addOnMapClickListener { at -> val x = m.projection.toScreenLocation(at); val r = 14 * density.density; m.queryRenderedFeatures(android.graphics.RectF(x.x - r, x.y - r, x.x + r, x.y + r), "tags", "air", "me").firstOrNull()?.getStringProperty("id")?.let { tagged(it); true } ?: false }
            m.addOnMapLongClickListener { hold(At(it.latitude, it.longitude)); true }
            map = m
        }
        onDispose { owner.lifecycle.removeObserver(watch); view.onPause(); view.onStop(); view.onDestroy() }
    }
    AndroidView({ view }, modifier.background(if (v.look.dark) Color(0xFF0B0F0E) else Color(0xFFE9E6DF)))

    LaunchedEffect(map, v.look) {
        val m = map ?: return@LaunchedEffect
        val base = c.assets.open("styles/${v.look.base}.json").bufferedReader().use { it.readText() }
        style = null
        m.setStyle(Style.Builder().fromJson(StyleForge.forge(base, v.look))) { s -> s.dress(density.density, accent); style = s }
    }
    LaunchedEffect(style, accent) { style?.let { it.addImage("me", puck(density.density, accent, false)); it.addImage("arrow", puck(density.density, accent, true)); it.addImage("pin", drop(density.density, accent)) } }
    LaunchedEffect(style, v.strips) {
        (style?.getSource("ways") as? GeoJsonSource)?.setGeoJson(FeatureCollection.fromFeatures(v.strips.filter { it.line.size > 1 }.map { s ->
            Feature.fromGeometry(LineString.fromLngLats(s.line.map { it.pt() })).apply { addStringProperty("color", hex(s.color)); addBooleanProperty("dash", s.dashed); addBooleanProperty("faint", s.faint) }
        }))
    }
    LaunchedEffect(style, v.tags) {
        val s = style ?: return@LaunchedEffect
        // One picture serves all stations with the same price
        val looks = v.tags.associateBy { "tag-${it.text}-${it.color.toArgb()}" }; for ((k, t) in looks) s.addImage(k, label(t, density.density))
        (s.getSource("tags") as? GeoJsonSource)?.setGeoJson(FeatureCollection.fromFeatures(v.tags.mapIndexed { i, t -> Feature.fromGeometry(t.at.pt()).apply { addStringProperty("id", t.id); addStringProperty("icon", "tag-${t.text}-${t.color.toArgb()}"); addNumberProperty("rank", i) } }))
    }
    LaunchedEffect(style, v.air) { (style?.getSource("air") as? GeoJsonSource)?.setGeoJson(FeatureCollection.fromFeatures(v.air.map { p -> Feature.fromGeometry(p.at.pt()).apply { addStringProperty("id", "air-" + p.id); addNumberProperty("turn", p.course) } })) }
    LaunchedEffect(style, v.pin) { (style?.getSource("pin") as? GeoJsonSource)?.setGeoJson(v.pin?.let { FeatureCollection.fromFeature(Feature.fromGeometry(it.pt())) } ?: none) }

    // Our own position glides from fix to fix instead of jumping once a second
    val spot = v.nav?.at ?: v.here?.at; val course = v.nav?.course ?: v.here?.course
    var shown by remember { mutableStateOf<At?>(null) }
    LaunchedEffect(style, spot, course, v.covered) {
        if (v.covered) return@LaunchedEffect
        val src = style?.getSource("me") as? GeoJsonSource ?: return@LaunchedEffect
        val to = spot ?: return@LaunchedEffect; val from = shown
        fun put(a: At) { shown = a; src.setGeoJson(Feature.fromGeometry(a.pt()).apply { addStringProperty("icon", if (course != null) "arrow" else "me"); addNumberProperty("turn", course ?: 0f); addStringProperty("id", "me") }) }
        val far = from?.let { Geo.metres(it, to) } ?: 1e9
        val acc = v.here?.acc ?: 5f
        if (from == null || far > 400) put(to) else if (!Calm.worth(from, to, acc, v.here?.speed ?: 0f, v.nav != null)) { if (course != null) put(from) } else { var drawn = 0L; Animatable(0f).animateTo(1f, tween(950, easing = LinearEasing)) { val now = System.nanoTime(); if (value < 1f && now - drawn < 33_000_000) return@animateTo; drawn = now; put(At(from.lat + (to.lat - from.lat) * value, from.lon + (to.lon - from.lon) * value)) } }
    }
    LaunchedEffect(style, v.here, v.nav == null) {
        val h = v.here?.takeIf { v.nav == null && it.acc > 8 }
        (style?.getSource("halo") as? GeoJsonSource)?.setGeoJson(h?.let { FeatureCollection.fromFeature(Feature.fromGeometry(Polygon.fromLngLats(listOf(Geo.ring(it.at, it.acc.toDouble()).map { p -> p.pt() })))) } ?: none)
    }

    fun pad(m: MapLibreMap, low: Dp = v.bottom, high: Dp = v.top) = with(density) { m.setPadding(0, high.roundToPx(), 0, low.roundToPx()) }
    LaunchedEffect(map, v.focus) {
        val m = map ?: return@LaunchedEffect; val f = v.focus ?: return@LaunchedEffect
        if (f.points.isEmpty()) return@LaunchedEffect
        pad(m); val side = with(density) { 48.dp.roundToPx() }
        if (f.points.size == 1) m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(f.points[0].ll()).zoom(f.zoom).tilt(v.tilt.toDouble()).bearing(m.cameraPosition.bearing).build()), 1100)
        else m.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(f.points.map { it.ll() }).build(), m.cameraPosition.bearing, v.tilt.toDouble(), side, side, side, side), 1100)
    }
    var centred by remember { mutableStateOf<At?>(null) }
    LaunchedEffect(v.follow, v.nav == null) { centred = null }
    LaunchedEffect(map, v.follow, spot, course, v.covered) {
        val m = map ?: return@LaunchedEffect
        if (!v.follow || spot == null || v.covered) return@LaunchedEffect
        val n = v.nav
        if (n == null && !Calm.worth(centred, spot, v.here?.acc ?: 5f, v.here?.speed ?: 0f, false)) return@LaunchedEffect
        centred = spot
        if (n == null) { pad(m); m.easeCamera(CameraUpdateFactory.newLatLngZoom(spot.ll(), if (m.cameraPosition.zoom < 14.5) 16.3 else m.cameraPosition.zoom), 900); return@LaunchedEffect }
        // The faster we go and the farther the turn, the more road is shown
        pad(m, high = v.top + 150.dp)
        val zoom = when { n.toNext < 150 -> 17.6; n.toNext < 600 -> 16.8; n.toNext < 3000 -> 15.8; else -> 14.8 }
        m.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(spot.ll()).zoom(zoom).bearing(n.course.toDouble()).tilt(v.tilt.toDouble()).build()), 1000, false)
    }
    LaunchedEffect(map, v.tilt) { map?.let { if (abs(it.cameraPosition.tilt - v.tilt) > 0.2) it.moveCamera(CameraUpdateFactory.tiltTo(v.tilt.toDouble())) } }
    LaunchedEffect(map, v.hz) { if (map != null) view.setMaximumFps(v.hz) }
}

private fun Style.dress(d: Float, accent: Color) {
    for (n in listOf("halo", "ways", "air", "tags", "pin", "me")) addSource(GeoJsonSource(n))
    addImage("me", puck(d, accent, false)); addImage("arrow", puck(d, accent, true)); addImage("pin", drop(d, accent))
    // Ways run under the names of streets and places
    val names = layers.firstOrNull { it is SymbolLayer }?.id
    fun put(l: org.maplibre.android.style.layers.Layer) = if (names != null) addLayerBelow(l, names) else addLayer(l)
    val round = arrayOf(lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
    val wide = interpolate(exponential(1.4f), zoom(), stop(8, 4f), stop(14, 7f), stop(18, 17f))
    val edge = interpolate(exponential(1.4f), zoom(), stop(8, 6.5f), stop(14, 10.5f), stop(18, 22f))
    put(FillLayer("halo", "halo").withProperties(fillColor(hex(accent)), fillOpacity(0.14f)))
    put(LineLayer("way-faint", "ways").withFilter(all(eq(get("faint"), true), eq(get("dash"), false))).withProperties(lineColor(toColor(get("color"))), lineWidth(wide), lineOpacity(0.38f), *round))
    put(LineLayer("way-edge", "ways").withFilter(all(eq(get("faint"), false), eq(get("dash"), false))).withProperties(lineColor("#FFFFFF"), lineWidth(edge), lineOpacity(0.92f), *round))
    put(LineLayer("way", "ways").withFilter(all(eq(get("faint"), false), eq(get("dash"), false))).withProperties(lineColor(toColor(get("color"))), lineWidth(wide), *round))
    put(LineLayer("way-foot", "ways").withFilter(eq(get("dash"), true)).withProperties(lineColor(toColor(get("color"))), lineWidth(6f), lineDasharray(arrayOf(0.1f, 1.8f)), *round))
    addImage("plane", planeSign(d)); addLayer(SymbolLayer("air", "air").withProperties(iconImage("plane"), iconRotate(get("turn")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP), iconAllowOverlap(true), iconIgnorePlacement(true)))
    // The first ones, the cheapest or nearest, win where signs would cover each other
    addLayer(SymbolLayer("tags", "tags").withProperties(iconImage(get("icon")), iconAnchor(Property.ICON_ANCHOR_BOTTOM), symbolSortKey(get("rank")), iconPadding(1f)))
    addLayer(SymbolLayer("pin", "pin").withProperties(iconImage("pin"), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true)))
    addLayer(SymbolLayer("me", "me").withProperties(iconImage(get("icon")), iconRotate(get("turn")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP), iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP), iconAllowOverlap(true), iconIgnorePlacement(true)))
}

/** This phone: a dot when still, an arrow while moving. */
internal fun puck(d: Float, accent: Color, arrow: Boolean): Bitmap {
    val n = (if (arrow) 46 else 30) * d; val b = Bitmap.createBitmap(n.toInt(), n.toInt(), Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val x = n / 2
    p.color = -1; p.setShadowLayer(3f * d, 0f, d, 0x55000000)
    if (arrow) {
        fun kite(k: Float) = Path().apply { moveTo(x, x - 18 * d * k); lineTo(x + 14 * d * k, x + 15 * d * k); lineTo(x, x + 8 * d * k); lineTo(x - 14 * d * k, x + 15 * d * k); close() }
        p.strokeJoin = Paint.Join.ROUND; p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 5 * d; cv.drawPath(kite(0.9f), p)
        p.clearShadowLayer(); p.color = accent.toArgb(); p.strokeWidth = d; cv.drawPath(kite(0.9f), p)
    } else { cv.drawCircle(x, x, 11 * d, p); p.clearShadowLayer(); p.color = accent.toArgb(); cv.drawCircle(x, x, 7.5f * d, p) }
    return b
}

/** An aircraft from above, nose up. */
internal fun planeSign(d: Float): Bitmap {
    val b = Bitmap.createBitmap((34 * d).toInt(), (34 * d).toInt(), Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val path = Path().apply { for ((i, xy) in listOf(17f to 3f, 19f to 7f, 19f to 13f, 31f to 21f, 31f to 24f, 19f to 20f, 18.6f to 27f, 22f to 30f, 22f to 32f, 17f to 30.6f, 12f to 32f, 12f to 30f, 15.4f to 27f, 15f to 20f, 3f to 24f, 3f to 21f, 15f to 13f, 15f to 7f).withIndex()) if (i == 0) moveTo(xy.first * d, xy.second * d) else lineTo(xy.first * d, xy.second * d); close() }
    p.strokeJoin = Paint.Join.ROUND; p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 3 * d; p.color = -1; p.setShadowLayer(2 * d, 0f, d, 0x66000000); cv.drawPath(path, p)
    p.clearShadowLayer(); p.style = Paint.Style.FILL; p.color = 0xFF0F4C81.toInt(); cv.drawPath(path, p)
    return b
}

internal fun label(t: Tag, d: Float): Bitmap {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13.5f * d; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    val w = p.measureText(t.text) + 18 * d; val h = 26 * d; val b = Bitmap.createBitmap((w + 8 * d).toInt(), (h + 14 * d).toInt(), Bitmap.Config.ARGB_8888); val cv = Canvas(b); val x = b.width / 2f; val y = 4 * d
    fun shape(g: Float) { cv.drawRoundRect(x - w / 2 + g, y + g, x + w / 2 - g, y + h - g, 13 * d, 13 * d, p); cv.drawPath(Path().apply { moveTo(x - 6 * d + g, y + h - g - d); lineTo(x, y + h + 7 * d - g * 1.6f); lineTo(x + 6 * d - g, y + h - g - d); close() }, p) }
    p.color = -1; p.setShadowLayer(3 * d, 0f, d, 0x55000000); shape(0f); p.clearShadowLayer(); p.color = t.color.toArgb(); shape(2 * d)
    p.color = t.ink.toArgb(); cv.drawText(t.text, x, y + h / 2 - (p.ascent() + p.descent()) / 2, p)
    return b
}

internal fun drop(d: Float, accent: Color): Bitmap {
    val b = Bitmap.createBitmap((40 * d).toInt(), (50 * d).toInt(), Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val x = 20 * d; val y = 20 * d
    fun shape(r: Float, tip: Float) { cv.drawPath(Path().apply { moveTo(x - r * 0.72f, y + r * 0.7f); lineTo(x, tip); lineTo(x + r * 0.72f, y + r * 0.7f); close() }, p); cv.drawCircle(x, y, r, p) }
    p.color = -1; p.setShadowLayer(3f * d, 0f, d, 0x55000000); shape(16 * d, 46 * d)
    p.clearShadowLayer(); p.color = accent.toArgb(); shape(13 * d, 41 * d)
    p.color = -1; cv.drawCircle(x, y, 4.8f * d, p)
    return b
}