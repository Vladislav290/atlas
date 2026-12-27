package io.github.atlas.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.atlas.core.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val HM = DateTimeFormatter.ofPattern("HH:mm")
fun Instant.hm(): String = HM.format(atZone(ZoneId.systemDefault()))

@Composable
fun AtlasScreens(d: Deck) {
    val p by d.book.prefs.collectAsState(); val nav by d.session.nav.collectAsState(); val route by d.session.route.collectAsState(); val here by d.hands.here.collectAsState()
    val s = MaterialTheme.colorScheme; val dark = LocalDark.current
    val sheetUrl = d.sheet(p); val flow = d.flow(p); val works = d.works(p)
    val look = remember(p.map, p.theme, p.buildings, p.relief, dark, sheetUrl, flow, works, p.extras, d.rain, d.googleCredit, s) { MapLook.of(p, dark, d.hands.country(), russian, sheetUrl, flow, d.googleCredit, works, d.rain, mapPaint(s, dark)) }
    val strips = remember(route, nav == null, d.ways, d.trips, d.chosen, s.primary) {
        val r = route
        when {
            r != null && nav != null -> listOf(Strip(r.line, s.primary, r.ride == Ride.WALK))
            d.ways.isNotEmpty() -> d.ways.mapIndexed { i, w -> Strip(w.line, s.primary, w.ride == Ride.WALK, i != d.chosen) }.sortedByDescending { it.faint }
            else -> d.trips.getOrNull(d.chosen)?.legs?.map { l -> Strip(l.path.ifEmpty { listOf(l.from.at, l.to.at) }, if (l.walk) s.onSurfaceVariant else lineColor(l), l.walk) } ?: emptyList()
        }
    }
    val sheet = d.page == Page.PLACE || d.page == Page.WAYS || d.page == Page.STATIONS || d.page == Page.CAMERAS || d.page == Page.ME || d.page == Page.LAYERS
    val tags = remember(d.stations, d.cams, d.best, d.page, dark, p.parked) { if (d.page == Page.STATIONS) stationTags(d.ordered(), d.pumps, dark) else if (d.page == Page.CAMERAS) d.cams.mapIndexed { i, x -> Tag(x.id, x.at, "${i + 1}", if (x.live) Color(0xFFD40F14) else Color(0xFF6D28D9), Color.White) } else listOfNotNull(p.parked?.let { Tag("car", it.at, "P", Color(0xFF1D4ED8), Color.White) }) }
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(life) { life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { while (true) { kotlinx.coroutines.delay(5_000); d.refresh() } } }
    LaunchedEffect(life, nav == null) { life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { if (nav == null) while (true) { d.weatherHere(); kotlinx.coroutines.delay(60_000) } } }
    LaunchedEffect(life, Extra.PLANES in p.extras) { if (Extra.PLANES !in p.extras) d.noPlanes() else life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { while (true) { d.planes(); kotlinx.coroutines.delay(10_000) } } }
    LaunchedEffect(life, Extra.RAIN in p.extras) { if (Extra.RAIN in p.extras) life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { while (true) { d.radar(); kotlinx.coroutines.delay(300_000) } } }
    LaunchedEffect(d.covered()) { d.hands.mapSeen(!d.covered()) }
    val tall = LocalConfiguration.current.screenHeightDp.dp
    Box(Modifier.fillMaxSize().background(s.background)) {
        MapPane(
            MapView3(look, here, nav, d.session.to?.at ?: d.spot?.at, strips, d.focus, d.follow, d.tilt, p.hz, if (nav != null) 150.dp else 96.dp, if (sheet) tall * 0.42f else if (nav != null) 120.dp else 40.dp, tags, d.air, d.covered()),
            s.primary, Modifier.fillMaxSize(), onTilt = { d.tilt = it }, onHand = { d.follow = false }, onHold = d::drop, onCentre = d::centre, onTag = d::touched,
        )
        Row(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 14.dp, end = 90.dp, bottom = if (nav != null) 108.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // MapTiler gives its free maps for its sign and its name, both with a link
            if (look.tiler) { Image(androidx.compose.ui.res.painterResource(io.github.atlas.R.drawable.maptiler), "MapTiler", Modifier.size(67.dp, 20.dp).clickable { d.hands.open("https://www.maptiler.com") }); Spacer(Modifier.width(8.dp)) }
            Text(StyleForge.credit(look), if (look.tiler) Modifier.clickable { d.hands.open("https://www.maptiler.com/copyright/") } else Modifier, style = MaterialTheme.typography.labelSmall, color = (if (look.dark) Color.White else Color.Black).copy(alpha = if (look.tiler) 0.8f else 0.55f), maxLines = if (p.extras.isEmpty()) 1 else 2, overflow = TextOverflow.Ellipsis)
        }
        // The weather is there without being asked for; it opens the page about this place
        AnimatedVisibility(nav == null && d.page == Page.HOME && d.now != null, Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 14.dp, bottom = if (p.extras.isEmpty()) 30.dp else 42.dp), enter = fadeIn(), exit = fadeOut()) { d.now?.let { w ->
            Row(Modifier.press(tr("Погода и место", "Weather and place")) { d.mePage() }.shadow(6.dp, CircleShape).clip(CircleShape).background(s.surfaceContainerHigh).padding(16.dp, 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${w.sky.degrees}°", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = s.primary); Spacer(Modifier.width(9.dp))
                Text(if (w.rainIn != null && w.rainIn > 0) tr("осадки через ${w.rainIn} мин", "rain in ${w.rainIn} min") else w.sky.words, style = MaterialTheme.typography.labelLarge)
            }
        } }

        if (d.page != Page.ASK) Column(if (sheet) Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 24.dp, end = 12.dp) else Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).offset(y = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TiltDial(d.tilt, { d.tilt = it })
            if (!sheet) RoundButton(Icons.Rounded.Layers, tr("Карта и слои", "Map and layers"), Modifier.shadow(6.dp, CircleShape), size = 52.dp, on = p.extras.isNotEmpty()) { d.feel.tap(); d.page = Page.LAYERS }
            RoundButton(Icons.Rounded.MyLocation, tr("Где я", "Where am I"), size = 52.dp, on = d.follow && here != null) { d.feel.tap(); d.toMe() }
            if (nav != null && !sheet) {
                RoundButton(Icons.Rounded.Route, tr("Весь маршрут", "Whole route"), size = 52.dp) { d.overview() }
                RoundButton(Icons.Rounded.AddLocationAlt, tr("Заехать по пути", "Add a stop"), size = 52.dp) { d.feel.tap(); d.type(""); d.page = Page.SEARCH }
            }
        }

        AnimatedVisibility(nav == null && d.page == Page.HOME, Modifier.align(Alignment.TopCenter), enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) { Column { SearchBar(d); Needs(d); Followed(d) } }
        AnimatedVisibility(nav != null && d.page == Page.HOME, Modifier.align(Alignment.TopCenter), enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) { nav?.let { TurnCard(it, d) } }
        val better by d.session.better.collectAsState()
        AnimatedVisibility(nav != null && d.page == Page.HOME && better != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp, 0.dp, 12.dp, 214.dp), enter = fadeIn() + slideInVertically { it }, exit = fadeOut()) { better?.let { (_, saved) ->
            Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().shadow(12.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp)).background(s.tertiaryContainer).padding(18.dp, 10.dp, 10.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(tr("Есть путь быстрее", "A faster way"), style = MaterialTheme.typography.titleMedium, color = s.onTertiaryContainer); Text(tr("Сэкономит ", "Saves ") + Say.time(saved), style = MaterialTheme.typography.bodyMedium, color = s.onTertiaryContainer) }
                TextButton({ d.feel.tick(); d.session.refuseBetter() }) { Text(tr("Нет", "No"), color = s.onTertiaryContainer) }; Button({ d.feel.go(); d.session.takeBetter() }) { Text(tr("Объехать", "Take it")) }
            }
        } }
        AnimatedVisibility(nav != null && d.page == Page.HOME, Modifier.align(Alignment.BottomCenter), enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) { nav?.let { TripBar(it, d, p) } }
        val speed = here?.speed ?: 0f
        if (nav != null && d.page == Page.HOME) Row(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 16.dp, bottom = 134.dp), verticalAlignment = Alignment.CenterVertically) {
            val hot = nav?.fast == true; val back by androidx.compose.animation.animateColorAsState(if (hot) s.error else s.surfaceContainerHigh, label = "speed")
            if (speed > 1f || nav?.limit != null) Column(Modifier.size(68.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(back).semantics { contentDescription = tr("Скорость", "Speed") }, Arrangement.Center, Alignment.CenterHorizontally) {
                Text("${(speed * 3.6f).toInt()}", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = if (hot) s.onError else s.onSurface); Text(tr("км/ч", "km/h"), style = MaterialTheme.typography.labelSmall, color = if (hot) s.onError else s.onSurfaceVariant)
            }
            nav?.limit?.let { LimitSign(it) }
        }
        AnimatedVisibility(sheet, Modifier.align(Alignment.BottomCenter), enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
            // The sheet follows the finger on its handle and closes when it is pulled far or fast enough
            val pull = remember { androidx.compose.animation.core.Animatable(0f) }; val scope = rememberCoroutineScope(); val far = with(androidx.compose.ui.platform.LocalDensity.current) { 110.dp.toPx() }
            LaunchedEffect(d.page) { if (sheet) pull.snapTo(0f) }
            Surface(Modifier.fillMaxWidth().widthIn(max = 640.dp).heightIn(max = tall * 0.58f).offset { androidx.compose.ui.unit.IntOffset(0, pull.value.toInt()) }, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), color = s.surfaceContainerLow, shadowElevation = 12.dp) { Column {
                Box(Modifier.fillMaxWidth().draggable(rememberDraggableState { x -> scope.launch { pull.snapTo((pull.value + x).coerceAtLeast(0f)) } }, Orientation.Vertical, onDragStopped = { v -> if (pull.value > far || v > 1800f) { d.feel.tick(); d.back() } else pull.animateTo(0f, androidx.compose.animation.core.spring(0.7f, 500f)) }).padding(vertical = 11.dp).semantics { contentDescription = tr("Потяни вниз, чтобы закрыть", "Pull down to close") }, Alignment.Center) { Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(s.outlineVariant)) }
                AnimatedContent(d.page, Modifier.weight(1f, false), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "sheet") { when (it) { Page.ME -> MeSheet(d, p); Page.LAYERS -> LayersSheet(d, p); Page.WAYS -> WaysSheet(d, p); Page.STATIONS -> StationsSheet(d, p); Page.CAMERAS -> CamsSheet(d); else -> PlaceSheet(d) } }
            } }
        }
        for (full in listOf(Page.SEARCH, Page.SETTINGS, Page.PANO, Page.CAMERA, Page.DIARY)) AnimatedVisibility(d.page == full, enter = fadeIn() + slideInVertically { it / 12 }, exit = fadeOut() + slideOutVertically { it / 12 }) {
            Surface(Modifier.fillMaxSize(), color = s.background) { when (full) { Page.SEARCH -> SearchPage(d, p); Page.PANO -> PanoPage(d); Page.CAMERA -> CamPage(d); Page.DIARY -> DiaryPage(d); else -> SettingsPage(d, p) } }
        }
        AnimatedVisibility(d.page == Page.ASK, enter = fadeIn() + slideInVertically { it / 5 }, exit = fadeOut() + slideOutVertically { it / 5 }) { CompanionPage(d, p) }
        if (d.busy && d.page == Page.HOME) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth())
    }
}

@Composable
private fun SearchBar(d: Deck) {
    val s = MaterialTheme.colorScheme
    Row(Modifier.statusBarsPadding().padding(12.dp).widthIn(max = 640.dp).fillMaxWidth().shadow(8.dp, CircleShape).clip(CircleShape).background(s.surfaceContainerHigh).height(60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { d.feel.tick(); d.page = Page.SEARCH }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = s.primary); Spacer(Modifier.width(14.dp))
            Text(tr("Куда едем?", "Where to?"), style = MaterialTheme.typography.titleMedium, color = s.onSurfaceVariant)
        }
        IconButton({ d.feel.tick(); d.page = Page.ASK }) { Box(Modifier.semantics { contentDescription = tr("Спросить помощника", "Ask the companion") }) { Spark(24.dp, run = false) } }
        IconButton({ d.feel.tick(); d.page = Page.SETTINGS }) { Icon(Icons.Rounded.Tune, tr("Настройки", "Settings")) }
    }
}

/** One touch to what is needed on the way. */
@Composable
private fun Needs(d: Deck) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ElevatedAssistChip({ d.feel.tap(); d.cameras() }, { Text(tr("Камеры", "Cameras")) }, leadingIcon = { Icon(Icons.Rounded.Videocam, null, Modifier.size(18.dp)) }, shape = CircleShape)
        for (n in Need.entries) ElevatedAssistChip({ d.feel.tap(); d.near(n) }, { Text(n.title) }, leadingIcon = { Icon(needIcon(n), null, Modifier.size(18.dp)) }, shape = CircleShape)
    }
}
private fun needIcon(n: Need) = when (n) { Need.FUEL -> Icons.Rounded.LocalGasStation; Need.CHARGE -> Icons.Rounded.EvStation; Need.SHOP -> Icons.Rounded.ShoppingCart; Need.PHARMACY -> Icons.Rounded.LocalPharmacy; Need.CAFE -> Icons.Rounded.LocalCafe; Need.FOOD -> Icons.Rounded.Restaurant; Need.CASH -> Icons.Rounded.Atm; Need.PARK -> Icons.Rounded.LocalParking; Need.WC -> Icons.Rounded.Wc; Need.WATER -> Icons.Rounded.WaterDrop; Need.VIEW -> Icons.Rounded.Landscape }

/** Cyrillic letters look thinner than Latin ones at the same weight: timetables get one step more. */
@Composable
private fun strong(s: TextStyle) = if (russian) s.copy(fontWeight = FontWeight(((s.fontWeight ?: FontWeight.Normal).weight + 150).coerceAtMost(800))) else s

@Composable
private fun SearchPage(d: Deck, p: Prefs) {
    val s = MaterialTheme.colorScheme; val ask = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { ask.requestFocus() } }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.padding(12.dp).clip(CircleShape).background(s.surfaceContainerHigh).height(60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ d.feel.tick(); d.page = Page.HOME }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад", "Back")) }
            Box(Modifier.weight(1f)) {
                if (d.text.isEmpty()) Text(tr("Место, адрес или ссылка", "Place, address or link"), style = MaterialTheme.typography.titleMedium, color = s.onSurfaceVariant)
                BasicTextField(
                    d.text, d::type, Modifier.fillMaxWidth().focusRequester(ask).semantics { contentDescription = tr("Поиск", "Search") }, singleLine = true, textStyle = MaterialTheme.typography.titleMedium.copy(color = s.onSurface), cursorBrush = SolidColor(s.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { d.submit() }),
                )
            }
            if (d.text.isNotEmpty()) IconButton({ d.type("") }) { Icon(Icons.Rounded.Close, tr("Очистить", "Clear")) }
            else IconButton({ d.feel.tick(); d.hands.listen(d::type) }) { Icon(Icons.Rounded.Mic, tr("Сказать", "Speak")) }
        }
        if (d.text.isBlank()) Row(Modifier.padding(12.dp, 0.dp, 12.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((icon, name, where) in listOf(Triple(Icons.Rounded.Home, tr("Домой", "Home"), "home"), Triple(Icons.Rounded.Work, tr("На работу", "Work"), "work"))) { val x = if (where == "home") p.home else p.work
                Row(Modifier.weight(1f).press(name) { d.door(where) }.clip(RoundedCornerShape(24.dp)).background(if (x != null) s.primaryContainer else s.surfaceContainerHigh).padding(16.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = if (x != null) s.onPrimaryContainer else s.primary); Spacer(Modifier.width(12.dp))
                    Column { Text(name, style = MaterialTheme.typography.titleSmall, color = if (x != null) s.onPrimaryContainer else s.onSurface); Text(x?.name ?: tr("Указать", "Set"), style = MaterialTheme.typography.labelSmall, color = (if (x != null) s.onPrimaryContainer else s.onSurfaceVariant).copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                } }
        }
        if (d.text.isBlank()) Needs(d)
        if (d.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp))
        val list = if (d.text.isBlank()) p.starred + p.recent.filter { r -> p.starred.none { it.at == r.at } } else d.found
        val here by d.hands.here.collectAsState()
        LazyColumn(contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 40.dp)) {
            if (d.text.isBlank() && list.isNotEmpty()) item { Text(tr("Недавние", "Recent"), style = MaterialTheme.typography.titleSmall, color = s.primary, modifier = Modifier.padding(12.dp)) }
            if (Search.cyrillic(d.text)) item { Item(Icons.Rounded.TravelExplore, tr("Искать «${d.text.trim()}»", "Search “${d.text.trim()}”"), onClick = { d.feel.tap(); d.submit() }) }
            items(list) { x ->
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { d.feel.tap(); d.show(x) }.padding(14.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (x in p.starred) Icons.Rounded.Star else if (x.stop) Icons.Rounded.DirectionsTransit else if (d.text.isBlank()) Icons.Rounded.History else Icons.Rounded.Place, null, tint = s.onSurfaceVariant); Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) { Text(x.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (x.note.isNotEmpty()) Text(x.note, style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    here?.let { Text(Say.metres(Geo.metres(it.at, x.at)), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelMedium, color = s.onSurfaceVariant) }
                }
            }
        }
    }
}

/** Green for the best third, plain for the rest; closed and broken ones are grey. */
private fun stationTags(all: List<Station>, pumps: Boolean, dark: Boolean): List<Tag> {
    val prices = all.mapNotNull { it.price }.sorted(); val cheap = prices.getOrNull((prices.size - 1) / 3) ?: 0.0
    return all.take(60).map { x ->
        val off = x.open == false || x.works == false; val good = if (pumps) x.price != null && x.price <= cheap else x.kw >= 100
        Tag(x.id, x.at, if (pumps) x.price?.let(::euro) ?: "—" else if (x.kw > 0) "${x.kw.toInt()} " + tr("кВт", "kW") else "⚡", if (off) Color(0xFF6B7280) else if (good) Color(0xFF15803D) else Color(0xFF1E40AF), Color.White)
    }
}
fun euro(v: Double): String = String.format(java.util.Locale.US, "%.3f", v).let { if (russian) it.replace('.', ',') else it } + " €"

@Composable
private fun StationsSheet(d: Deck, p: Prefs) {
    val s = MaterialTheme.colorScheme; val list = d.ordered()
    Column(Modifier.navigationBarsPadding().padding(16.dp, 0.dp, 16.dp, 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (d.pumps) tr("Заправки", "Fuel") else tr("Зарядки", "Charging"), Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold))
            FilterChip(d.best, { d.order(true) }, { Text(if (d.pumps) tr("Дешевле", "Cheapest") else tr("Мощнее", "Fastest")) }, shape = CircleShape); Spacer(Modifier.width(6.dp))
            FilterChip(!d.best, { d.order(false) }, { Text(tr("Ближе", "Nearest")) }, shape = CircleShape)
            IconButton({ d.feel.tick(); d.back() }) { Icon(Icons.Rounded.Close, tr("Закрыть", "Close")) }
        }
        if (d.pumps) Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (f in Fuel.entries) FilterChip(p.fuel == f, { d.fuel(f) }, { Text(f.title) }, shape = CircleShape) }
        if (d.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(8.dp))
        LazyColumn(Modifier.weight(1f, false), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(list, key = { it.id }) { x ->
                val off = x.open == false || x.works == false
                Row(Modifier.animateItem().fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (x === list.first() && !off) s.primaryContainer else s.surfaceContainer).clickable { d.showStation(x.id) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(x.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(Say.metres(d.away(x)), x.address).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (x.plugs.isNotEmpty()) Text(x.plugs.take(3).joinToString("  ") { "${it.count}× ${it.type}" + if (it.kw > 0) " ${it.kw.toInt()}" else "" }, style = MaterialTheme.typography.labelMedium, color = s.primary, maxLines = 1)
                        val state = when { x.works == false -> tr("не работает", "out of order"); x.open == false -> tr("закрыто", "closed"); x.open == true -> tr("открыто", "open"); else -> "" }
                        Text(listOf(state, x.cost.take(50), x.credit).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = if (off) s.error else s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(if (d.pumps) x.price?.let(::euro) ?: "—" else if (x.kw > 0) "${x.kw.toInt()} " + tr("кВт", "kW") else "?", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = if (off) s.onSurfaceVariant else if (x === list.first()) s.onPrimaryContainer else s.primary)
                }
            }
            if (d.pumps && list.any { it.price == null }) item { Text(tr("В Австрии по закону видны цены только самых дешёвых рядом, у остальных «—».", "Austria publishes only the cheapest prices nearby; the others show “—”."), style = MaterialTheme.typography.labelSmall, color = s.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
        }
        Fresh(d)
    }
}

@Composable
private fun Fresh(d: Deck) { d.fresh?.let { Text(tr("Обновлено в ", "Updated at ") + it.hm(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp, 4.dp)) } }

/** The followed trip on the first screen, always one touch away. */
@Composable
private fun Followed(d: Deck) {
    val t by d.hands.trip.collectAsState(); val s = MaterialTheme.colorScheme; var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(t == null) { while (t != null) { now = Instant.now(); kotlinx.coroutines.delay(10_000) } }
    val x = t?.let { Follow.stage(it, now) }
    AnimatedVisibility(x != null) { if (x != null) Row(Modifier.padding(12.dp, 10.dp).widthIn(max = 640.dp).fillMaxWidth().shadow(8.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp)).background(s.primaryContainer).padding(18.dp, 12.dp, 8.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(x.title, style = strong(MaterialTheme.typography.titleMedium), color = s.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) { if (!x.leg.walk) { CompanySign(x.leg.company); Spacer(Modifier.width(8.dp)) }; Text(x.text, style = strong(MaterialTheme.typography.bodyMedium), color = s.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            LinearProgressIndicator({ x.part }, Modifier.fillMaxWidth().padding(top = 8.dp, end = 8.dp))
        }
        Column(Modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text("${x.minutes(now)}", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = s.onPrimaryContainer); Text(tr("мин", "min"), style = MaterialTheme.typography.labelSmall, color = s.onPrimaryContainer) }
        IconButton({ d.feel.tap(); d.hands.follow(null) }) { Icon(Icons.Rounded.Close, tr("Не следить", "Stop following"), tint = s.onPrimaryContainer) }
    } }
}

@Composable
private fun PlaceSheet(d: Deck) {
    val x = d.spot ?: return; val s = MaterialTheme.colorScheme
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp, 2.dp, 20.dp, 16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(x.name, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (x.note.isNotEmpty()) Text(x.note, style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant)
                d.weather?.let { Text(it.toString(), style = MaterialTheme.typography.bodyMedium, color = s.primary) }
            }
            val p by d.book.prefs.collectAsState(); val star = p.starred.any { Geo.metres(it.at, x.at) < 20 }
            IconButton({ d.star(x) }) { Icon(if (star) Icons.Rounded.Star else Icons.Rounded.StarBorder, tr("В избранное", "Favourite"), tint = if (star) s.primary else LocalContentColor.current) }
            IconButton({ d.feel.tick(); d.back() }) { Icon(Icons.Rounded.Close, tr("Закрыть", "Close")) }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val trip by d.session.nav.collectAsState()
            if (trip != null && trip?.arrived == false) Button({ d.visit() }, Modifier.weight(1f).height(56.dp)) { Icon(Icons.Rounded.AddLocationAlt, null); Spacer(Modifier.width(10.dp)); Text(tr("Заехать", "Go by"), style = MaterialTheme.typography.titleMedium) }
            else Button({ d.feel.tap(); d.route() }, Modifier.weight(1f).height(56.dp)) { Icon(Icons.Rounded.Directions, null); Spacer(Modifier.width(10.dp)); Text(tr("Маршрут", "Directions"), style = MaterialTheme.typography.titleMedium) }
            RoundButton(Icons.Rounded.DepartureBoard, tr("Отправления рядом", "Departures nearby"), size = 56.dp, on = d.board != null) { d.feel.tap(); d.departures() }
            RoundButton(Icons.Rounded.Streetview, tr("Панорама улицы", "Street panorama"), size = 56.dp) { d.feel.tap(); d.pano(x.at) }
            RoundButton(Icons.Rounded.Share, tr("Поделиться", "Share"), size = 56.dp) { d.feel.tap(); d.hands.share(x) }
        }
        val mine by d.book.prefs.collectAsState()
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(mine.home?.at == x.at, { d.setHome(x) }, { Text(tr("Дом", "Home")) }, leadingIcon = { Icon(Icons.Rounded.Home, null, Modifier.size(18.dp)) }, shape = CircleShape)
            FilterChip(mine.work?.at == x.at, { d.setWork(x) }, { Text(tr("Работа", "Work")) }, leadingIcon = { Icon(Icons.Rounded.Work, null, Modifier.size(18.dp)) }, shape = CircleShape)
        }
        if (d.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp))
        d.story?.let { w ->
            Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).background(s.surfaceContainerHigh).clickable { d.feel.tap(); d.hands.open(w.page) }) {
                d.storyPhoto?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().height(150.dp), contentScale = ContentScale.Crop) }
                Column(Modifier.padding(16.dp, 12.dp)) { Text(w.title, style = MaterialTheme.typography.titleMedium); Text(w.text, style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis); Text("Wikipedia, CC BY-SA 4.0", style = MaterialTheme.typography.labelSmall, color = s.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }
            }
        }
        CamStrip(d)
        d.board?.let { b ->
            Fresh(d)
            Spacer(Modifier.height(12.dp))
            if (b.isEmpty()) Text(tr("Рядом нет отправлений", "No departures nearby"), color = s.onSurfaceVariant)
            for (x2 in b) DepartureRow(x2)
            if (b.isNotEmpty()) Text(SOURCES, style = MaterialTheme.typography.labelSmall, color = s.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp).clickable { d.hands.open("https://transitous.org/sources/") })
        }
    }
}

private val SOURCES get() = tr("Расписания: Transitous, источники", "Timetables: Transitous, sources")

@Composable
private fun DepartureRow(x: Departure) {
    val s = MaterialTheme.colorScheme; val late = x.planned?.let { (x.time.epochSecond - it.epochSecond) / 60 } ?: 0
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        LineChip(x.mode, x.line, modeColor(x.mode)); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(x.towards, style = strong(MaterialTheme.typography.bodyLarge), maxLines = 1, overflow = TextOverflow.Ellipsis, textDecoration = if (x.cancelled) TextDecoration.LineThrough else null)
            val note = listOf(if (x.cancelled) tr("отменён", "cancelled") else "", if (x.track.isNotEmpty()) tr("платформа ", "platform ") + x.track else "", if (Logos.of(x.company) == null) x.company else "").filter { it.isNotEmpty() }.joinToString(" · ")
            Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) { CompanySign(x.company); Spacer(Modifier.width(8.dp)); Text(note, style = strong(MaterialTheme.typography.bodySmall), color = if (x.cancelled) s.error else s.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Column(horizontalAlignment = Alignment.End) { Text(x.time.hm(), style = strong(MaterialTheme.typography.titleMedium)); if (late != 0L) Text(if (late > 0) "+$late" else "$late", style = MaterialTheme.typography.labelMedium, color = if (late > 2) s.error else s.primary) }
    }
}

fun modeIcon(m: String): ImageVector = when { m == "WALK" -> Icons.AutoMirrored.Rounded.DirectionsWalk; m == "TRAM" -> Icons.Rounded.Tram; m == "SUBWAY" -> Icons.Rounded.Subway; "BUS" in m || m == "COACH" -> Icons.Rounded.DirectionsBus; m == "FERRY" -> Icons.Rounded.DirectionsBoat; "FUNICULAR" in m || "AERIAL" in m -> Icons.Rounded.Landscape; m == "AIRPLANE" -> Icons.Rounded.Flight; else -> Icons.Rounded.Train }
fun modeColor(m: String) = Color(when { m == "TRAM" -> 0xFFC2410C; m == "SUBWAY" -> 0xFF1D4ED8; m == "SUBURBAN" -> 0xFF15803D; "BUS" in m || m == "COACH" -> 0xFF7C3AED; m == "FERRY" -> 0xFF0369A1; else -> 0xFFB91C1C })
private fun lineColor(l: Leg) = l.color?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }?.takeIf { it.luminance() < 0.8f && it.luminance() > 0.01f } ?: modeColor(l.mode)

@Composable
private fun LineChip(mode: String, line: String, c: Color) {
    val ink = if (c.luminance() > 0.45f) Color.Black else Color.White
    Row(Modifier.clip(RoundedCornerShape(9.dp)).background(c).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(modeIcon(mode), null, Modifier.size(16.dp), ink); if (line.isNotEmpty()) { Spacer(Modifier.width(4.dp)); Text(line, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = ink, maxLines = 1) }
    }
}

@Composable
private fun WaysSheet(d: Deck, p: Prefs) {
    val s = MaterialTheme.colorScheme
    Column(Modifier.navigationBarsPadding().padding(16.dp, 0.dp, 16.dp, 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ d.feel.tick(); d.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад", "Back")) }
            Row(Modifier.weight(1f).clip(CircleShape).background(s.surfaceContainerHighest).padding(4.dp)) {
                for ((r, icon, name) in listOf(Triple(Ride.CAR, Icons.Rounded.DirectionsCar, tr("Машина", "Car")), Triple(Ride.TRANSIT, Icons.Rounded.DirectionsTransit, tr("Транспорт", "Transit")), Triple(Ride.WALK, Icons.AutoMirrored.Rounded.DirectionsWalk, tr("Пешком", "Walk")), Triple(Ride.BIKE, Icons.AutoMirrored.Rounded.DirectionsBike, tr("Велосипед", "Bike")))) {
                    val on = p.ride == r
                    Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(if (on) s.primary else Color.Transparent).press(name) { d.feel.tick(); d.ride(r) }, Alignment.Center) { Icon(icon, null, tint = if (on) s.onPrimary else s.onSurfaceVariant) }
                }
            }
        }
        Text(d.spot?.name.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(14.dp, 12.dp, 14.dp, 6.dp))
        if (p.ride == Ride.TRANSIT) WhenRow(d)
        if (d.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(14.dp))
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (x in d.jams.take(4)) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(s.errorContainer).padding(14.dp, 10.dp)) {
                Icon(Icons.Rounded.Warning, null, Modifier.size(20.dp), s.onErrorContainer); Spacer(Modifier.width(12.dp))
                Column { Text("${x.title} ${x.towards}", style = MaterialTheme.typography.titleSmall, color = s.onErrorContainer); Text(x.text, style = MaterialTheme.typography.bodySmall, color = s.onErrorContainer, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            }
            d.ways.forEachIndexed { i, w -> WayCard(i == d.chosen, { d.choose(i) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val live = d.lives[w]; val sec = live?.seconds ?: w.seconds
                    Text(Say.time(sec), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)); Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) { if (live != null) { val slow = live.delay >= 60; Text(if (slow) tr("пробки +", "traffic +") + Say.time(live.delay) else tr("без пробок", "no traffic"), Modifier.clip(CircleShape).background(if (slow) s.errorContainer else s.tertiaryContainer).padding(10.dp, 4.dp), if (slow) s.onErrorContainer else s.onTertiaryContainer, style = MaterialTheme.typography.labelMedium) } }
                    Text(Say.metres(w.metres), style = MaterialTheme.typography.titleMedium, color = s.onSurfaceVariant)
                }
                val by = w.steps.filter { it.street.isNotEmpty() }.maxByOrNull { it.metres }?.street
                Text(listOfNotNull(tr("Приезд в ", "Arrive ") + Instant.now().plusSeconds((d.lives[w]?.seconds ?: w.seconds).toLong()).hm(), if (d.lives.size > 1 && d.lives.size == d.ways.size && d.lives.minByOrNull { it.value.seconds }?.key == w) tr("сейчас быстрее всех", "fastest right now") else null, by, if (w.toll) tr("есть платные участки", "tolls") else null).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant)
                if (i == d.chosen && d.detail) w.steps.forEach { t -> Row(Modifier.padding(top = 10.dp)) { Icon(turnIcon(t.type), null, Modifier.size(20.dp), s.primary); Spacer(Modifier.width(12.dp)); Text(t.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(if (t.metres > 0) Say.metres(t.metres) else "", style = MaterialTheme.typography.labelMedium, color = s.onSurfaceVariant) } }
            } }
            d.trips.forEachIndexed { i, t -> WayCard(i == d.chosen, { d.choose(i) }) { TripBody(t, i == d.chosen && d.detail) } }
            if (d.trips.isNotEmpty()) Text(SOURCES, style = MaterialTheme.typography.labelSmall, color = s.onSurfaceVariant, modifier = Modifier.padding(14.dp, 4.dp).clickable { d.hands.open("https://transitous.org/sources/") })
        }
        if (d.trips.isNotEmpty()) { Fresh(d); Button({ d.followTrip() }, Modifier.fillMaxWidth().padding(top = 6.dp).height(56.dp)) { Icon(Icons.Rounded.NotificationsActive, null); Spacer(Modifier.width(10.dp)); Text(tr("Следить за поездкой", "Follow this trip"), style = MaterialTheme.typography.titleMedium) } }
        if (d.ways.isNotEmpty()) Button({ d.go() }, Modifier.fillMaxWidth().padding(top = 12.dp).height(60.dp)) { Icon(Icons.Rounded.Navigation, null); Spacer(Modifier.width(10.dp)); Text(tr("Поехали", "Go"), style = MaterialTheme.typography.titleLarge) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhenRow(d: Deck) {
    var ask by remember { mutableStateOf(false) }
    Row(Modifier.padding(start = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(d.moment == null, { d.feel.tap(); d.time(null, false) }, { Text(tr("Сейчас", "Now"), style = strong(MaterialTheme.typography.labelLarge)) }, shape = CircleShape)
        FilterChip(d.moment != null, { d.feel.tap(); ask = true }, { Text(d.moment?.let { (if (d.arrive) tr("Прибыть к ", "Arrive by ") else tr("Выехать в ", "Leave at ")) + it.hm() } ?: tr("Выбрать время", "Choose a time"), style = strong(MaterialTheme.typography.labelLarge)) }, leadingIcon = { Icon(Icons.Rounded.Schedule, null, Modifier.size(18.dp)) }, shape = CircleShape)
    }
    if (ask) {
        val now = remember { java.time.LocalTime.now() }; val clock = rememberTimePickerState(now.hour, now.minute, true)
        fun done(arriving: Boolean) { ask = false; d.feel.tap(); d.time(java.time.LocalTime.of(clock.hour, clock.minute), arriving) }
        AlertDialog({ ask = false }, confirmButton = { TextButton({ done(false) }) { Text(tr("Выехать", "Leave")) } }, dismissButton = { TextButton({ done(true) }) { Text(tr("Прибыть", "Arrive")) } }, text = { TimePicker(clock) })
    }
}

@Composable
private fun WayCard(on: Boolean, tap: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val s = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (on) s.secondaryContainer else s.surfaceContainer).clickable(onClick = tap).padding(16.dp, 12.dp), content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TripBody(t: Trip, open: Boolean) {
    val s = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${t.start.hm()} – ${t.end.hm()}", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
        Text(Say.time(t.seconds), style = MaterialTheme.typography.titleMedium, color = s.onSurfaceVariant)
    }
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        t.legs.forEach { l -> if (l.walk) Row(verticalAlignment = Alignment.CenterVertically) { Icon(modeIcon("WALK"), null, Modifier.size(18.dp), s.onSurfaceVariant); Text("${l.minutes}", style = MaterialTheme.typography.labelMedium, color = s.onSurfaceVariant) } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { CompanySign(l.company, 26.dp); LineChip(l.mode, l.line, lineColor(l)) } }
        Text(Say.transfers(t.changes), style = strong(MaterialTheme.typography.labelMedium), color = s.onSurfaceVariant)
    }
    if (open) t.legs.forEach { l ->
        Row(Modifier.padding(top = 14.dp)) {
            Column(Modifier.width(52.dp)) { Text(l.from.time?.hm().orEmpty(), style = MaterialTheme.typography.titleSmall); if (l.from.late > 0) Text("+${l.from.late}", style = MaterialTheme.typography.labelSmall, color = s.error) }
            Column(Modifier.weight(1f)) {
                if (l.walk) Text(tr("Пешком ${l.minutes} мин", "Walk ${l.minutes} min") + if (l.metres > 0) ", ${Say.metres(l.metres)}" else "", style = strong(MaterialTheme.typography.bodyMedium), color = s.onSurfaceVariant)
                else {
                    Text(l.from.name + if (l.from.track.isNotEmpty()) tr(", платформа ", ", platform ") + l.from.track else "", style = strong(MaterialTheme.typography.bodyLarge))
                    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { CompanySign(l.company); Spacer(Modifier.width(8.dp)); Text("${l.line} → ${l.towards}", style = strong(MaterialTheme.typography.bodyMedium), color = s.primary) }
                    Text(l.company + if (l.cancelled) tr(" · отменён", " · cancelled") else if (l.live) tr(" · в реальном времени", " · live") else "", style = MaterialTheme.typography.bodySmall, color = if (l.cancelled) s.error else s.onSurfaceVariant)
                    Text(tr("Выйти в ", "Get off at ") + "${l.to.time?.hm()}: ${l.to.name}", style = strong(MaterialTheme.typography.bodyMedium))
                }
            }
        }
    }
}

fun turnIcon(t: Int): ImageVector = when (t) {
    4, 5, 6 -> Icons.Rounded.Flag; 9 -> Icons.Rounded.TurnSlightRight; 10 -> Icons.Rounded.TurnRight; 11 -> Icons.Rounded.TurnSharpRight; 12 -> Icons.Rounded.UTurnRight; 13 -> Icons.Rounded.UTurnLeft
    14 -> Icons.Rounded.TurnSharpLeft; 15 -> Icons.Rounded.TurnLeft; 16 -> Icons.Rounded.TurnSlightLeft; 18, 20 -> Icons.Rounded.RampRight; 19, 21 -> Icons.Rounded.RampLeft
    23 -> Icons.Rounded.ForkRight; 24 -> Icons.Rounded.ForkLeft; 25, 37, 38 -> Icons.Rounded.Merge; 26, 27 -> Icons.Rounded.RoundaboutRight; 28, 29 -> Icons.Rounded.DirectionsBoat; else -> Icons.Rounded.Straight
}

/** The road sign everybody knows: a red ring, or the grey stripes where a limit ends. */
@Composable
private fun LimitSign(v: Int) {
    val free = v == Limits.FREE
    Box(Modifier.offset(x = (-10).dp, y = (-22).dp).size(46.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(Color.White).border(if (free) 2.dp else 5.dp, if (free) Color(0xFF4B5563) else Color(0xFFD40F14), CircleShape).semantics { contentDescription = if (free) tr("Без ограничения", "No limit") else tr("Ограничение $v", "Limit $v") }, Alignment.Center) {
        if (free) Canvas(Modifier.fillMaxSize()) { for (i in -2..2) drawLine(Color(0xFF4B5563), Offset(size.width * (0.18f + i * 0.055f), size.height * (0.82f + i * 0.055f)), Offset(size.width * (0.82f + i * 0.055f), size.height * (0.18f + i * 0.055f)), 1.4.dp.toPx()) }
        else Text("$v", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = Color.Black)
    }
}

/** Lanes as they are painted on the road; the ones to take are bright. */
@Composable
private fun LaneRow(lanes: List<Lane>) {
    val c = LocalContentColor.current
    Row(Modifier.padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(c.copy(alpha = 0.10f)).padding(8.dp, 6.dp).semantics { contentDescription = tr("Полосы", "Lanes") }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (l in lanes.take(8)) Icon(laneIcon(l.arrows), null, Modifier.size(28.dp), c.copy(alpha = if (l.good) 1f else 0.28f))
    }
}
/** Valhalla's bits: 2 straight, 4 sharp left, 8 left, 16 slight left, 32 slight right, 64 right, 128 sharp right, 256 back. */
fun laneIcon(b: Int): ImageVector = when { b and 2 != 0 -> Icons.Rounded.Straight; b and 64 != 0 -> Icons.Rounded.TurnRight; b and 8 != 0 -> Icons.Rounded.TurnLeft; b and 32 != 0 || b and 1024 != 0 -> Icons.Rounded.TurnSlightRight; b and 16 != 0 || b and 512 != 0 -> Icons.Rounded.TurnSlightLeft; b and 128 != 0 -> Icons.Rounded.TurnSharpRight; b and 4 != 0 -> Icons.Rounded.TurnSharpLeft; b and 256 != 0 -> Icons.Rounded.UTurnLeft; else -> Icons.Rounded.Straight }

@Composable
private fun TurnCard(n: Nav, d: Deck) {
    val s = MaterialTheme.colorScheme; val seeking by d.session.seeking.collectAsState()
    Column(Modifier.statusBarsPadding().padding(12.dp).widthIn(max = 640.dp).fillMaxWidth().shadow(12.dp, RoundedCornerShape(32.dp)).clip(RoundedCornerShape(32.dp)).background(s.primaryContainer).padding(20.dp, 16.dp)) {
        CompositionLocalProvider(LocalContentColor provides s.onPrimaryContainer) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(turnIcon(n.next.type), label = "turn") { Icon(it, null, Modifier.size(56.dp)) }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (n.arrived) tr("Вы на месте", "You have arrived") else Say.metres(n.toNext), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                    Text(if (n.arrived) d.session.to?.name.orEmpty() else n.next.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (n.next.lanes.isNotEmpty() && n.toNext < 900 && !n.arrived) LaneRow(n.next.lanes)
            if (seeking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
            else n.after?.takeIf { !n.arrived }?.let { a -> Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(turnIcon(a.type), null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)); Text(tr("Затем ", "Then ") + a.text.replaceFirstChar { it.lowercase() }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        }
    }
}

@Composable
private fun TripBar(n: Nav, d: Deck, p: Prefs) {
    val s = MaterialTheme.colorScheme
    Row(Modifier.navigationBarsPadding().padding(12.dp).widthIn(max = 640.dp).fillMaxWidth().shadow(12.dp, RoundedCornerShape(32.dp)).clip(RoundedCornerShape(32.dp)).background(s.surfaceContainerHigh).padding(20.dp, 12.dp, 12.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(Say.time(n.seconds), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = s.primary, maxLines = 1)
            Text("${Say.metres(n.left)} · ${Instant.now().plusSeconds(n.seconds.toLong()).hm()}", style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant, maxLines = 1)
        }
        RoundButton(if (p.speak) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff, tr("Голос", "Voice")) { d.feel.tap(); d.book.set { it.copy(speak = !it.speak) }; if (p.speak) d.hands.hush() }
        Spacer(Modifier.width(8.dp))
        RoundButton(Icons.Rounded.Mic, tr("Спросить", "Ask")) { d.feel.tap(); d.hands.listen { q -> d.page = Page.ASK; d.ask(q, true) } }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.press(tr("Завершить", "End")) { d.stop() }.size(56.dp).clip(CircleShape).background(s.errorContainer), Alignment.Center) { Icon(Icons.Rounded.Close, null, tint = s.onErrorContainer) }
    }
}
