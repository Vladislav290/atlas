package io.github.atlas.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.atlas.core.*

@Composable
private fun SheetTitle(d: Deck, text: String, note: String? = null) {
    val s = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(text, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!note.isNullOrEmpty()) Text(note, style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton({ d.feel.tick(); d.back() }) { Icon(Icons.Rounded.Close, tr("Закрыть", "Close")) }
    }
}

// ---- where I am

@Composable
private fun Act(icon: ImageVector, text: String, modifier: Modifier, on: Boolean = false, tap: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Column(modifier.press(text) { tap() }.clip(RoundedCornerShape(22.dp)).background(if (on) s.primaryContainer else s.surfaceContainerHigh).padding(vertical = 14.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(26.dp), if (on) s.onPrimaryContainer else s.primary)
        Text(text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = if (on) s.onPrimaryContainer else s.onSurface)
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String, tap: (() -> Unit)? = null) {
    val s = MaterialTheme.colorScheme
    Row(Modifier.clip(CircleShape).background(s.surfaceContainerHigh).then(if (tap != null) Modifier.clickable(onClick = tap) else Modifier).padding(12.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), s.primary); Spacer(Modifier.width(7.dp)); Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** What opens when the own dot on the map is touched: where this is, what the weather does, and what one may want here. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MeSheet(d: Deck, p: Prefs) {
    val s = MaterialTheme.colorScheme; val here by d.hands.here.collectAsState(); val sky by d.hands.sky.collectAsState(); val h = here ?: return
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp, 4.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SheetTitle(d, d.mePlace?.name ?: tr("Ты здесь", "You are here"), d.mePlace?.note)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Fact(Icons.Rounded.MyLocation, "±${h.acc.toInt().coerceAtLeast(1)} " + tr("м", "m"))
            h.alt?.let { Fact(Icons.Rounded.Terrain, "${it.toInt()} " + tr("м над морем", "m above sea")) }
            if (h.speed > 0.8f) Fact(Icons.Rounded.Speed, "${(h.speed * 3.6f).toInt()} " + tr("км/ч", "km/h"))
            sky.sumOf { it.used }.takeIf { it > 0 }?.let { n -> Fact(Icons.Rounded.SatelliteAlt, "$n " + tr(Say.plural(n.toLong(), "спутник", "спутника", "спутников"), "satellites")) }
            val c = "%.5f, %.5f".format(java.util.Locale.US, h.at.lat, h.at.lon)
            Fact(Icons.Rounded.ContentCopy, c) { d.feel.tap(); d.hands.copy(c); d.trouble = tr("Координаты скопированы", "Coordinates copied") }
        }
        d.now?.let { w ->
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(s.primaryContainer).padding(18.dp, 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${w.sky.degrees}°", style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.SemiBold), color = s.onPrimaryContainer); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(w.sky.words.replaceFirstChar { it.uppercase() } + (if (w.feels == w.sky.degrees) "" else tr("\nОщущается как ${w.feels}°", "\nFeels like ${w.feels}°")), style = MaterialTheme.typography.titleSmall, color = s.onPrimaryContainer)
                        Text(w.rain, style = MaterialTheme.typography.bodyMedium, color = s.onPrimaryContainer)
                    }
                }
                val more = listOfNotNull(d.airIndex?.let(Extras::airWords), w.sunset?.let { tr("закат в ", "sunset at ") + it.hm() }, w.sunrise?.let { tr("рассвет в ", "sunrise at ") + it.hm() }, if (w.sky.wind >= 20) tr("ветер ${w.sky.wind} км/ч", "wind ${w.sky.wind} km/h") else null)
                if (more.isNotEmpty()) Text(more.joinToString(" · ").replaceFirstChar { it.uppercase() }, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = s.onPrimaryContainer.copy(alpha = 0.8f))
            }
        }
        p.parked?.let { car ->
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(s.tertiaryContainer).clickable { d.toCar() }.padding(18.dp, 12.dp, 8.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LocalParking, null, tint = s.onTertiaryContainer); Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Машина в ", "The car is ") + Say.metres(Geo.metres(h.at, car.at)) + tr("", " away"), style = MaterialTheme.typography.titleMedium, color = s.onTertiaryContainer)
                    Text(car.note.ifEmpty { tr("Нажми, чтобы дойти до неё", "Tap to walk to it") }, style = MaterialTheme.typography.bodySmall, color = s.onTertiaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ d.unpark() }) { Icon(Icons.Rounded.Close, tr("Забыть парковку", "Forget the parking"), tint = s.onTertiaryContainer) }
            }
        }
        val me = Spot(h.at, d.mePlace?.name ?: tr("Моё место", "My place"), d.mePlace?.note.orEmpty())
        val rows = listOf(
            listOf(Triple(Icons.Rounded.LocalParking, tr("Парковка", "Parking")) { d.park() }, Triple(Icons.Rounded.Share, tr("Поделиться", "Share")) { d.feel.tap(); d.hands.share(me) }, Triple(Icons.Rounded.DepartureBoard, tr("Транспорт", "Transit")) { d.feel.tap(); d.show(me); d.departures() }, Triple(Icons.Rounded.Streetview, tr("Панорама", "Panorama")) { d.feel.tap(); d.pano(h.at) }),
            listOf(Triple(Icons.Rounded.TravelExplore, tr("Что рядом", "Nearby")) { d.feel.tap(); d.type(""); d.page = Page.SEARCH }, Triple(Icons.Rounded.Videocam, tr("Камеры", "Cameras")) { d.feel.tap(); d.cameras() }, Triple(Icons.Rounded.StarBorder, tr("Сохранить", "Save")) { d.star(me); d.trouble = tr("Место в избранном", "Saved to favourites") }, Triple(Icons.Rounded.Layers, tr("Слои", "Layers")) { d.feel.tap(); d.page = Page.LAYERS }),
        )
        for (r in rows) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for ((icon, name, act) in r) Act(icon, name, Modifier.weight(1f)) { act() } }
        Text(tr("Погода и воздух: Open-Meteo", "Weather and air: Open-Meteo"), style = MaterialTheme.typography.labelSmall, color = s.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
    }
}

// ---- map and layers

fun mapChoices(p: Prefs): List<Pair<MapKind, String>> = listOf(
    MapKind.AUTO to "Material", MapKind.DETAIL to tr("Подробная", "Detailed"), MapKind.LIGHT to tr("Светлая", "Light"), MapKind.BRIGHT to tr("Яркая", "Bright"), MapKind.DARK to tr("Тёмная", "Dark"), MapKind.NIGHT to tr("Ночь", "Night"),
    MapKind.SATELLITE to tr("Спутник", "Satellite"), MapKind.TOPO to tr("Горы", "Topo"), MapKind.CYCLOSM to tr("Вело", "Cycling"), MapKind.CLASSIC to "OSM",
) + (if (Service.TOMTOM in p.tokens) listOf(MapKind.TOMTOM to "TomTom", MapKind.TOMTOM_NIGHT to tr("TomTom ночь", "TomTom night"), MapKind.TOMTOM_PHOTO to tr("TomTom спутник", "TomTom satellite")) else emptyList()) +
    (if (Service.GOOGLE in p.tokens) listOf(MapKind.GOOGLE to "Google") else emptyList()) +
    (if (Service.MAPBOX in p.tokens) listOf(MapKind.MAPBOX to "Mapbox", MapKind.MAPBOX_PHOTO to tr("Mapbox спутник", "Mapbox satellite")) else emptyList()) +
    (if (Service.MAPTILER in p.tokens) listOf(MapKind.MAPTILER to "MapTiler", MapKind.MAPTILER_PHOTO to tr("MapTiler спутник", "MapTiler satellite"), MapKind.MAPTILER_TRAILS to tr("MapTiler тропы", "MapTiler trails"), MapKind.MAPTILER_WINTER to tr("MapTiler зима", "MapTiler winter")) else emptyList())

/** Ground, road, water, houses: enough to know a map by its colours. */
private fun paints(k: MapKind, dark: Boolean): List<Color> = when (if (k != MapKind.AUTO) k else if (dark) MapKind.DARK else MapKind.DETAIL) {
    MapKind.LIGHT -> listOf(0xFFF2F3F0, 0xFFFFFFFF, 0xFFC9D6DB, 0xFFE2E4E4); MapKind.DARK -> listOf(0xFF14181A, 0xFF4B5558, 0xFF12303A, 0xFF23282B); MapKind.NIGHT, MapKind.TOMTOM_NIGHT -> listOf(0xFF2A3350, 0xFF5B6C94, 0xFF1C2540, 0xFF4A5674)
    MapKind.SATELLITE, MapKind.MAPBOX_PHOTO, MapKind.MAPTILER_PHOTO, MapKind.TOMTOM_PHOTO -> listOf(0xFF3F5638, 0xFFE7D9A8, 0xFF1D3B4C, 0xFF8C8577)
    MapKind.TOPO, MapKind.MAPTILER_TRAILS -> listOf(0xFFDCE6C4, 0xFFE0933F, 0xFF9CC4DA, 0xFFB79C7E); MapKind.CYCLOSM -> listOf(0xFFF1EFE3, 0xFF4C6EF5, 0xFFA5D3E8, 0xFFD9CDBB)
    MapKind.MAPTILER_WINTER -> listOf(0xFFEFF6FB, 0xFFD0405A, 0xFFA8CBE4, 0xFFCAD6E0); MapKind.BRIGHT -> listOf(0xFFF8F4EA, 0xFFFFCC55, 0xFFA0C8F0, 0xFFDFD5C5)
    MapKind.GOOGLE -> listOf(0xFFF5F5F5, 0xFFAAB9C9, 0xFF90DAEE, 0xFFE8E9ED); MapKind.TOMTOM -> listOf(0xFFF6F2EA, 0xFFE8505B, 0xFFA9D3F0, 0xFFE3DCD0)
    else -> listOf(0xFFEFEADF, 0xFFFFFFFF, 0xFFA3CCDD, 0xFFDDD2C2)
}.map { Color(it) }

@Composable
private fun MapCard(k: MapKind, name: String, on: Boolean, tap: () -> Unit) {
    val s = MaterialTheme.colorScheme; val c = if (k == MapKind.AUTO) mapPaint(s, LocalDark.current).let { m -> listOf(m.ground, m.motor, m.water, m.roof).map { Color(android.graphics.Color.parseColor(it)) } } else paints(k, LocalDark.current)
    Column(Modifier.width(88.dp).press(name, sink = 0.93f, onClick = tap).semantics { selected = on }, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(88.dp, 72.dp).clip(RoundedCornerShape(20.dp)).border(if (on) 3.dp else 1.dp, if (on) s.primary else s.outlineVariant, RoundedCornerShape(20.dp))) {
            val w = size.width; val h = size.height
            drawRect(c[0])
            drawPath(Path().apply { moveTo(0f, h * 0.72f); cubicTo(w * 0.3f, h * 0.5f, w * 0.5f, h * 1.05f, w, h * 0.7f); lineTo(w, h); lineTo(0f, h); close() }, c[2])
            for ((x, y) in listOf(0.12f to 0.14f, 0.30f to 0.12f, 0.70f to 0.42f, 0.80f to 0.16f)) drawRoundRect(c[3], Offset(w * x, h * y), Size(w * 0.13f, h * 0.17f), CornerRadius(4f))
            drawLine(c[1], Offset(-4f, h * 0.45f), Offset(w * 1.05f, h * 0.3f), h * 0.075f, StrokeCap.Round); drawLine(c[1], Offset(w * 0.52f, -4f), Offset(w * 0.62f, h * 0.68f), h * 0.05f, StrokeCap.Round)
        }
        Text(name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Medium), color = if (on) s.primary else s.onSurface, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}

fun extraIcon(e: Extra) = when (e) { Extra.RAIN -> Icons.Rounded.WaterDrop; Extra.PLANES -> Icons.Rounded.Flight; Extra.RAIL -> Icons.Rounded.Train; Extra.HIKE -> Icons.Rounded.Hiking; Extra.BIKE -> Icons.AutoMirrored.Rounded.DirectionsBike; Extra.MTB -> Icons.Rounded.Landscape; Extra.SNOW -> Icons.Rounded.DownhillSkiing; Extra.SEA -> Icons.Rounded.Sailing }

@Composable
private fun LayerTile(icon: ImageVector, name: String, note: String, on: Boolean, modifier: Modifier, tap: () -> Unit) {
    val s = MaterialTheme.colorScheme; val back by animateColorAsState(if (on) s.primaryContainer else s.surfaceContainerHigh, label = "layer"); val ink = if (on) s.onPrimaryContainer else s.onSurface
    Row(modifier.press(name, onClick = tap).semantics { selected = on }.clip(RoundedCornerShape(22.dp)).background(back).padding(14.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(if (on) s.primary else s.surfaceContainerHighest), Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), if (on) s.onPrimary else s.onSurfaceVariant) }
        Column(Modifier.padding(start = 11.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(note, style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Every map and every layer in one place, one touch from the map itself. */
@Composable
fun LayersSheet(d: Deck, p: Prefs) {
    val all = mapChoices(p); val row = rememberLazyListState(all.indexOfFirst { it.first == p.map }.coerceAtLeast(0).let { (it - 1).coerceAtLeast(0) })
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(vertical = 4.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(horizontal = 16.dp)) { SheetTitle(d, tr("Карта и слои", "Map and layers")) }
        LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 18.dp)) { items(all, key = { it.first }) { (k, name) -> MapCard(k, name, p.map == k) { d.feel.tap(); d.book.set { it.copy(map = k) } } } }
        val jam = Service.TOMTOM in p.tokens || Service.GOOGLE in p.tokens
        val tiles = listOf<@Composable (Modifier) -> Unit>(
            { m -> LayerTile(Icons.Rounded.Traffic, tr("Пробки", "Traffic"), if (jam) tr("Пробки и помехи", "Jams and incidents") else tr("Нужен ключ TomTom", "Needs a TomTom key"), p.jams && jam, m) { if (jam) { d.feel.tap(); d.book.set { it.copy(jams = !it.jams) } } else { d.feel.fail(); d.trouble = tr("Вставь ключ TomTom прямо в поиск, он бесплатный", "Paste a TomTom key into the search, it is free") } } },
            { m -> LayerTile(Icons.Rounded.Apartment, tr("Дома в 3D", "3D buildings"), tr("Видны вблизи", "Seen from close up"), p.buildings, m) { d.feel.tap(); d.book.set { it.copy(buildings = !it.buildings) } } },
            { m -> LayerTile(Icons.Rounded.Terrain, tr("Рельеф", "Relief"), tr("Тени гор", "Hill shading"), p.relief, m) { d.feel.tap(); d.book.set { it.copy(relief = !it.relief) } } },
        ) + Extra.entries.map { e -> @Composable { m: Modifier -> LayerTile(extraIcon(e), e.title, e.note, e in p.extras, m) { d.extra(e) } } }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (two in tiles.chunked(2)) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (t in two) t(Modifier.weight(1f).fillMaxHeight()); if (two.size == 1) Spacer(Modifier.weight(1f)) }
        }
    }
}
