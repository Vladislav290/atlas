package io.github.atlas.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.atlas.Book
import io.github.atlas.core.*
import android.graphics.Bitmap
import io.github.atlas.phone.Feel
import io.github.atlas.phone.Pack
import io.github.atlas.phone.Sky
import io.github.atlas.phone.Speaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.pow

enum class Page { HOME, SEARCH, PLACE, WAYS, SETTINGS, ASK, PANO, STATIONS, CAMERAS, CAMERA, ME, LAYERS, DIARY }

/** What the screens need from the phone. */
interface Hands {
    val here: StateFlow<Here?>
    val sky: StateFlow<List<Sky>>
    val speakers: StateFlow<List<Speaker>>
    fun mayLocate(): Boolean
    fun askLocation()
    fun tripStarted()
    fun say(text: String)
    fun hush()
    fun listen(got: (String) -> Unit)
    fun open(url: String)
    fun share(s: Spot)
    fun linkSettings()
    fun country(): String
    fun clipboard(): String
    fun clearClipboard()
    fun copy(text: String)
    val diary: StateFlow<List<Drive>>
    fun clearDiary()
    /** What is known about the keys shared with the owner's other phones; empty when there is no relay. */
    val vault: StateFlow<String>
    fun meet()
    val trip: StateFlow<Trip?>
    fun follow(t: Trip?)
    fun island(): String
    fun islandSample()
    fun liveSettings()
    fun hurryGps(): Boolean
    /** The map came into sight or was covered by a page. */
    fun mapSeen(yes: Boolean) {}
    /** "none": no network at all, "shut": there is one but not for this app, "empty": connected without internet, "ok". */
    fun network(): String = "none"
    fun saving(): Boolean = false
    val packs: StateFlow<List<Pack>>
    fun savePack(at: At, km: Double, name: String)
    fun resumePack(id: Long)
    fun dropPack(id: Long)
}

/** State of everything on the screen and the actions behind the buttons. */
class Deck(val book: Book, private val wire: Wire, val session: Session, val feel: Feel, val hands: Hands, private val scope: CoroutineScope) {
    val transit = Transit(wire); private val roads = Roads(wire); private val search = Search(wire, transit); private val brain = Brain(wire); private val street = Street(wire); private val motorways = Motorways(wire); private val fuels = Fuels(wire); private val chargers = Chargers(wire); private val about = About(wire); private val windy = Cams(wire); private val extras = Extras(wire); private val traffic = Traffic(wire)

    var page by mutableStateOf(Page.HOME)
        internal set
    var tilt by mutableFloatStateOf(0f)
    var follow by mutableStateOf(true)
    var focus by mutableStateOf<Focus?>(null); private set
    var trouble by mutableStateOf<String?>(null)

    var text by mutableStateOf(""); private set
    var found by mutableStateOf<List<Spot>>(emptyList()); private set
    var busy by mutableStateOf(false); private set
    var spot by mutableStateOf<Spot?>(null); private set
    var board by mutableStateOf<List<Departure>?>(null); private set

    var ways by mutableStateOf<List<Route>>(emptyList()); private set
    var trips by mutableStateOf<List<Trip>>(emptyList()); private set
    var chosen by mutableIntStateOf(0)
    var detail by mutableStateOf(false)

    val talk = mutableStateListOf<Line>()
    var thinking by mutableStateOf(false); private set
    var models by mutableStateOf<List<String>>(emptyList()); private set
    var keyState by mutableStateOf(""); private set

    /** When to travel by public transport; null is now. */
    var moment by mutableStateOf<Instant?>(null); private set
    var arrive by mutableStateOf(false); private set
    var jams by mutableStateOf<List<Jam>>(emptyList()); private set

    var stations by mutableStateOf<List<Station>>(emptyList()); private set
    var pumps by mutableStateOf(true); private set
    /** True: by price or power. False: by distance. */
    var best by mutableStateOf(true); private set
    private var around: At? = null
    var cams by mutableStateOf<List<Cam>>(emptyList()); private set
    var placeCams by mutableStateOf<List<Cam>>(emptyList()); private set
    var cam by mutableStateOf<Cam?>(null); private set
    private var camFrom = Page.HOME
    var weather by mutableStateOf<Sky2?>(null); private set
    var story by mutableStateOf<Story?>(null); private set
    var storyPhoto by mutableStateOf<Bitmap?>(null); private set
    /** When the shown times or prices were fetched. */
    var fresh by mutableStateOf<Instant?>(null); private set

    var panoAt by mutableStateOf<At?>(null); private set
    var shot by mutableStateOf<Shot?>(null); private set
    var photo by mutableStateOf<Bitmap?>(null); private set
    var source by mutableStateOf(View3.OPEN)
    private var shotsNear = emptyList<Shot>()
    private var panoFrom = Page.HOME

    /** Tile addresses of Google, valid for this run of the app. */
    var googleMap by mutableStateOf(""); private set
    var googleJams by mutableStateOf(""); private set
    var googleCredit by mutableStateOf(""); private set
    var tokenState by mutableStateOf<Pair<Service, String>?>(null); private set

    var middle by mutableStateOf<At?>(null); private set
    private var job: Job? = null
    private var brainJob: Job? = null
    private var aboutJob: Job? = null
    private var shots = 0
    private var turn = 0

    private fun look(points: List<At>, zoom: Double = 16.0) { follow = false; focus = Focus(++shots, points, zoom) }
    private var creditJob: Job? = null
    private var scale = 12.0

    // ---- where I am, and the layers of enthusiasts

    var mePlace by mutableStateOf<Spot?>(null); private set
    var now by mutableStateOf<Now?>(null); private set
    var airIndex by mutableStateOf<Int?>(null); private set
    var air by mutableStateOf<List<Plane>>(emptyList()); private set
    var rain by mutableStateOf(""); private set
    private var meJob: Job? = null
    private var nowAt: Pair<At, Long>? = null

    /** The dot on the map was touched. */
    fun mePage() {
        val h = hands.here.value ?: return toMe()
        feel.tap(); page = Page.ME; look(listOf(h.at)); mePlace = null; meJob?.cancel()
        meJob = scope.launch {
            launch { runCatching { search.name(h.at) }.getOrNull()?.let { mePlace = it } }
            launch { weatherHere(true) }
            launch { airIndex = runCatching { extras.air(h.at) }.getOrNull() }
        }
    }
    /** Asked again only after twenty minutes or five kilometres. */
    suspend fun weatherHere(open: Boolean = false) {
        val a = hands.here.value?.at ?: return; val t = Instant.now().epochSecond
        nowAt?.let { (b, s) -> if (Geo.metres(a, b) < 5000 && t - s < (if (open) 300 else 1200)) return }
        runCatching { extras.now(a) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { now = it; nowAt = a to t }
    }
    fun extra(e: Extra) { feel.tap(); book.set { it.copy(extras = if (e in it.extras) it.extras - e else it.extras + e) } }
    /** Called again and again while the layer is on and the app is open. */
    suspend fun planes() { val a = middle ?: hands.here.value?.at ?: return; try { air = extras.planes(a, (20_000 / 2.0.pow(scale)).coerceIn(15.0, 250.0)) } catch (e: CancellationException) { throw e } catch (e: Exception) { /* the last ones stay */ } }
    suspend fun radar() { try { rain = extras.rain() } catch (e: CancellationException) { throw e } catch (e: Exception) { /* the last picture stays */ } }
    fun noPlanes() { air = emptyList() }

    /** Seconds with today's traffic for each shown way, by its place in [ways]. */
    var lives by mutableStateOf<Map<Route, Live>>(emptyMap()); private set
    private fun askTraffic() { val k = book.now.tokens[Service.TOMTOM] ?: return; for (r in ways) scope.launch { runCatching { traffic.time(r, k) }.getOrNull()?.let { x -> if (r in ways) { lives = lives + (r to x); quickest() } } } }
    private var picked = false
    /** The way that is quickest in today's traffic stands ready, unless one was chosen by hand. */
    private fun quickest() { if (picked || page != Page.WAYS || lives.size < ways.size) return; val i = ways.indices.minByOrNull { lives[ways[it]]?.seconds ?: 1e9 } ?: return; if (i != chosen) { chosen = i; frame() } }

    fun setHome(s: Spot) { feel.go(); val same = book.now.home?.at == s.at; book.set { it.copy(home = if (same) null else s) }; trouble = if (same) tr("Дом забыт", "Home forgotten") else tr("Запомнил, это дом", "Saved as home") }
    fun setWork(s: Spot) { feel.go(); val same = book.now.work?.at == s.at; book.set { it.copy(work = if (same) null else s) }; trouble = if (same) tr("Работа забыта", "Work forgotten") else tr("Запомнил, это работа", "Saved as work") }
    /** From the widget, the icon, the tile or a button. */
    fun door(where: String) {
        when (where) {
            "home", "work" -> { val s = if (where == "home") book.now.home else book.now.work
                if (s != null) { feel.tap(); show(s); route() } else { page = Page.SEARCH; trouble = if (where == "home") tr("Найди свой дом и нажми «Дом» в его карточке", "Find your home and press “Home” on its card") else tr("Найди свою работу и нажми «Работа» в её карточке", "Find your work and press “Work” on its card") } }
            "car" -> if (book.now.parked != null) toCar() else { page = Page.HOME; trouble = tr("Парковка ещё не сохранена", "No parking is saved yet") }
            "ask" -> page = Page.ASK; "search" -> { type(""); page = Page.SEARCH }
        }
    }

    /** Remembers where the car stands. */
    fun park() {
        val h = hands.here.value ?: return; feel.go(); val at = Instant.now().hm()
        book.set { it.copy(parked = Spot(h.at, tr("Моя машина", "My car"), tr("с ", "since ") + at + (mePlace?.name?.let { n -> ", $n" } ?: ""))) }; trouble = tr("Запомнил, где машина", "The place of the car is saved")
    }
    fun unpark() { feel.tap(); book.set { it.copy(parked = null) } }
    fun toCar() { val c = book.now.parked ?: return; show(c); ride(Ride.WALK) }

    /** Something on the map was touched. */
    fun touched(id: String) { when { id == "me" -> mePage(); id == "car" -> book.now.parked?.let { feel.tap(); show(it) }; id.startsWith("air-") -> air.firstOrNull { "air-" + it.id == id }?.let { feel.tap(); trouble = it.words }; page == Page.CAMERAS -> camera(id); else -> showStation(id) } }

    fun centre(a: At, zoom: Double) {
        middle = a; scale = zoom
        val k = book.now.tokens[Service.GOOGLE]
        if (googleMap.isEmpty() || k == null || book.now.map != MapKind.GOOGLE) return
        creditJob?.cancel()
        creditJob = scope.launch {
            delay(900); val h = 360 / 2.0.pow(zoom); val session = googleMap.substringAfter("session=").substringBefore("&")
            runCatching { org.json.JSONObject(wire.get("https://tile.googleapis.com/tile/v1/viewport?session=$session&key=${enc(k)}&zoom=${zoom.toInt()}&north=${(a.lat + h / 2).coerceAtMost(85.0)}&south=${(a.lat - h / 2).coerceAtLeast(-85.0)}&east=${a.lon + h / 2}&west=${a.lon - h / 2}")).optString("copyright") }.getOrNull()?.let { googleCredit = "Google Maps · $it" }
        }
    }

    fun toMe() {
        val h = hands.here.value
        if (!hands.mayLocate()) { hands.askLocation(); return }
        if (h == null) { trouble = tr("Ищу спутники…", "Looking for satellites…"); follow = true; return }
        follow = true
    }

    fun covered() = page == Page.SETTINGS || page == Page.SEARCH || page == Page.PANO || page == Page.CAMERA || page == Page.DIARY || page == Page.ASK

    /** Runs one network task at a time and turns its failure into words. */
    private fun task(what: suspend () -> Unit) {
        job?.cancel()
        val mine = ++turn
        busy = true
        job = scope.launch {
            try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) { feel.fail(); trouble = words(e) } finally { if (turn == mine) busy = false }
        }
    }

    private fun words(e: Exception) = when ((e as? Trouble)?.why) {
        Why.OFFLINE -> when (hands.network()) {
            "shut" -> tr("Система не даёт Atlas интернет. Открой «О приложении» → «Доступ к сети» и разреши Wi‑Fi и мобильную сеть.", "The system keeps Atlas offline. Open App info, Network access, and allow Wi‑Fi and mobile data.")
            "empty" -> tr("Сеть подключена, но интернета в ней нет", "Connected, but this network has no internet"); "ok" -> tr("Связь с сервисом оборвалась, попробуй ещё раз", "The line to the service broke, try again")
            else -> tr("Нет интернета", "No internet connection")
        }
        Why.HIDDEN -> if (hands.network() == "none") tr("Нет интернета", "No internet connection") else tr("Адрес сервиса не находится. Возможно, его блокирует DNS‑фильтр или VPN.", "The address of the service is not found. A DNS filter or VPN may block it.")
        Why.SLOW -> tr("Сервис не ответил вовремя, попробуй ещё раз", "The service took too long, try again")
        Why.UNSAFE -> tr("Защищённое соединение не удалось. Проверь дату на телефоне и VPN.", "The secure connection failed. Check the date of the phone and the VPN.")
        Why.BUSY -> tr("Лимит запросов исчерпан, попробуй чуть позже", "Too many requests, try again a little later")
        Why.KEY -> tr("Ключ не подошёл", "The key was not accepted")
        Why.NONE -> tr("Ничего не нашлось", "Nothing was found")
        else -> tr("Сервис не ответил как надо", "The service gave no usable answer")
    }

    /** Keys pasted anywhere go into the safe at once, never into a search or to a company. */
    private fun keysIn(t: String): Boolean {
        if (t.length < 20 || Links.read(t).let { it is Link.Place || it is Link.Follow } || Keys.find(t).none) return false
        job?.cancel(); turn++; busy = false; text = ""; found = emptyList(); page = Page.HOME
        pasteKeys(t, { trouble = pasted.joinToString("\n") }) { hands.clearClipboard() }
        return true
    }

    fun type(t: String) {
        if (keysIn(t)) return
        text = t
        if (t.trim().length < 2) { job?.cancel(); turn++; busy = false; found = emptyList(); return }
        (Links.read(t) as? Link.Place)?.let { found = listOf(it.spot); return }
        task { delay(320); found = search.find(t.trim(), hands.here.value?.at ?: middle) }
    }

    /** The whole text is typed: search thoroughly. */
    fun submit() {
        val t = text.trim(); if (t.isEmpty()) return
        if (Links.read(t) !is Link.Ask) { receive(t); return }
        task { found = search.find(t, hands.here.value?.at ?: middle, true); if (found.isEmpty()) throw Trouble(Why.NONE) }
    }

    /** A link, shared text or spoken words. */
    fun receive(raw: String) {
        if (keysIn(raw)) return
        val link = Links.read(raw) ?: return
        page = Page.HOME
        task { follow(link, 0) }
    }

    private suspend fun follow(l: Link, depth: Int) {
        when (l) {
            is Link.Place -> { show(l.spot); if (l.go) route() }
            is Link.Ask -> { val f = search.find(l.text, hands.here.value?.at ?: middle, true).firstOrNull() ?: throw Trouble(Why.NONE); show(f); if (l.go) route() }
            is Link.Follow -> { val next = if (depth < 5) wire.hop(l.url) else null; follow(next?.let(Links::read) ?: throw Trouble(Why.NONE), depth + 1) }
        }
    }

    fun show(s: Spot) {
        spot = s; board = null; ways = emptyList(); trips = emptyList(); page = Page.PLACE; look(listOf(s.at)); book.visited(s)
        weather = null; story = null; storyPhoto = null; placeCams = emptyList(); fresh = Instant.now()
        if (s.stop) scope.launch { board = runCatching { transit.board(s.at) }.getOrDefault(emptyList()) }
        aboutJob?.cancel()
        aboutJob = scope.launch {
            launch { runCatching { about.weather(s.at) }.getOrNull()?.let { weather = it } }
            book.now.tokens[Service.WINDY]?.let { k -> launch { runCatching { windy.near(s.at, k, 15) }.getOrNull()?.let { placeCams = it.take(12) } } }
            launch { runCatching { about.story(s) }.getOrNull()?.let { x -> story = x; if (x.picture.startsWith("https://")) runCatching { withContext(Dispatchers.Default) { decode(wire.bytes(x.picture)) } }.getOrNull()?.let { storyPhoto = it } } }
        }
    }

    fun drop(at: At) {
        if (session.nav.value != null) return
        feel.tap(); show(Spot(at, "%.5f, %.5f".format(java.util.Locale.US, at.lat, at.lon)))
        val held = spot
        scope.launch { runCatching { search.name(at) }.getOrNull()?.let { if (spot === held) { spot = it; book.visited(it) } } }
    }

    /** The nearest places of one kind, around the position or the middle of the map. */
    fun near(n: Need) {
        val a = hands.here.value?.at ?: middle ?: return
        if (n == Need.FUEL && Fuels.known(a) || n == Need.CHARGE && Service.CHARGE in book.now.tokens) { pumps = n == Need.FUEL; around = a; stationsPage(); return }
        text = n.title; found = emptyList(); page = Page.SEARCH
        task { found = search.near(n, a); if (found.isEmpty()) throw Trouble(Why.NONE) }
    }

    private suspend fun fetchStations(): List<Station> { val a = around!!; val p = book.now; return if (pumps) fuels.near(a, p.fuel, p.tokens[Service.TANKER]) else chargers.near(a, p.tokens.getValue(Service.CHARGE)) }
    fun ordered(): List<Station> { val a = around ?: return stations; return if (!best) stations.sortedBy { Geo.metres(it.at, a) } else if (pumps) stations.sortedWith(compareBy({ it.price == null }, { it.open == false }, { it.price ?: 99.0 }, { Geo.metres(it.at, a) })) else stations.sortedWith(compareBy({ it.works == false }, { -it.kw }, { Geo.metres(it.at, a) })) }
    fun away(s: Station) = around?.let { Geo.metres(it, s.at) } ?: 0.0

    private fun stationsPage() {
        page = Page.STATIONS; stations = emptyList(); val a = around!!
        task { stations = fetchStations(); fresh = Instant.now(); if (stations.isEmpty()) throw Trouble(Why.NONE); look(listOf(a) + ordered().sortedBy { Geo.metres(it.at, a) }.take(8).map { it.at }) }
    }
    fun fuel(f: Fuel) { feel.tick(); book.set { it.copy(fuel = f) }; stationsPage() }
    fun order(byBest: Boolean) { feel.tick(); best = byBest }
    fun showStation(id: String) { stations.firstOrNull { it.id == id }?.let { s -> feel.tap(); show(Spot(s.at, s.name, s.address)) } }

    // ---- cameras

    /** Cameras around the middle of the map: people look where they are going, not where they are. */
    fun cameras() {
        val a = middle ?: hands.here.value?.at ?: return
        val k = book.now.tokens[Service.WINDY] ?: run { feel.fail(); trouble = tr("Нужен бесплатный ключ Windy: Настройки, Ключи", "Needs a free Windy key: Settings, Keys"); return }
        around = a; cams = emptyList(); page = Page.CAMERAS
        task { cams = windy.near(a, k); fresh = Instant.now(); if (cams.isEmpty()) throw Trouble(Why.NONE); look(listOf(a) + cams.take(8).map { it.at }) }
    }
    fun camera(id: String) { val c = (if (page == Page.PLACE) placeCams else cams).firstOrNull { it.id == id } ?: return; feel.tap(); camFrom = page; cam = c; page = Page.CAMERA }
    fun away(a: At): Double? = around?.let { Geo.metres(it, a) }
    suspend fun picture(url: String): Bitmap? = try { withContext(Dispatchers.Default) { decode(wire.bytes(url)) } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    private var lastFresh = 0L
    /** Called every few seconds while the app is on the screen; brings the open page up to date without disturbing it. */
    suspend fun refresh() {
        val now = Instant.now().epochSecond; val every = when (page) { Page.PLACE -> 30; Page.WAYS -> 60; Page.STATIONS -> 300; Page.CAMERAS -> Cams.STALE; else -> return }
        val age = now - (fresh?.epochSecond ?: return); if (age < every || now - lastFresh < every || busy) return
        lastFresh = now
        try {
            when (page) {
                Page.PLACE -> { val s = spot ?: return; if (board != null) { val b = transit.board(s.at); if (spot === s) { board = b; fresh = Instant.now() } } }
                Page.WAYS -> if (book.now.ride == Ride.TRANSIT && trips.isNotEmpty()) { val was = trips; val x = was.getOrNull(chosen) ?: return; val y = transit.live(x); if (trips === was) { trips = was.map { if (it === x) y else it }; fresh = Instant.now() } }
                    else ways.getOrNull(chosen)?.takeIf { it.ride == Ride.CAR }?.let { jams = motorways.on(it); fresh = Instant.now() }
                Page.STATIONS -> { val f = fetchStations(); if (page == Page.STATIONS && f.isNotEmpty()) { stations = f; fresh = Instant.now() } }
                Page.CAMERAS -> { val c = windy.near(around!!, book.now.tokens[Service.WINDY] ?: return); if (page == Page.CAMERAS && c.isNotEmpty()) { cams = c; fresh = Instant.now() } }
                else -> Unit
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { /* the old numbers stay, with their time */ }
    }

    fun followTrip() { val t = trips.getOrNull(chosen) ?: return; feel.go(); hands.follow(t); trouble = tr("Слежу за поездкой", "Following the trip") }

    fun star(s: Spot) { feel.tap(); book.set { p -> val rest = p.starred.filter { Geo.metres(it.at, s.at) > 20 }; p.copy(starred = if (rest.size < p.starred.size) rest else listOf(s) + rest) } }

    // ---- street photos

    fun pano(at: At) {
        panoFrom = page; page = Page.PANO; panoAt = at; shot = null; photo = null; source = View3.OPEN
        task {
            shotsNear = photosNear(at)
            // Nothing right here: look around the corner, and say how far the photo is
            if (shotsNear.isEmpty()) shotsNear = street.around(at, 600)
            Street.best(shotsNear, at)?.let { s -> val m = Geo.metres(s.at, at).toInt(); if (m > 120) trouble = tr("Ближайшее фото в $m м отсюда", "The nearest photo is $m m away"); open(s) }
        }
    }
    /** Both open collections together: more places have a photo then. One of them may fail. */
    private suspend fun photosNear(at: At): List<Shot> {
        val t = book.now.tokens[Service.MAPILLARY] ?: return street.around(at)
        val a = runCatching { street.around(at) }; val b = runCatching { street.mapillary(at, t) }
        (a.exceptionOrNull() as? CancellationException)?.let { throw it }
        return if (a.isFailure && b.isFailure) throw a.exceptionOrNull()!! else a.getOrDefault(emptyList()) + b.getOrDefault(emptyList())
    }

    private suspend fun open(s: Shot) {
        shot = s
        photo = withContext(Dispatchers.Default) { decode(wire.bytes(s.small)) }
        if (s.big != s.small) runCatching { withContext(Dispatchers.Default) { decode(wire.bytes(s.big)) } }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { if (shot === s) photo = it }
    }

    /** At first the photo looks at the chosen place; walking on keeps the direction. */
    fun startYaw(s: Shot): Float { val a = heading ?: panoAt?.takeIf { Geo.metres(s.at, it) > 4 }?.let { Geo.bearing(s.at, it) } ?: s.azimuth; return (a - s.azimuth + 540) % 360 - 180 }
    private var heading: Float? = null

    fun walk(look: Float) {
        val s = shot ?: return
        val n = Street.ahead(shotsNear, s, look)
        if (n == null) { feel.wall(); trouble = tr("Дальше фото нет", "No photo further on"); return }
        feel.tick(); heading = look
        task { if (Geo.metres(n.at, panoAt!!) > 70) { panoAt = n.at; val more = photosNear(n.at); if (more.isNotEmpty()) shotsNear = more }; open(n) }
    }

    // ---- services with the owner's keys

    private val g = "https://tile.googleapis.com/v1"
    private suspend fun googleSession(k: String, jams: Boolean): String {
        val o = org.json.JSONObject().put("mapType", "roadmap").put("language", tr("ru", "en")).put("region", "AT").put("scale", "scaleFactor2x").put("highDpi", true)
        if (jams) o.put("layerTypes", org.json.JSONArray(listOf("layerTraffic"))).put("overlay", true)
        val s = org.json.JSONObject(wire.post("$g/createSession?key=${enc(k)}", o.toString())).getString("session")
        return "$g/2dtiles/{z}/{x}/{y}?session=$s&key=${enc(k)}"
    }

    /** Google gives out its tiles only for a session; called when they are wanted. */
    suspend fun google() {
        val p = book.now; val k = p.tokens[Service.GOOGLE] ?: return
        try {
            if (p.map == MapKind.GOOGLE && googleMap.isEmpty()) googleMap = googleSession(k, false)
            if (p.jams && Service.TOMTOM !in p.tokens && googleJams.isEmpty()) googleJams = googleSession(k, true)
        } catch (e: Trouble) { trouble = "Google: " + if (e.why == Why.OFFLINE) words(e) else tr("проверь ключ и включи Map Tiles API", "check the key and enable the Map Tiles API") }
    }

    fun sheet(p: Prefs): String {
        val m = p.tokens[Service.MAPBOX]
        return when (p.map) {
            MapKind.GOOGLE -> googleMap
            MapKind.MAPBOX, MapKind.MAPBOX_PHOTO -> if (m == null) "" else "https://api.mapbox.com/styles/v1/mapbox/${if (p.map == MapKind.MAPBOX) "streets-v12" else "satellite-streets-v12"}/tiles/512/{z}/{x}/{y}@2x?access_token=${enc(m)}"
            MapKind.TOMTOM, MapKind.TOMTOM_NIGHT, MapKind.TOMTOM_PHOTO -> p.tokens[Service.TOMTOM]?.let { "https://api.tomtom.com/map/1/tile/" + (when (p.map) { MapKind.TOMTOM -> "basic/main/{z}/{x}/{y}.png?tileSize=512&"; MapKind.TOMTOM_NIGHT -> "basic/night/{z}/{x}/{y}.png?tileSize=512&"; else -> "sat/main/{z}/{x}/{y}.jpg?" }) + "key=${enc(it)}" }.orEmpty()
            MapKind.MAPTILER, MapKind.MAPTILER_PHOTO, MapKind.MAPTILER_TRAILS, MapKind.MAPTILER_WINTER -> p.tokens[Service.MAPTILER]?.let { "https://api.maptiler.com/maps/${tiler(p.map)}/{z}/{x}/{y}@2x.${if (p.map == MapKind.MAPTILER_PHOTO) "jpg" else "png"}?key=${enc(it)}" }.orEmpty()
            else -> ""
        }
    }
    private fun tiler(k: MapKind) = when (k) { MapKind.MAPTILER_PHOTO -> "hybrid-v4"; MapKind.MAPTILER_TRAILS -> "outdoor-v4"; MapKind.MAPTILER_WINTER -> "winter-v4"; else -> "streets-v4" }

    fun flow(p: Prefs): String = if (!p.jams) "" else p.tokens[Service.TOMTOM]?.let { "https://api.tomtom.com/traffic/map/4/tile/flow/relative0/{z}/{x}/{y}.png?tileSize=512&key=${enc(it)}" } ?: googleJams

    /** Road works, accidents and closed roads. */
    fun works(p: Prefs): String = if (!p.jams) "" else p.tokens[Service.TOMTOM]?.let { "https://api.tomtom.com/traffic/map/4/tile/incidents/s0/{z}/{x}/{y}.png?tileSize=512&key=${enc(it)}" }.orEmpty()

    /** Saves a key only after the service accepted it. */
    fun token(s: Service, raw: String) {
        val k = raw.trim(); googleMap = ""; googleJams = ""; tokenState = null
        if (k.isEmpty()) { book.set { it.copy(tokens = it.tokens - s) }; return }
        tokenState = s to tr("Проверяю ключ…", "Checking the key…")
        scope.launch {
            tokenState = s to try {
                prove(s, k)
                book.set { it.copy(tokens = it.tokens + (s to k), jams = it.jams || s == Service.TOMTOM) }; feel.go(); if (s == Service.APPLE) tr("Сохранён, проверится при открытии панорамы", "Saved, will be proved when a panorama opens") else tr("Ключ работает", "The key works")
            } catch (e: CancellationException) { throw e } catch (e: Exception) { feel.fail(); refusal(s, e) }
        }
    }

    private fun refusal(s: Service, e: Exception) = if ((e as? Trouble)?.why in setOf(Why.OFFLINE, Why.HIDDEN, Why.SLOW, Why.UNSAFE)) words(e) else tr("Ключ не подошёл", "The key was not accepted") + if (s == Service.GOOGLE) tr(" или в проекте не включён Map Tiles API", ", or the Map Tiles API is not enabled") else if (s == Service.WINDY) tr(". Новый ключ Windy включается через несколько минут", ". A new Windy key needs a few minutes to start working") else ""

    /** Asks the service itself whether the key is good. */
    private suspend fun prove(s: Service, k: String) {
                when (s) {
                    Service.GOOGLE -> googleSession(k, false)
                    Service.TOMTOM -> wire.bytes("https://api.tomtom.com/traffic/map/4/tile/flow/relative0/10/549/356.png?key=${enc(k)}")
                    Service.MAPBOX -> wire.bytes("https://api.mapbox.com/styles/v1/mapbox/streets-v12/tiles/512/2/2/1?access_token=${enc(k)}")
                    Service.CHARGE -> wire.get("https://api.openchargemap.io/v3/poi/?output=json&latitude=47.8&longitude=13.04&distance=5&maxresults=1&key=${enc(k)}")
                    Service.TANKER -> Fuels.readGermany(wire.get("https://creativecommons.tankerkoenig.de/json/list.php?lat=48.14&lng=11.57&rad=1&sort=dist&type=all&apikey=${enc(k)}"), Fuel.DIESEL)
                    Service.MAPILLARY -> wire.get("https://graph.mapillary.com/images?access_token=${enc(k)}&fields=id&limit=1&bbox=11.57,48.137,11.575,48.14")
                    Service.WINDY -> wire.signed("${Cams.HOME}?limit=1", Cams.HEADER, k)
                    Service.MAPTILER -> wire.bytes("https://api.maptiler.com/maps/streets-v4/2/2/1@2x.png?key=${enc(k)}")
                    Service.APPLE -> if (k.count { it == '.' } != 2 || k.length < 80) throw Trouble(Why.KEY)
                }
    }

    /** What became of each key of the last pasted text. */
    var pasted by mutableStateOf<List<String>>(emptyList()); private set

    /** Finds every key in a text, proves each one and keeps the good ones, encrypted on this phone. */
    fun pasteKeys(t: String, done: () -> Unit = {}, kept: () -> Unit = {}) {
        val k = Keys.find(t)
        if (k.none) { feel.fail(); pasted = listOf(tr("В скопированном тексте нет ключей", "The copied text contains no keys")); return }
        feel.tap(); pasted = listOf(tr("Проверяю ключи…", "Checking the keys…")); googleMap = ""; googleJams = ""
        scope.launch {
            val said = ArrayList<String>(); var good = 0
            suspend fun one(name: String, wrong: (Exception) -> String, save: suspend () -> Unit) {
                said += name + ": " + try { save(); good++; tr("работает", "works") } catch (e: CancellationException) { throw e } catch (e: Exception) { wrong(e) }
                pasted = said.toList()
            }
            for ((m, key) in k.makers) one(m.title, ::words) { val model = Brain.pick(m, brain.models(m, key)) ?: throw Trouble(Why.NONE); book.set { it.copy(keys = it.keys + (m to key), models = it.models + (m to model), brain = if (it.brain in it.keys) it.brain else m) } }
            for ((s, key) in k.services) one(s.title, { refusal(s, it) }) { prove(s, key); book.set { it.copy(tokens = it.tokens + (s to key), jams = it.jams || s == Service.TOMTOM) } }
            if (good > 0) { feel.go(); kept() } else feel.fail(); done()
        }
    }
    // ---- areas without internet

    fun save(km: Double) {
        val a = middle ?: return; feel.tap()
        scope.launch { val name = runCatching { search.name(a) }.getOrNull()?.let { it.note.split(", ").dropLast(1).lastOrNull() ?: it.name } ?: "%.2f, %.2f".format(java.util.Locale.US, a.lat, a.lon); hands.savePack(a, km, "$name, ${(km * 2).toInt()} " + tr("км", "km")) }
    }

    /** [t] on the clock: today, or tomorrow when it is already over. */
    fun time(t: LocalTime?, arriving: Boolean) {
        arrive = arriving && t != null
        moment = t?.let { val z = ZoneId.systemDefault(); val x = LocalDate.now().atTime(it).atZone(z).toInstant(); if (x < Instant.now().minusSeconds(900)) LocalDate.now().plusDays(1).atTime(it).atZone(z).toInstant() else x }
        route()
    }

    fun departures() { val s = spot ?: return; task { board = transit.board(s.at); fresh = Instant.now() } }

    fun ride(r: Ride) { book.set { it.copy(ride = r) }; route() }

    fun route() {
        val to = spot ?: return
        page = Page.WAYS; picked = false; ways = emptyList(); trips = emptyList(); jams = emptyList(); chosen = 0; detail = false
        val from = hands.here.value
        if (from == null) { if (!hands.mayLocate()) hands.askLocation(); trouble = tr("Сначала нужно узнать, где ты", "Your own position is needed first"); return }
        val ride = book.now.ride
        task {
            if (ride == Ride.TRANSIT) { trips = transit.trips(from.at, to.at, moment, arrive); if (trips.isEmpty()) throw Trouble(Why.NONE) }
            else ways = roads.ways(from.at, to.at, ride, book.now)
            fresh = Instant.now(); lives = emptyMap(); if (ride == Ride.CAR) askTraffic(); frame()
            if (ride == Ride.CAR) { busy = false; jams = ways.firstOrNull()?.let { motorways.on(it) } ?: emptyList() }
        }
    }

    fun choose(i: Int) { feel.tick(); picked = true; if (chosen == i) detail = !detail else { chosen = i; detail = book.now.ride == Ride.TRANSIT }; frame() }
    private fun frame() { (ways.getOrNull(chosen)?.line ?: trips.getOrNull(chosen)?.legs?.flatMap { it.path + it.from.at + it.to.at })?.let { look(it) } }

    fun go() {
        val r = ways.getOrNull(chosen) ?: return; val to = spot ?: return; val h = hands.here.value ?: return
        feel.go(); page = Page.HOME; follow = true; if (tilt < 1f) tilt = 45f
        session.start(r, to, h); hands.tripStarted()
    }

    /** The whole rest of the way at one glance. */
    fun overview() { feel.tap(); session.route.value?.let { r -> look(r.line + listOfNotNull(hands.here.value?.at)) } }

    /** On the way there, first to the place that is shown now. */
    fun visit() { val s = spot ?: return; feel.go(); if (session.visit(s)) { spot = null; stations = emptyList(); page = Page.HOME; follow = true } }

    fun stop() { feel.tap(); session.stop(); hands.hush(); ways = emptyList(); trips = emptyList(); stations = emptyList(); spot = null; follow = true; page = Page.HOME }

    fun back() {
        when (page) {
            Page.WAYS -> page = Page.PLACE
            Page.STATIONS -> { stations = emptyList(); page = Page.HOME; if (session.nav.value != null) follow = true }
            Page.CAMERAS -> { cams = emptyList(); job?.cancel(); turn++; busy = false; page = Page.HOME; if (session.nav.value != null) follow = true }
            Page.CAMERA -> { page = camFrom; cam = null }
            Page.DIARY -> page = Page.SETTINGS
            Page.ME -> { meJob?.cancel(); page = Page.HOME; follow = true }
            Page.PANO -> { page = panoFrom; job?.cancel(); turn++; busy = false; photo = null; shot = null; heading = null }
            Page.PLACE -> if (stations.isNotEmpty()) { spot = null; page = Page.STATIONS } else { spot = null; ways = emptyList(); trips = emptyList(); page = Page.HOME; if (session.nav.value != null) follow = true }
            else -> page = Page.HOME
        }
    }

    // ---- the companion

    fun ask(q: String, aloud: Boolean) {
        val t = q.trim(); if (t.isEmpty() || thinking || keysIn(t)) return
        Brain.wish(t)?.takeIf { Deeds.local(t)?.act != Can.WORK }?.let { talk += Line(true, t); talk += Line(false, tr("Ищу: $it", "Searching: $it")); page = Page.HOME; task { follow(Link.Ask(it, true), 0) }; return }
        talk += Line(true, t)
        val n = session.nav.value; val p = book.now; val m = p.brain; val key = p.keys[m]
        fun reply(s: String, done: String = "") { talk += Line(false, s, done); if (aloud) hands.say(s) }
        Brain.local(t, n, session.to)?.let { reply(it); return }
        Deeds.local(t)?.let { x -> reply(if (x.act == Can.WEATHER) now?.let { "${it.sky}. ${it.rain}" } ?: Deeds.words(x) else Deeds.words(x)); act(x); return }
        if (key == null) { reply(tr("Для таких вопросов нужен ключ ${m.title}. Добавь его в настройках.", "Questions like this need a ${m.title} key. Add one in the settings.")); return }
        thinking = true
        brainJob = scope.launch {
            try {
                val model = p.models[m] ?: Brain.pick(m, brain.models(m, key)) ?: throw Trouble(Why.NONE)
                val clock = LocalTime.now().let { "%02d:%02d".format(it.hour, it.minute) }
                val sky = now?.let { "\nWeather here: ${it.sky}, ${it.rain}." }.orEmpty()
                val (said, deed) = Deeds.read(brain.answer(m, key, model, talk.toList(), Brain.facts(n, session.to, session.route.value?.steps ?: emptyList(), clock) + sky))
                reply(said.ifEmpty { deed?.let(Deeds::words) ?: tr("Не понял, скажи иначе", "I did not get that") }, deed?.let(Deeds::words).orEmpty())
                feel.tick(); deed?.let { act(it) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { feel.fail(); talk += Line(false, words(e)) } finally { thinking = false }
        }
    }

    /** Does what was asked for. The answer stays readable for a moment before the page changes. */
    private fun act(x: Deed) {
        if (x.act == Can.LAYER) { layer(x.what, x.on); return }
        if (x.act == Can.PARK) { park(); return }
        scope.launch {
            delay(1200); if (page != Page.ASK) return@launch
            when (x.act) {
                Can.ROUTE, Can.SHOW -> { page = Page.HOME; task { follow(Link.Ask(x.what, x.act == Can.ROUTE), 0) } }
                Can.NEAR -> { page = Page.HOME; near(Need.entries.first { it.name.equals(x.what, true) }) }
                Can.CAR -> if (book.now.parked != null) toCar() else talk += Line(false, tr("Я ещё не знаю, где машина. Скажи «запомни парковку», когда будешь рядом с ней.", "I do not know where the car is yet. Say “remember the parking” next to it."))
                Can.CAMERAS -> { page = Page.HOME; cameras() }; Can.WEATHER -> mePage(); Can.HOME -> door("home"); Can.WORK -> door("work"); else -> Unit
            }
        }
    }
    private fun layer(name: String, on: Boolean) = book.set { q -> when (name) { "traffic" -> q.copy(jams = on); "relief" -> q.copy(relief = on); "buildings" -> q.copy(buildings = on); else -> Deeds.layers()[name]?.let { e -> q.copy(extras = if (on) q.extras + e else q.extras - e) } ?: q } }

    /** Saves a key and proves it by asking the company for its models. */
    fun key(m: Maker, k: String) {
        val t = k.trim()
        models = emptyList(); keyState = ""
        if (t.isEmpty()) { book.set { it.copy(keys = it.keys - m, models = it.models - m) }; return }
        brainJob?.cancel(); thinking = false
        keyState = tr("Проверяю ключ…", "Checking the key…")
        brainJob = scope.launch {
            try {
                val all = brain.models(m, t); models = all
                book.set { it.copy(keys = it.keys + (m to t), models = it.models + (m to (Brain.pick(m, all) ?: throw Trouble(Why.NONE)))) }
                keyState = tr("Ключ работает", "The key works"); feel.go()
            } catch (e: CancellationException) { throw e } catch (e: Exception) { keyState = words(e); feel.fail() }
        }
    }
    fun brainChanged() { brainJob?.cancel(); models = emptyList(); keyState = "" }
}