package io.github.atlas

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.atlas.core.*
import io.github.atlas.phone.Feel
import io.github.atlas.phone.Sky
import io.github.atlas.phone.Speaker
import io.github.atlas.ui.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private class Play : Hands {
    var net = "none"; val seen = ArrayList<Boolean>(); override fun network() = net; override fun mapSeen(yes: Boolean) { seen += yes }
    override val here = MutableStateFlow<Here?>(Here(At(47.8130, 13.0457), 6f)); override val sky = MutableStateFlow(listOf(Sky("GPS", 11, 8, 42f), Sky("GLONASS", 8, 6, 38f), Sky("Galileo", 9, 7, 41f)))
    override val speakers = MutableStateFlow(listOf(Speaker("a", "Голос 1", false), Speaker("b", "Голос 2", false)))
    val said = ArrayList<String>(); var opened = ""; var trips = 0
    override fun mayLocate() = true; override fun askLocation() {}; override fun tripStarted() { trips++ }; override fun say(text: String) { said += text }; override fun hush() {}
    override fun listen(got: (String) -> Unit) = got("Сколько осталось?"); override fun open(url: String) { opened = url }; override fun share(s: Spot) {}; override fun linkSettings() {}; override fun country() = "at"; var clip = ""; override fun clipboard() = clip; override fun clearClipboard() { clip = "" }; override fun copy(text: String) { clip = text }; override val diary = MutableStateFlow<List<Drive>>(emptyList()); override fun clearDiary() { diary.value = emptyList() }
    override val trip = MutableStateFlow<Trip?>(null); override fun follow(t: Trip?) { trip.value = t }; override fun island() = "Работает через Hyper Bridge: включи в нём Atlas"; override fun islandSample() {}; override fun liveSettings() {}; override fun hurryGps() = true; override val vault = MutableStateFlow("Обновлено в 14:02"); override fun meet() {}
    override val packs = MutableStateFlow(listOf(io.github.atlas.phone.Pack(1, "Salzburg, 50 км", 31_000_000, 1f, false), io.github.atlas.phone.Pack(2, "München, 20 км", 12_000_000, 0.4f, true))); val saved = ArrayList<Pair<Double, String>>()
    override fun savePack(at: At, km: Double, name: String) { saved += km to name }; override fun resumePack(id: Long) {}; override fun dropPack(id: Long) { packs.value = packs.value.filter { it.id != id } }
}

internal const val PLANES = """{"ac":[{"hex":"44d068","flight":"AUA12  ","r":"OE-LBA","t":"A320","alt_baro":35000,"gs":462.8,"track":122.1,"lat":47.84,"lon":13.0},{"hex":"b","flight":"DFEEL","alt_baro":"ground","gs":5,"lat":47.8,"lon":13.0},{"hex":"c","t":"C172","alt_geom":4200,"gs":100,"true_heading":10,"lat":47.7,"lon":13.1}]}"""
internal const val RADAR = """{"host":"https://tilecache.rainviewer.com","radar":{"past":[{"time":1,"path":"/v2/radar/old"},{"time":2,"path":"/v2/radar/new"}]}}"""

private object Tape : Wire {
    var down = false; var asked = ""; var fuelAsked = 0; var jammed = 0
    override suspend fun bytes(url: String): ByteArray { if (down) throw Trouble(Why.OFFLINE); if ("key=bad" in url) throw Trouble(Why.KEY); return File("src/test/resources/pano.jpg").readBytes() }
    override suspend fun get(url: String, key: String?): String { if (down) throw Trouble(Why.OFFLINE); if (key == "bad") throw Trouble(Why.KEY); return when { "adsb" in url -> PLANES; "rainviewer" in url -> RADAR; "air-quality" in url -> """{"current":{"european_aqi":23}}"""; "minutely" in url -> res("now.json"); "e-control" in url -> { fuelAsked++; res("fuel_at.json") }; "openchargemap" in url -> res("charge.json"); "open-meteo" in url -> res("weather.json"); "api.windy.com" in url -> res("cams.json"); "wikipedia" in url -> res("story.json"); "/trip?" in url -> res("live.json"); "/plan" in url -> { asked = url; res("trips.json") }; "panoramax" in url -> res("street.json"); "autobahn" in url -> res("autobahn.json"); "stoptimes" in url -> res("board.json"); "/models" in url -> """{"data":[{"id":"models/gemini-9-flash"},{"id":"models/gemini-9-flash-image"}]}"""; else -> res("places.json") } }
    override suspend fun post(url: String, body: String, key: String?) = if (down) throw Trouble(Why.OFFLINE) else if ("calculateRoute" in url) """{"routes":[{"summary":{"travelTimeInSeconds":${if (jammed++ % 2 == 0) 2700 else 1500},"trafficDelayInSeconds":${if (jammed % 2 == 1) 900 else 20}}}]}""" else if ("trace" in url) org.json.JSONObject().put("shape", org.json.JSONObject(body).getString("encoded_polyline")).put("edges", org.json.JSONArray("""[{"speed_limit":100,"begin_shape_index":0}]""")).toString() else if (org.json.JSONObject(body).optJSONArray("locations")?.length() == 3) res("via.json") else if ("createSession" in url) (if ("key=bad" in url) throw Trouble(Why.NONE) else """{"session":"S1"}""") else if ("chat" in url) (if ("горнолыж" in body) """{"choices":[{"message":{"content":"Трассы уже на карте.\nDO {\"act\":\"layer\",\"what\":\"snow\",\"on\":true}"}}]}""" else """{"choices":[{"message":{"content":"**Всё** хорошо, едем дальше."}}]}""") else res("drive.json")
    override suspend fun hop(url: String) = "https://www.google.com/maps/place/Mirabell/@47.8,13.0,17z/data=!3d47.8060!4d13.0417"
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-w411dp-h890dp-xhdpi", application = android.app.Application::class)
class ShotsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val hands = Play(); private lateinit var d: Deck; private lateinit var session: Session
    private val hbf = Spot(At(47.8133, 13.0460), "Salzburg Hauptbahnhof", "Südtiroler Platz 1, Salzburg", true)
    @After fun over() { Tape.down = false; scope.cancel() }

    private fun open(theme: ThemeMode, hue: Int = 258) {
        russian = true
        var text: String? = null; val book = Book(object : Disk { override fun read() = text; override fun write(t: String) { text = t } }, scope)
        book.set { it.copy(theme = theme, hue = hue, haptics = false, sounds = false) }
        val feel = Feel(null) { book.now }; session = Session(scope, Roads(Tape), { book.now }, { hands.said += it }) {}
        d = Deck(book, Tape, session, feel, hands, scope); rule.mainClock.autoAdvance = false
        rule.setContent {
            val p by book.prefs.collectAsState()
            CompositionLocalProvider(LocalFeel provides feel, LocalMapStandIn provides { v, m -> Canvas(m) {
                val dark = v.look.dark; drawRect(if (dark) Color(if (v.look.black) 0xFF000000 else 0xFF101315) else Color(0xFFF2EDE4))
                for (i in 0..14) { val c = if (dark) Color(0xFF2A2E30) else Color.White; drawLine(c, Offset(0f, i * 130f), Offset(size.width, i * 130f + 240f), 14f); drawLine(c, Offset(i * 120f, 0f), Offset(i * 120f - 260f, size.height), 10f) }
                val all = v.strips.flatMap { it.line }; if (all.size > 1) { val la = all.minOf { it.lat }; val lo = all.minOf { it.lon }; val h = (all.maxOf { it.lat } - la).coerceAtLeast(1e-6); val w = (all.maxOf { it.lon } - lo).coerceAtLeast(1e-6)
                    fun at(a: At) = Offset((0.15f + 0.6f * ((a.lon - lo) / w).toFloat()) * size.width, (0.42f - 0.26f * ((a.lat - la) / h).toFloat()) * size.height)
                    for (s in v.strips) s.line.zipWithNext { a, b -> drawLine(s.color.copy(alpha = if (s.faint) 0.35f else 1f), at(a), at(b), 12f) } }
            } }) { AtlasTheme(p) { AtlasScreens(d) } }
        }
        pass(1200)
    }
    private fun pass(ms: Long) { var left = ms; while (left > 0) { rule.mainClock.advanceTimeBy(minOf(left, 100)); rule.waitForIdle(); left -= 100 } }
    private fun shot(name: String): Bitmap = rule.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().also { b -> val dir = File(System.getProperty("shots")!!).apply { mkdirs() }; File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun tap(what: String) { rule.onNodeWithContentDescription(what).performClick(); pass(900) }

    @Test fun homeAndWheel() {
        open(ThemeMode.LIGHT); shot("1-home")
        val w = rule.onNodeWithContentDescription("Наклон карты"); w.performClick(); pass(1200); assertEquals(60f, d.tilt, 0.01f); shot("2-home-3d")
        w.performTouchInput { down(center); moveBy(Offset(0f, 40f)); moveBy(Offset(0f, 60f)); advanceEventTime(300); up() }; pass(1500)
        assertTrue("dragging down flattens: ${d.tilt}", d.tilt in 1f..55f); assertEquals("rests on a ridge", 0f, d.tilt % RIDGE, 0.01f)
        w.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(0f) }; pass(1200); assertEquals(0f, d.tilt, 0.01f)
    }
    @Test fun amoledIsBlack() { open(ThemeMode.AMOLED); val b = shot("3-home-amoled"); assertEquals(0xFF000000.toInt(), b.getPixel(3, b.height / 2 + 7).let { if (it == 0xFF2A2E30.toInt()) 0xFF000000.toInt() else it }) }
    @Test fun searchPlaceBoard() {
        open(ThemeMode.LIGHT); rule.onNodeWithText("Куда едем?").performClick(); pass(700); rule.onNodeWithContentDescription("Поиск").performTextInput("salzburg hauptbahnhof"); Thread.sleep(600); pass(600)
        assertTrue(d.found.isNotEmpty()); shot("4-search"); d.show(hbf); pass(1200); assertTrue(d.board!!.isNotEmpty()); shot("5-place")
        tap("В избранное"); assertEquals(1, d.book.now.starred.size); tap("Закрыть"); assertEquals(Page.HOME, d.page)
    }
    @Test fun driveThere() {
        open(ThemeMode.DARK); d.show(hbf); pass(600); rule.onNodeWithText("Маршрут").performClick(); pass(1200); assertEquals(2, d.ways.size); assertFalse("loading is over", d.busy); shot("6-ways")
        hands.here.value = Here(d.ways[0].line[0], 5f); rule.onNodeWithText("Поехали").performClick(); pass(1500)
        assertEquals(1, hands.trips); assertNotNull(session.nav.value); assertEquals(45f, d.tilt); assertTrue(hands.said.isNotEmpty()); shot("7-drive")
        tap("Спросить"); assertEquals(Page.ASK, d.page); assertTrue(hands.said.last(), hands.said.last().startsWith("Осталось")); shot("8-ask"); tap("Назад"); tap("Завершить"); assertNull(session.nav.value)
    }
    /** The motorway view: lanes, limit, too fast; then a petrol station on the way. */
    @Test fun motorway() {
        open(ThemeMode.DARK); d.show(hbf); pass(400); val r = Roads.read(res("via.json"), Ride.CAR)[0]; val k = r.steps.indexOfFirst { it.lanes.isNotEmpty() }; val at = r.line[(r.steps[k].begin - 2).coerceAtLeast(0)]
        fun here(n: Int) = Here(at, 4f, 118 / 3.6f, null, n * 1000L)
        hands.here.value = here(1); session.start(r, hbf, here(1)); for (n in 2..9) session.on(here(n)); d.page = Page.HOME; d.tilt = 45f; pass(1500)
        assertEquals(100, session.nav.value!!.limit); assertTrue(session.nav.value!!.fast); shot("20-motorway"); tap("Весь маршрут"); assertFalse(d.follow)
        tap("Заехать по пути"); assertEquals(Page.SEARCH, d.page); d.show(Spot(At(47.856, 12.125), "Shell", "Rosenheim")); pass(700); shot("21-go-by"); rule.onNodeWithText("Заехать").performClick(); pass(900); assertEquals(Page.HOME, d.page); assertEquals(1, session.via.size); assertTrue(d.follow)
        tap("Завершить"); assertNull(session.nav.value); assertTrue(session.via.isEmpty())
    }
    @Test fun trains() { open(ThemeMode.LIGHT, 38); d.show(hbf); pass(500); d.ride(Ride.TRANSIT); pass(1000); assertTrue(d.trips.isNotEmpty()); shot("9-trains"); d.choose(0); pass(900); shot("10-train-detail") }
    @Test fun panorama() {
        open(ThemeMode.DARK); d.show(hbf); pass(500); rule.onNodeWithContentDescription("Панорама улицы").performClick(); for (i in 1..20) { Thread.sleep(100); pass(100); if (d.photo != null && !d.busy) break }
        assertNotNull(d.shot); assertNotNull(d.photo); shot("13-panorama"); assertTrue(d.startYaw(d.shot!!) in -180f..180f); tap("Назад"); assertEquals(Page.PLACE, d.page); assertNull(d.photo)
    }
    @Test fun timeAndNeeds() {
        open(ThemeMode.LIGHT); d.show(hbf); pass(400); d.ride(Ride.TRANSIT); pass(500); d.time(java.time.LocalTime.of(8, 0), true); pass(500); assertTrue(Tape.asked, "arriveBy=true" in Tape.asked && "&time=" in Tape.asked); rule.onNodeWithText("Прибыть к 08:00").assertExists(); d.time(null, false); pass(400); assertFalse("&time=" in Tape.asked)
        d.back(); d.back(); pass(600); d.near(Need.PHARMACY); pass(700); assertEquals(Page.SEARCH, d.page); assertTrue(d.found.isNotEmpty())
    }
    @Test fun keysAndAreas() {
        open(ThemeMode.LIGHT); d.token(Service.TOMTOM, "bad"); pass(300); assertTrue(d.book.now.tokens.isEmpty()); assertEquals("Ключ не подошёл", d.tokenState!!.second)
        d.token(Service.TOMTOM, "good"); d.token(Service.GOOGLE, "good"); pass(300); assertEquals(setOf(Service.TOMTOM, Service.GOOGLE), d.book.now.tokens.keys); d.book.set { it.copy(jams = true, map = MapKind.GOOGLE) }; kotlinx.coroutines.runBlocking { d.google() }
        assertTrue("session=S1" in d.sheet(d.book.now)); assertTrue("tomtom" in d.flow(d.book.now)); d.token(Service.TOMTOM, ""); assertFalse("tomtom" in d.flow(d.book.now))
        d.centre(At(47.8, 13.04), 14.0); d.save(10.0); pass(300); assertEquals(10.0, hands.saved.single().first, 0.0); tap("Настройки")
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, 900f) }; pass(900); shot("14-offline")
        assertFalse("key stays out of the page", "<script" in google("a\"><script", At(1.0, 2.0)).substringAfter("key=").substringBefore("&location"))
    }
    @Test fun fuelAndCharging() {
        open(ThemeMode.LIGHT); rule.onNodeWithText("Заправки").performClick(); pass(1000); assertEquals(Page.STATIONS, d.page); assertEquals(10, d.stations.size); val o = d.ordered(); assertEquals(o.mapNotNull { it.price }.min(), o[0].price!!, 0.0); assertNull("unknown prices come last", o.last().price); shot("16-fuel")
        d.order(false); pass(400); val far = d.ordered().map(d::away); assertEquals(far.sorted(), far); d.showStation(o[0].id); pass(600); assertEquals(Page.PLACE, d.page); assertEquals(o[0].name, d.spot!!.name); d.back(); pass(500); assertEquals("back to the list", Page.STATIONS, d.page); d.back(); pass(500); assertEquals(Page.HOME, d.page)
        val n = Tape.fuelAsked; kotlinx.coroutines.runBlocking { d.refresh() }; assertEquals("nothing is fetched on the first screen", n, Tape.fuelAsked)
        d.token(Service.CHARGE, "good"); pass(300); d.near(Need.CHARGE); d.order(true); pass(900); assertEquals(3, d.stations.size); assertEquals("Ionity", d.ordered()[0].name); shot("17-charging")
    }
    @Test fun cameras() {
        open(ThemeMode.DARK); d.centre(At(47.8, 13.04), 14.0); d.cameras(); pass(300); assertEquals("a key is needed", Page.HOME, d.page); assertTrue("Windy" in d.trouble!!); d.trouble = null
        d.token(Service.WINDY, "bad"); pass(300); assertTrue(d.tokenState!!.second.startsWith("Ключ не подошёл")); d.token(Service.WINDY, "good"); pass(300)
        rule.onNodeWithText("Камеры").performClick(); pass(1000); assertEquals(Page.CAMERAS, d.page); assertEquals(3, d.cams.size); assertTrue(d.cams[0].live); Thread.sleep(500); pass(500); shot("22-cameras")
        d.camera(d.cams[0].id); pass(700); assertEquals(Page.CAMERA, d.page); shot("23-camera"); tap("Назад"); assertEquals(Page.CAMERAS, d.page); d.back(); pass(500); assertEquals(Page.HOME, d.page)
        d.show(hbf.copy(stop = false)); pass(700); Thread.sleep(400); pass(400); assertEquals(3, d.placeCams.size); shot("24-place-cameras")
    }
    @Test fun homeWorkAndTraffic() {
        open(ThemeMode.LIGHT); d.door("home"); pass(700); assertEquals("not set yet: search", Page.SEARCH, d.page); d.show(hbf.copy(stop = false)); pass(700); rule.onNodeWithText("Дом").performClick(); pass(400); assertEquals(hbf.at, d.book.now.home!!.at); assertEquals(d.book.now.home, Prefs.of(d.book.now.toJson()).home); shot("36-place-home")
        d.back(); d.page = Page.SEARCH; pass(700); shot("37-search-home"); Tape.jammed = 0; d.token(Service.TOMTOM, "good"); d.book.set { it.copy(ride = Ride.CAR) }; d.door("home"); pass(1200); assertEquals(Page.WAYS, d.page); assertEquals(2, d.lives.size); assertEquals(900.0, d.lives[d.ways[0]]!!.delay, 0.0); assertEquals("the quick one stands ready", 1, d.chosen); d.choose(0); assertEquals(0, d.chosen); d.choose(1); shot("38-ways-traffic")
        d.page = Page.HOME; d.ask("Домой", false); Thread.sleep(100); assertEquals("Едем домой", d.talk.last().text)
        val now = System.currentTimeMillis(); hands.diary.value = listOf(Drive(now - 1_500_000, now, "Salzburg Hauptbahnhof", Ride.CAR, 12_400.0, 97), Drive(now - 9_000_000, now - 7_800_000, "Mirabellgarten", Ride.WALK, 1_900.0, 0)); d.page = Page.DIARY; pass(700); shot("39-diary"); tap("Назад"); assertEquals(Page.SETTINGS, d.page)
    }
    /** Nothing may keep drawing on a resting screen: that is what empties the battery. */
    @Test fun restingScreensDoNotDraw() {
        open(ThemeMode.DARK); pass(3000); // Every frame of an animation changes some state; a resting screen changes none
        fun drawn(ms: Long): Int { var n = 0; val h = androidx.compose.runtime.snapshots.Snapshot.registerApplyObserver { x, _ -> if (x.isNotEmpty()) n++ }; pass(ms); h.dispose(); return n }
        val home = drawn(5000); println("DRAWN home $home"); assertTrue("home draws $home times in 5 s", home <= 3); assertEquals(true, hands.seen.last())
        tap("Спросить помощника"); assertEquals("the position may rest under a page", false, hands.seen.last()); pass(500); val lively = drawn(1500); pass(8000); val rest = drawn(4000); println("DRAWN companion $lively, resting $rest"); assertTrue("it lives at first: $lively", lively > 5); assertTrue("then it rests: $rest", rest <= 4); tap("Назад"); assertEquals(true, hands.seen.last())
        d.page = Page.SETTINGS; pass(2500); val set = drawn(4000); println("DRAWN settings $set"); assertTrue("$set", set <= 3)
    }
    @Test fun troubleIsNamed() {
        open(ThemeMode.DARK); d.show(hbf.copy(stop = false)); pass(300); Tape.down = true
        for ((net, word) in listOf("none" to "Нет интернета", "shut" to "Система не даёт Atlas интернет", "empty" to "интернета в ней нет", "ok" to "оборвалась")) { hands.net = net; d.route(); pass(400); assertTrue("$net: ${d.trouble}", word in d.trouble!!); d.trouble = null }
        assertEquals(Why.HIDDEN, Web.why(java.net.UnknownHostException("x"))); assertEquals(Why.SLOW, Web.why(java.net.SocketTimeoutException())); assertEquals(Why.UNSAFE, Web.why(javax.net.ssl.SSLHandshakeException("x"))); assertEquals(Why.OFFLINE, Web.why(java.net.ConnectException()))
    }
    @Test fun widgetLooks() {
        val v = android.view.LayoutInflater.from(rule.activity).inflate(io.github.atlas.R.layout.widget_quick, null); val w = 720; val h = 300; v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(android.graphics.Canvas(b)); File(System.getProperty("shots")!!, "40-widget.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for (i in listOf(io.github.atlas.R.id.w_search, io.github.atlas.R.id.w_home, io.github.atlas.R.id.w_work, io.github.atlas.R.id.w_car, io.github.atlas.R.id.w_ask)) assertTrue(v.findViewById<android.view.View>(i).height > 80)
    }
    @Test fun companionWorksTheMap() {
        open(ThemeMode.LIGHT); tap("Спросить помощника"); assertEquals(Page.ASK, d.page); shot("32-companion"); rule.onNodeWithContentDescription("Покажи самолёты").performClick(); pass(1500); assertTrue("without any key", Extra.PLANES in d.book.now.extras); shot("33-companion-did")
        d.key(Maker.GEMINI, "good"); pass(400); d.ask("Где тут горнолыжные трассы для новичков и сколько их всего в округе?", false); pass(1500); assertTrue(Extra.SNOW in d.book.now.extras); assertEquals("Трассы уже на карте.", d.talk.last().text); assertTrue(d.talk.last().done, "лыжи" in d.talk.last().done); shot("34-companion-ai")
        d.ask("Хочу кофе", false); Thread.sleep(1500); pass(900); assertEquals("the list of cafes opens", Page.SEARCH, d.page); d.page = Page.HOME; pass(500); d.book.set { it.copy(theme = ThemeMode.AMOLED) }; tap("Спросить помощника"); shot("35-companion-black"); tap("Назад"); assertEquals(Page.HOME, d.page)
    }
    /** The map takes the colours of the theme; written out to be looked at in a browser. */
    @Test fun mapInTheColoursOfTheApp() {
        val out = File(System.getProperty("shots")!!, "styles").apply { mkdirs() }; val base = File("src/main/assets/styles/liberty.json").readText()
        for ((name, hue, dark, black) in listOf(listOf("blue", 258, false, false), listOf("forest", 142, false, false), listOf("coral", 38, false, false), listOf("blue-dark", 258, true, false), listOf("violet-dark", 300, true, false), listOf("black", 172, true, true))) {
            var s = Hues.scheme((hue as Int).toFloat(), dark as Boolean); if (black as Boolean) s = Hues.black(s); val m = mapPaint(s, dark); val l = MapLook.of(Prefs(), dark, "at", paint = m); assertEquals(MapKind.MATERIAL, l.kind); assertEquals(dark, l.dark)
            fun lum(h: String) = Color(android.graphics.Color.parseColor(h)).luminance()
            fun contrast(a: String, b: String): Float = (maxOf(lum(a), lum(b)) + 0.05f) / (minOf(lum(a), lum(b)) + 0.05f)
            assertTrue("$name names are readable", contrast(m.ink, m.ground) > 7 && contrast(m.soft, m.town) > 4.5); assertTrue("$name roads stand out", contrast(m.motor, m.ground) > 1.25)
            File(out, "material-$name.json").writeText(StyleForge.forge(base, l))
        }
    }
    /** The dot is touched: place, weather, parking; then on foot back to the car. */
    @Test fun whereIAm() {
        open(ThemeMode.LIGHT); assertNotNull("the weather comes by itself", d.now); shot("26-home"); d.touched("me"); pass(1200); assertEquals(Page.ME, d.page); assertEquals(23, d.airIndex); assertNotNull(d.mePlace); shot("27-me")
        rule.onNodeWithContentDescription("Парковка").performClick(); pass(700); assertNotNull(d.book.now.parked); assertEquals(d.book.now.parked, Prefs.of(d.book.now.toJson()).parked); shot("28-parked")
        d.toCar(); pass(700); assertEquals(Page.WAYS, d.page); assertEquals(Ride.WALK, d.book.now.ride); d.back(); d.back(); pass(500); d.unpark(); assertNull(d.book.now.parked)
        d.mePage(); pass(500); rule.onNodeWithContentDescription("Потяни вниз, чтобы закрыть").performTouchInput { down(center); for (i in 1..12) { moveBy(Offset(0f, 40f)); advanceEventTime(16) }; up() }; pass(900); assertEquals("pulled away", Page.HOME, d.page)
    }
    @Test fun layers() {
        open(ThemeMode.DARK); tap("Карта и слои"); assertEquals(Page.LAYERS, d.page); shot("29-layers"); rule.onNodeWithContentDescription("Светлая").performClick(); pass(300); assertEquals(MapKind.LIGHT, d.book.now.map)
        d.extra(Extra.PLANES); d.extra(Extra.RAIN); d.extra(Extra.RAIL); pass(700); assertEquals(2, d.air.size); assertTrue(d.rain.contains("/v2/radar/new/512/")); assertEquals(setOf(Extra.PLANES, Extra.RAIN, Extra.RAIL), Prefs.of(d.book.now.toJson()).extras)
        d.back(); pass(500); d.touched("air-44d068"); assertTrue(d.trouble!!, "AUA12 · A320" in d.trouble!!); shot("30-home-layers"); d.extra(Extra.PLANES); pass(400); assertTrue(d.air.isEmpty())
        d.pasteKeys("томтом ключ " + "ab1C".repeat(8)); pass(500); assertTrue(d.pasted.toString(), Service.TOMTOM in d.book.now.tokens && d.book.now.jams); d.book.set { it.copy(map = MapKind.TOMTOM_NIGHT) }
        assertTrue("/basic/night/" in d.sheet(d.book.now)); assertTrue("incidents/s0" in d.works(d.book.now)); d.page = Page.LAYERS; pass(700); shot("31-layers-tomtom")
        d.token(Service.TOMTOM, ""); d.book.set { it.copy(jams = false) }; d.token(Service.TOMTOM, "good"); pass(300); assertTrue("a key typed by hand turns the traffic on", d.book.now.jams)
    }
    @Test fun mapTiler() {
        open(ThemeMode.LIGHT); d.book.set { it.copy(map = MapKind.MAPTILER_TRAILS) }; assertEquals("", d.sheet(d.book.now)); d.token(Service.MAPTILER, "bad"); pass(300); assertTrue(d.book.now.tokens.isEmpty())
        d.token(Service.MAPTILER, "good"); pass(600); assertEquals("https://api.maptiler.com/maps/outdoor-v4/{z}/{x}/{y}@2x.png?key=good", d.sheet(d.book.now)); rule.onNodeWithContentDescription("MapTiler").assertExists(); shot("25-maptiler")
    }
    @Test fun followedTrip() {
        open(ThemeMode.AMOLED); d.show(hbf); pass(400); d.ride(Ride.TRANSIT); pass(700); rule.onNodeWithText("Следить за поездкой").performClick(); pass(500); assertNotNull(hands.trip.value)
        val now = java.time.Instant.now(); val t = hands.trip.value!!; val by = now.epochSecond - t.rides[0].from.time!!.epochSecond - 300; fun m(x: java.time.Instant?) = x?.plusSeconds(by)
        hands.trip.value = t.copy(start = m(t.start)!!, end = m(t.end)!!, legs = t.legs.map { it.copy(from = it.from.copy(time = m(it.from.time)), to = it.to.copy(time = m(it.to.time))) }); d.back(); d.back(); pass(1200); shot("18-followed"); tap("Не следить"); assertNull(hands.trip.value)
    }
    @Test fun signsForTheIsland() {
        val b = Bitmap.createBitmap(1200, 330, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); c.drawColor(0xFF111827.toInt()); val a = io.github.atlas.phone.Art
        listOf(8, 9, 10, 11, 12, 14, 15, 16, 13, 26, 4).forEachIndexed { i, k -> c.drawBitmap(a.turn(k, io.github.atlas.phone.TINT, 90), 10f + i * 107, 10f, null) }
        listOf("OEBB", "DB Fernverkehr AG", "Österreichische Postbus AG", "Albus").forEachIndexed { i, k -> c.drawBitmap(a.sign(rule.activity, Logos.of(k), "25", 0xFF1E40AF.toInt(), 90), 10f + i * 107, 115f, null) }
        listOf(Tag("1", hbf.at, "1,899 €", Color(0xFF15803D), Color.White), Tag("2", hbf.at, "350 кВт", Color(0xFF1E40AF), Color.White), Tag("3", hbf.at, "—", Color(0xFF6B7280), Color.White)).forEachIndexed { i, k -> c.drawBitmap(label(k, 2f), 10f + i * 200, 225f, null) }
        File(System.getProperty("shots")!!, "19-signs.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun allKeysAtOnce() {
        open(ThemeMode.LIGHT); hands.clip = "gsk_" + "a1B2".repeat(10) + " и 01234567-89ab-cdef-0123-456789abcdef"; tap("Настройки")
        rule.onNodeWithText("Вставить все ключи сразу").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); pass(500)
        assertEquals(listOf("Groq: работает", "TomTom: работает"), d.pasted); assertEquals("", hands.clip); assertEquals(Maker.GROQ, d.book.now.brain); assertTrue(d.book.now.jams); assertEquals(setOf(Service.TOMTOM), d.book.now.tokens.keys)
        d.pasteKeys("нет тут ничего"); assertEquals("В скопированном тексте нет ключей", d.pasted.single())
    }
    @Test fun keysPastedIntoTheSearch() {
        val w = "ab1C".repeat(8); val m = "Zy9xW8v7U6t5S4r3Q2p1"; open(ThemeMode.LIGHT); hands.clip = "x"
        rule.onNodeWithText("Куда едем?").performClick(); pass(600); rule.onNodeWithContentDescription("Поиск").performTextInput("$w windy $m maptiler"); pass(700)
        assertEquals(mapOf(Service.WINDY to w, Service.MAPTILER to m), d.book.now.tokens); assertEquals("", d.text); assertEquals("", hands.clip); assertEquals(Page.HOME, d.page); assertTrue(d.trouble!!, "Windy Webcams: работает" in d.trouble!! && "MapTiler: работает" in d.trouble!!)
        val g = "gsk_" + "a1B2".repeat(10); d.receive("вот ключ грок $g"); pass(400); assertEquals(g, d.book.now.keys[Maker.GROQ]); d.ask("$w windy", false); pass(300); assertTrue("a key is never sent as a question", d.talk.isEmpty())
        d.receive("https://www.openstreetmap.org/?mlat=47.8&mlon=13.0#map=17/47.8/13.0"); pass(500); assertEquals(Page.PLACE, d.page)
    }
    @Test fun failuresAreSaid() {
        open(ThemeMode.DARK, 300); d.show(hbf.copy(stop = false)); pass(400); Tape.down = true; d.route(); pass(500); assertEquals("Нет интернета", d.trouble); assertFalse(d.busy)
        Tape.down = false; d.key(Maker.GEMINI, "bad"); pass(300); assertEquals("Ключ не подошёл", d.keyState); assertTrue(d.book.now.keys.isEmpty())
        d.key(Maker.GEMINI, "good"); pass(300); assertEquals("gemini-9-flash", d.book.now.models[Maker.GEMINI]); d.ask("Как дела?", false); pass(300); assertEquals("Всё хорошо, едем дальше.", d.talk.last().text)
        d.receive("https://maps.app.goo.gl/x"); pass(500); assertEquals("Mirabell", d.spot!!.name)
    }
    @Test fun settings() { open(ThemeMode.AMOLED); tap("Настройки"); shot("11-settings"); d.book.set { it.copy(theme = ThemeMode.LIGHT) }; pass(400)
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, 1750f) }; pass(900); shot("12-settings-more") }
}