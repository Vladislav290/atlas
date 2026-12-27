package io.github.atlas

import io.github.atlas.core.*
import io.github.atlas.phone.Sounds
import io.github.atlas.ui.RIDGE
import io.github.atlas.ui.ridges
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

fun res(n: String) = object {}.javaClass.getResource("/$n")!!.readText()

/** The text of an island never looks at the picture. */
private fun blank(): android.graphics.Bitmap { val f = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }; val u = f.get(null) as sun.misc.Unsafe; return u.allocateInstance(android.graphics.Bitmap::class.java) as android.graphics.Bitmap }

class CoreTest {
    @Before fun ru() { russian = true }

    private fun place(s: String, lat: Double, lon: Double, name: String? = null, go: Boolean = false) {
        val l = Links.read(s); assertTrue("$s -> $l", l is Link.Place); l as Link.Place
        assertEquals(s, lat, l.spot.at.lat, 1e-6); assertEquals(s, lon, l.spot.at.lon, 1e-6); assertEquals(s, go, l.go); if (name != null) assertEquals(name, l.spot.name)
    }
    private fun ask(s: String, text: String, go: Boolean = false) = assertEquals(Link.Ask(text, go), Links.read(s))

    @Test fun links() {
        place("47.8095, 13.0550", 47.8095, 13.0550)
        place("geo:47.8,13.04?z=15", 47.8, 13.04)
        place("geo:0,0?q=47.8,13.04(Mirabell%20Garten)", 47.8, 13.04, "Mirabell Garten")
        ask("geo:0,0?q=Getreidegasse+9,+Salzburg", "Getreidegasse 9, Salzburg")
        ask("google.navigation:q=Hallstatt", "Hallstatt", true)
        place("google.navigation:q=47.5,13.6&mode=d", 47.5, 13.6, go = true)
        // the pin counts, not the middle of the screen
        place("https://www.google.com/maps/place/Schloss+Mirabell/@47.80,13.03,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d47.8060!4d13.0417!16s", 47.8060, 13.0417, "Schloss Mirabell")
        place("https://www.google.com/maps/@47.80,13.03,17z", 47.80, 13.03)
        place("https://www.google.com/maps/search/?api=1&query=47.8,13.04", 47.8, 13.04)
        ask("https://www.google.com/maps/search/?api=1&query=pizza+salzburg", "pizza salzburg")
        ask("https://www.google.com/maps/dir/?api=1&destination=M%C3%BCnchen+Hbf&travelmode=transit", "München Hbf", true)
        ask("https://www.google.at/maps/dir/Salzburg/Hallstatt/@47.7,13.3,11z", "Hallstatt", true)
        place("https://maps.google.com/?q=47.8,13.04", 47.8, 13.04)
        place("https://maps.apple.com/?ll=47.8060,13.0417&q=Mirabell", 47.8060, 13.0417, "Mirabell")
        place("https://maps.apple.com/place?coordinate=47.8060,13.0417&name=Mirabell", 47.8060, 13.0417, "Mirabell")
        ask("https://maps.apple.com/?daddr=Linz", "Linz", true)
        place("https://www.openstreetmap.org/?mlat=47.8&mlon=13.04#map=17/47.8/13.04", 47.8, 13.04)
        place("https://www.openstreetmap.org/#map=17/47.81/13.05", 47.81, 13.05)
        assertEquals(Link.Follow("https://maps.app.goo.gl/AbC123"), Links.read("Смотри: https://maps.app.goo.gl/AbC123"))
        assertNull(Links.read("https://google.com.evil.example/maps/@47.8,13.0,17z")); assertNull(Links.read("https://example.com/?q=47,13")); assertNull(Links.read(" "))
        ask("Mirabellplatz", "Mirabellplatz")
        assertTrue(Links.read("geo:95,200") !is Link.Place)
        for (junk in listOf("geo:", "https://", "https://www.google.com/maps/dir/", "google.navigation:", "geo:?q=", "https://maps.apple.com/", "https://www.google.com/maps/place/%ZZ/")) Links.read(junk)
    }

    @Test fun drivesAndPlaces() {
        val ways = Roads.read(res("drive.json"), Ride.CAR)
        assertEquals(2, ways.size); val w = ways[0]
        assertEquals(5532.0, w.metres, 1.0); assertEquals(w.metres, Guide(w).total, 60.0); assertTrue(w.steps.size > 3); assertEquals(w.line.lastIndex, w.steps.last().begin)
        val s = Search.read(res("places.json")); assertTrue(s.isNotEmpty()); assertTrue(s.any { it.stop && Geo.metres(it.at, At(47.813, 13.0457)) < 400 })
    }

    @Test fun trains() {
        val t = Transit.readTrips(res("trips.json")); assertTrue(t.isNotEmpty())
        for (x in t) { assertTrue(x.end > x.start); assertTrue(x.rides.isNotEmpty()); for ((a, b) in x.legs.zipWithNext()) assertTrue("in order", a.to.time!! <= b.from.time!!) }
        assertTrue(t.flatMap { it.rides }.all { it.line.isNotEmpty() && it.towards.isNotEmpty() && it.path.size > 1 })
        val city = Transit.readTrips(res("city.json")); assertTrue("Obus", city.flatMap { it.rides }.any { "Salzburg AG" in it.company })
        assertEquals("no trip twice", city.size, city.distinctBy { it.rides.map { r -> r.line to r.from.planned } to it.end }.size)
        val b = Transit.readBoard(res("board.json")); assertTrue(b.size > 5); assertEquals(b.sortedBy { it.time }, b); assertEquals("ICE 210 stands there once", 1, b.count { it.line == "ICE 210" })
    }

    /** Rides along the real route in one-second steps with GPS noise, and listens. */
    private fun drive(r: Route, speed: Double, noise: Double = 0.0, shift: (Double) -> Double = { 0.0 }, each: (Nav) -> Unit = {}): List<String> {
        val g = Guide(r); val said = ArrayList<String>(); var gone = 0.0; var i = 0; var into = 0.0; var n = 0
        while (true) {
            while (i < r.line.size - 2 && into > Geo.metres(r.line[i], r.line[i + 1])) { into -= Geo.metres(r.line[i], r.line[i + 1]); i++ }
            val a = r.line[i]; val b = r.line[i + 1]; val len = Geo.metres(a, b).coerceAtLeast(0.01); val k = (into / len).coerceAtMost(1.0)
            val e = (sin(n * 1.7) * noise + shift(gone)) / 111_000
            val v = g.on(Here(At(a.lat + (b.lat - a.lat) * k + e, a.lon + (b.lon - a.lon) * k), 6f, speed.toFloat(), Geo.bearing(a, b), n * 1000L))
            each(v); v.say?.let { said += it }
            if (v.arrived || ++n > 5000) return said
            gone += speed; into += speed
        }
    }

    @Test fun guidesToTheEnd() {
        val r = Roads.read(res("drive.json"), Ride.CAR)[0]; var left = 1e9; var strayed = false
        val said = drive(r, 11.0, 7.0) { assertTrue("never backwards ${it.left} > $left", it.left < left + 75); left = it.left; strayed = strayed || it.stray; assertTrue(it.seconds >= 0) }
        assertFalse(strayed); assertEquals("Вы на месте", said.last()); assertEquals(1, said.count { it == "Вы на месте" })
        assertEquals("nothing is said twice", said.size, said.distinct().size)
        assertTrue(said.any { it.endsWith("вы будете на месте") }); assertTrue(said.none { "вы прибыли" in it.lowercase() }); val turns = r.steps.drop(1).dropLast(1); val heard = turns.count { s -> said.any { it.contains(s.text.drop(1)) } }
        assertEquals("every turn is announced", turns.size, heard)
        println("SAID\n" + said.joinToString("\n"))
    }

    /** Salzburg, a stop at Rosenheim, Munich: 150 real kilometres of motorway. */
    @Test fun drivesWithAStop() {
        val r = Roads.read(res("via.json"), Ride.CAR)[0]; assertEquals(1, r.stops.size); assertEquals(1, r.steps.count { it.via }); assertEquals(1, r.steps.count { it.end4 }); assertTrue(r.steps.any { it.lanes.size > 1 }); assertTrue(r.steps.all { it.begin <= r.line.lastIndex && it.end <= r.line.lastIndex })
        assertTrue("steps go on", r.steps.zipWithNext().all { (a, b) -> b.begin >= a.begin }); assertEquals(r.metres, Guide(r).total, 400.0)
        var strayed = false; val said = drive(r, 33.0, 6.0) { strayed = strayed || it.stray }
        assertFalse(strayed); assertEquals(said.toString(), 1, said.count { "Вы на месте" == it }); assertTrue(said.toString(), said.any { "ромежуточная остановка" in it }); assertEquals("Вы на месте", said.last())
        println("SAID2\n" + said.joinToString("\n"))
    }

    @Test fun speedLimits() {
        val line = listOf(At(47.0, 13.0), At(47.01, 13.0), At(47.02, 13.0), At(47.03, 13.0)); val km = Geo.metres(line[0], line[1])
        val j = org.json.JSONObject().put("shape", Geo.pack(line)).put("edges", org.json.JSONArray("""[{"speed_limit":50,"begin_shape_index":0},{"speed_limit":"unlimited","begin_shape_index":1},{"begin_shape_index":2}]""")).toString()
        val l = Roads.readLimits(j, 1000.0, 1000.0 + 3 * km); assertNull(l.at(900.0)); assertEquals(50, l.at(1100.0)); assertEquals(Limits.FREE, l.at(1000 + km * 1.5)); assertNull("unknown stays unknown", l.at(1000 + km * 2.5))
        val real = Roads.read(res("drive.json"), Ride.CAR)[0].line; val again = Geo.line(Geo.pack(real)); assertEquals(real.size, again.size); assertTrue(real.zip(again).all { (a, b) -> Geo.metres(a, b) < 0.2 })
    }

    /** Three clear seconds above the limit give one warning; a stop is added, reached and forgotten. */
    @Test fun warnsOnceAndGoesBy() = runBlocking {
        val r = Roads.read(res("drive.json"), Ride.CAR)[0]; var warned = 0; val bodies = ArrayList<String>(); val spoken = ArrayList<String>()
        val wire = object : Wire { override suspend fun get(url: String, key: String?) = ""; override suspend fun bytes(url: String) = ByteArray(0); override suspend fun hop(url: String): String? = null
            override suspend fun post(url: String, body: String, key: String?): String = if ("trace" in url) org.json.JSONObject().put("shape", org.json.JSONObject(body).getString("encoded_polyline")).put("edges", org.json.JSONArray("""[{"speed_limit":50,"begin_shape_index":0}]""")).toString() else { bodies += body; res("via.json") } }
        val s = Session(CoroutineScope(Dispatchers.Unconfined), Roads(wire), { Prefs() }, { spoken += it }, { warned++ }) {}
        fun at(i: Int, kmh: Int, n: Int) = Here(r.line[i], 5f, kmh / 3.6f, null, n * 1000L)
        s.start(r, Spot(r.line.last(), "Ziel"), at(0, 0, 1)); s.on(at(1, 40, 2)); assertEquals(50, s.nav.value!!.limit); assertFalse(s.nav.value!!.fast)
        for (n in 3..8) s.on(at(2, 70, n)); assertTrue(s.nav.value!!.fast); assertEquals("one warning", 1, warned); s.on(at(3, 48, 9)); assertFalse(s.nav.value!!.fast); s.on(at(3, 54, 10)); assertEquals(1, warned)
        assertTrue(s.visit(Spot(At(47.856, 12.125), "Shell"))); assertEquals(3, org.json.JSONObject(bodies.last()).getJSONArray("locations").length()); assertEquals(listOf("Shell"), s.via.map { it.name }); assertTrue(spoken.toString(), "Заезжаем: Shell" in spoken)
        val v = s.route.value!!; s.on(Here(v.line[v.stops[0] + 4], 5f, 10f, null, 60_000)); for (n in 61..64) s.on(Here(v.line[v.stops[0] + 4], 5f, 10f, null, n * 1000L)); assertTrue("the stop is behind us", s.via.isEmpty())
    }

    @Test fun leavingTheRoadIsNoticedOnce() {
        val r = Roads.read(res("drive.json"), Ride.CAR)[0]; var first = -1.0; var before = false
        drive(r, 11.0, shift = { if (it > 1500) 200.0 else 0.0 }) { if (it.stray && first < 0) first = it.left; if (it.left > r.metres - 1400) before = before || it.stray }
        assertTrue(first > 0); assertFalse(before)
    }

    @Test fun anotherWayIsFound() = runBlocking {
        val body = res("drive.json"); var asked = 0; val spoken = ArrayList<String>()
        val wire = object : Wire { override suspend fun get(url: String, key: String?) = ""; override suspend fun post(url: String, body2: String, key: String?): String { if ("trace" in url) throw Trouble(Why.BUSY); asked++; return body }; override suspend fun hop(url: String): String? = null; override suspend fun bytes(url: String) = ByteArray(0) }
        val s = Session(CoroutineScope(Dispatchers.Unconfined), Roads(wire), { Prefs() }, { spoken += it }) {}
        val r = Roads.read(body, Ride.CAR)[0]; fun at(n: Int, off: Double) = Here(At(r.line[0].lat + off, r.line[0].lon), 5f, 10f, null, n * 1000L)
        s.start(r, Spot(r.line.last(), "X"), at(0, 0.0))
        for (n in 10..14) s.on(at(n, 0.03))
        assertEquals("asks once, not every second", 1, asked); assertTrue("Маршрут перестроен." in spoken); assertFalse(s.seeking.value)
        s.stop(); assertNull(s.nav.value)
    }

    /** The complaint about the other app: squeaking. Here nearly all energy has to lie low, and nothing may click or be loud. */
    @Test fun soundsDoNotSqueak() {
        for ((name, pcm) in Sounds.all) {
            val x = DoubleArray(pcm.size / 2) { pcm[it * 2] / 32768.0 }
            assertTrue("$name quiet", x.maxOf { abs(it) } in 0.03..0.36)
            assertTrue("$name starts and ends softly", abs(x[0]) < 0.001 && abs(x.last()) < 0.002)
            val n = 4096; val part = DoubleArray(n) { x.getOrElse(it) { 0.0 } * (0.5 - 0.5 * cos(2 * PI * it / n)) }; var low = 0.0; var high = 0.0
            for (k in 1 until 1024) { var re = 0.0; var im = 0.0; for (i in 0 until n) { re += part[i] * cos(2 * PI * k * i / n); im += part[i] * sin(2 * PI * k * i / n) }; val e = re * re + im * im; if (k * 48000.0 / n > 1400) high += e else low += e }
            assertTrue("$name high part ${high / low}", high / low < 0.005)
        }
    }

    @Test fun theWheelClicksOncePerRidge() {
        assertEquals(24, ridges(0f, 60f).size); assertEquals(24, ridges(60f, 0f).size); assertEquals(emptyList<Int>(), ridges(1f, 2f)); assertEquals(listOf(1), ridges(2f, 2.6f)); assertEquals(listOf(1), ridges(2.6f, 2f))
        var n = 0; var p = 0f; while (p < 60f) { val q = (p + 0.37f).coerceAtMost(60f); n += ridges(p, q).size; p = q }; assertEquals("slow turning gives the same clicks", (60 / RIDGE).toInt(), n)
    }

    @Test fun companion() {
        assertEquals("gemini-9.1-flash", Brain.pick(Maker.GEMINI, listOf("gemini-9.1-flash", "gemini-9.1-flash-lite", "gemini-9.9-flash-preview", "gemini-9.5-pro")))
        assertEquals("gemini-flash-latest", Brain.pick(Maker.GEMINI, listOf("gemini-9.1-flash", "gemini-flash-latest")))
        assertFalse(Brain.talks(Maker.GROQ, "whisper-large-v3")); assertFalse(Brain.talks(Maker.OPENROUTER, "some/model")); assertTrue(Brain.talks(Maker.OPENROUTER, "some/model:free")); assertNull(Brain.pick(Maker.GROQ, emptyList()))
        assertEquals("Халльштатт", Brain.wish("Поехали в Халльштатт!")); assertEquals("Linz Hbf", Brain.wish("take me to Linz Hbf")); assertNull(Brain.wish("Поехали уже?"))
        val r = Roads.read(res("drive.json"), Ride.CAR)[0]; val n = Guide(r).on(Here(r.line[0], 5f)); val to = Spot(r.line.last(), "Mirabell")
        assertTrue(Brain.local("Куда дальше?", n, to)!!.startsWith("Через")); assertTrue(Brain.local("сколько осталось", n, to)!!.contains("Mirabell")); assertNull(Brain.local("Расскажи про историю этого города", n, to)); assertNull(Brain.local("куда дальше", null, null))
        val f = Brain.facts(n, to, r.steps, "10:00"); assertFalse("no coordinates leave the phone", Regex("""\d{1,2}\.\d{4,}""").containsMatchIn(f))
    }

    @Test fun streetPhotos() {
        val hbf = At(47.8130, 13.0457); val all = Street.read(res("street.json")); assertTrue(all.size > 10); val s = Street.best(all, hbf)!!
        assertTrue(s.round); assertTrue(Geo.metres(s.at, hbf) < 120); assertTrue(s.small.startsWith("https://") && s.author.isNotEmpty()); assertEquals("CC-BY-SA-4.0", s.licence)
        val on = all.firstNotNullOf { a -> (0..7).firstNotNullOfOrNull { k -> Street.ahead(all, a, k * 45f)?.let { Triple(a, k * 45f, it) } } }
        val off = kotlin.math.abs((Geo.bearing(on.first.at, on.third.at) - on.second + 540) % 360 - 180); assertTrue("walks where it looks: $off", off < 50)
        assertEquals(emptyList<Shot>(), Street.read("""{"features":[]}"""))
    }

    @Test fun lookingAround() {
        fun ray(g: io.github.atlas.ui.Gaze): FloatArray = g.matrix().let { floatArrayOf(it[6], it[7], it[8]) }
        val right = ray(io.github.atlas.ui.Gaze(yaw = 90f)); assertEquals(1f, right[0], 1e-4f); val up = ray(io.github.atlas.ui.Gaze(pitch = 80f)); assertTrue(up[1] > 0.95f)
        val m = io.github.atlas.ui.Gaze(33f, 21f).matrix(); for (a in 0..2) for (b in 0..2) assertEquals("no stretching", if (a == b) 1f else 0f, (0..2).map { m[a * 3 + it] * m[b * 3 + it] }.sum(), 1e-4f)
        val g = io.github.atlas.ui.Gaze().turned(100f, 0f, 1f, 1000); assertTrue("dragging right looks left", g.yaw < 0); assertEquals(25f, io.github.atlas.ui.Gaze().turned(0f, 0f, 9f, 1000).fov, 0f); assertEquals(85f, io.github.atlas.ui.Gaze().turned(0f, 99999f, 1f, 1000).pitch, 0f)
    }

    @Test fun motorwayTrouble() {
        val j = Motorways.read(res("autobahn.json")); assertTrue(j.isNotEmpty()); assertTrue(j.all { it.title.startsWith("A8") && it.text.isNotEmpty() })
        fun way(line: List<At>) = Route(Ride.CAR, line, 1.0, 1.0, listOf(Step(1, "Двигайтесь по A 8.", "A 8", 1.0, 1.0, 0, 1)))
        val there = way(listOf(At(j[0].at.lat, j[0].at.lon - 0.05), At(j[0].at.lat, j[0].at.lon + 0.05))); assertEquals(listOf("A8"), Motorways.names(there)); assertEquals("Austria has an A8 too", emptyList<String>(), Motorways.names(way(listOf(At(46.6, 13.8), At(46.7, 13.9)))))
        val wire = object : Wire { override suspend fun get(url: String, key: String?) = res("autobahn.json"); override suspend fun post(url: String, body: String, key: String?) = ""; override suspend fun bytes(url: String) = ByteArray(0); override suspend fun hop(url: String): String? = null }
        runBlocking { assertTrue(Motorways(wire).on(there).isNotEmpty()); assertEquals(emptyList<Jam>(), Motorways(wire).on(way(listOf(At(52.0, 8.0), At(52.1, 8.0))))) }
    }

    @Test fun savedAreasStayInsideTheRules() { for (la in listOf(0.0, 47.8, 60.0)) assertTrue("$la ${Area.tiles(At(la, 13.0), 25.0)}", Area.tiles(At(la, 13.0), 25.0) in 200..Area.MAX_TILES); val (a, b) = Area.box(At(47.8, 13.0), 10.0); assertEquals(20_000.0, Geo.metres(a, At(b.lat, a.lon)), 150.0) }

    @Test fun signs() {
        val l = io.github.atlas.ui.Logos
        for ((n, id) in mapOf("OEBB Personenverkehr AG Kundenservice" to R.drawable.logo_oebb, "Österreichische Postbus AG - N (Salzb)" to R.drawable.logo_postbus, "Salzburg AG (OBus)" to R.drawable.logo_salzburgag, "DB Regio AG S-Bahn München" to R.drawable.logo_sbahnmuc, "DB Fernverkehr AG" to R.drawable.logo_db,
            "DB RegioNetz Verkehrs GmbH Südostbayernbahn" to R.drawable.logo_sob, "Straßenbahn München" to R.drawable.logo_mvg, "WESTbahn Management GmbH" to R.drawable.logo_westbahn, "FlixTrain-de" to R.drawable.logo_flix, "Bus RV Oberbayern" to R.drawable.logo_rvo, "Linz Linien GmbH" to R.drawable.logo_linz)) assertEquals(n, id, l.of(n))
        assertNull(l.of("Albus")); assertNull(l.of("Wilhelm Welser Verkehrsbetriebe GmbH")); assertEquals("A", l.letters("Albus")); assertEquals("WW", l.letters("Wilhelm Welser Verkehrsbetriebe GmbH"))
    }

    @Test fun keysAreOnlyUsedWhenThere() {
        fun look(p: Prefs, sheet: String = "", jams: String = "") = MapLook.of(p, false, "at", true, sheet, jams)
        assertEquals("own map instead of an empty one", MapKind.DETAIL, look(Prefs(map = MapKind.GOOGLE)).kind); assertEquals(MapKind.GOOGLE, look(Prefs(map = MapKind.GOOGLE), "https://x/{z}").kind)
        assertTrue(StyleForge.credit(look(Prefs(), jams = "https://api.tomtom.com/x")).contains("TomTom"))
    }

    @Test fun keysAreToldApart() {
        val g = "gsk_" + "a1B2".repeat(10); val q = "AQ." + "Zz9_-".repeat(8); val m = "pk.eyJ" + "abc1".repeat(8) + "." + "xYz0".repeat(5); val tt = "01234567-89ab-cdef-0123-456789abcdef"; val az = "AIza" + "Q7w-_".repeat(7); val az2 = "AIza" + "K3e_-".repeat(7); val ap = "eyJ" + "h".repeat(30) + ".eyJ" + "p".repeat(30) + "." + "s".repeat(40)
        val k = Keys.find("$tt - томтом ключ  $q - Джемини ключ $g - грок ключ $m - мапбокс")
        assertEquals(mapOf(Maker.GROQ to g, Maker.GEMINI to q), k.makers); assertEquals(mapOf(Service.TOMTOM to tt, Service.MAPBOX to m), k.services)
        val two = Keys.find("$az - Gemini\n$az2 - Google Maps\n$ap"); assertEquals(az, two.makers[Maker.GEMINI]); assertEquals(az2, two.services[Service.GOOGLE]); assertEquals(ap, two.services[Service.APPLE]); assertEquals(az, Keys.find(az).services[Service.GOOGLE])
        val u2 = "11111111-2222-3333-4444-555555555555"; val u3 = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"; val three = Keys.find("$tt - tomtom, $u2 - open charge map; $u3 - tankerkönig; MLY|123456789|" + "ab12".repeat(8)); val ahead = Keys.find("TomTom: $tt\nOpen Charge Map: $u2\nTankerkönig: $u3"); assertEquals(listOf(tt, u2, u3), listOf(Service.TOMTOM, Service.CHARGE, Service.TANKER).map { ahead.services[it] })
        assertEquals(tt, three.services[Service.TOMTOM]); assertEquals(u2, three.services[Service.CHARGE]); assertEquals(u3, three.services[Service.TANKER]); assertTrue(three.services.getValue(Service.MAPILLARY).startsWith("MLY|"))
        assertTrue(Keys.find("просто текст, 47.8, 13.0 https://example.com/pk.html").none); assertTrue(Keys.find("").none)
    }

    @Test fun plainKeysNeedTheirName() {
        val w = "ab1C".repeat(8); val m = "Zy9xW8v7U6t5S4r3Q2p1"
        for (x in listOf("$w windy $m maptiler", "$m maptiler $w windy", "Windy: $w\nMapTiler: $m", "$w - винди, $m - маптайлер")) assertEquals(x, mapOf(Service.WINDY to w, Service.MAPTILER to m), Keys.find(x).services)
        assertTrue("nobody knows whose it is", Keys.find("$w $m").none); assertTrue(Keys.find("$w - mistral").services.isEmpty())
        val tt = "01234567-89ab-cdef-0123-456789abcdef"; assertEquals(mapOf(Service.TOMTOM to tt, Service.WINDY to w), Keys.find("$tt tomtom $w windy").services)
    }
    @Test fun camerasAreRead() {
        val c = Cams.read(res("cams.json")); assertEquals(listOf("1100000002", "1100000001", "1100000004"), c.map { it.id }); assertFalse(c[0].live); assertTrue(c[0].player.endsWith("/day")); assertTrue(c[0].picture.startsWith("https://imgproxy.windy.com/p.jpg")); assertEquals("Grödig, Austria", c[0].place)
        assertTrue(c[1].live && c[1].player.endsWith("/live")); assertTrue(c[1].picture.endsWith("t2.jpg"))
        assertEquals("strange addresses are dropped", listOf("", "", "https://www.windy.com/webcams/1100000004"), listOf(c[2].picture, c[2].player, c[2].page)); assertTrue(Cams.read("{}").isEmpty())
    }
    @Test fun sharedKeysAreSealedAndJoined() {
        val v = Vault("a".repeat(64), "x"); val all = mapOf("s:WINDY" to Held("key-one", 5), "k:GROQ" to Held("", 9), "z:NEW" to Held("later", 3)); val b = v.seal(all, 77)
        assertEquals(all to 77L, v.open(b)); assertFalse("key-one" in String(b, Charsets.ISO_8859_1)); assertNull("another secret", Vault("b".repeat(64), "x").open(b)); assertNull("changed on the way", v.open(b.also { it[20] = (it[20] + 1).toByte() })); assertNull(v.open(ByteArray(3)))
        // Entered on one, taken by the other, removed there, gone on the first
        var p1 = Vault.stamp(Prefs(), Prefs(tokens = mapOf(Service.WINDY to "w"), keys = mapOf(Maker.GROQ to "g")), 100); var p2 = Prefs(tokens = mapOf(Service.TOMTOM to "old"))
        p2 = Vault.take(p2, Vault.mine(p1)); assertEquals(mapOf(Service.WINDY to "w", Service.TOMTOM to "old"), p2.tokens); assertEquals(Maker.GROQ, p2.brain); assertEquals(100L, p2.stamps["s:WINDY"])
        val gone = p2.copy(tokens = p2.tokens - Service.WINDY); p2 = Vault.stamp(p2, gone, 200); p1 = Vault.take(p1, Vault.mine(p2)); assertEquals(mapOf(Service.TOMTOM to "old"), p1.tokens); assertEquals(p1.stamps, p2.stamps)
        p1 = Vault.stamp(p1, p1.copy(tokens = p1.tokens + (Service.WINDY to "new")), 150); p2 = Vault.take(p2, Vault.mine(p1)); assertEquals("a clock behind does not lose a change", "new", p2.tokens[Service.WINDY])
        assertEquals("nothing to do", p2, Vault.take(p2, Vault.mine(p1))); assertEquals("a key this version does not know survives", "later", Vault.join(all, Vault.mine(p1))["z:NEW"]!!.v)
    }
    /** A phone on a table: the position trembles, but nothing has to move for it. */
    @Test fun restingPhoneIsLeftInPeace() {
        val rnd = java.util.Random(3); val home = At(47.8, 13.04); val m = 1 / 111_195.0; val c = Calm(); var still = 0; var shown: At? = null; var moves = 0
        for (s in 0 until 300) { val h = Here(At(home.lat + rnd.nextGaussian() * 2.5 * m, home.lon + rnd.nextGaussian() * 2.5 * m / 0.67), 9f, 0.2f, null, s * 1000L); if (c.on(h, s * 1000L)) still++; if (Calm.worth(shown, h.at, h.acc, h.speed, false)) { shown = h.at; moves++ } }
        assertTrue("rests most of the time: $still", still > 240); assertTrue("the dot moved $moves times", moves < 45)
        for (s in 0 until 10) c.on(Here(At(home.lat + s * 6 * m, home.lon), 9f, 1.4f), 300_000L + s * 1000); assertFalse("walking wakes it", c.still); assertTrue("a trip is followed closely", Calm.worth(home, At(home.lat + 2 * m, home.lon), 9f, 0f, true)); assertTrue("who walks is followed", Calm.worth(home, At(home.lat + 3 * m, home.lon), 9f, 1.3f, false))
    }
    @Test fun blockedNamesAreFoundElsewhere() {
        val good = java.net.InetAddress.getByAddress(byteArrayOf(18, 1, 2, 3)); assertEquals(listOf(good), Names.find("a.example", { listOf(java.net.InetAddress.getByAddress(ByteArray(4))) }, { listOf(good) })); assertEquals(listOf(good), Names.find("a.example", { throw java.net.UnknownHostException() }, { throw java.io.IOException() }))
        assertThrows(java.net.UnknownHostException::class.java) { Names.find("b.example", { emptyList() }, { emptyList() }) }
    }
    @Test fun trafficChangesTheTimeAndOffersAWay() = kotlinx.coroutines.runBlocking<Unit> {
        val all = Roads.read(res("drive.json"), Ride.CAR); val slow = all[0]; val said = ArrayList<String>(); val done = ArrayList<Pair<Drive, Boolean>>(); val job = kotlinx.coroutines.SupervisorJob()
        val w = object : Wire { override suspend fun get(url: String, key: String?) = ""; override suspend fun post(url: String, body: String, key: String?) = if ("trace" in url) throw Trouble(Why.BUSY) else res("drive.json"); override suspend fun bytes(url: String) = ByteArray(0); override suspend fun hop(url: String): String? = null }
        var first = true; val s = Session(kotlinx.coroutines.CoroutineScope(job + kotlinx.coroutines.Dispatchers.Unconfined), Roads(w), { Prefs() }, { said += it }, live = { if (first) { first = false; Live(3000.0, 1500.0) } else Live(1200.0, 0.0) }, over2 = { d, a, _ -> done += d to a }) {}
        val to = Spot(slow.line.last(), "Ziel"); s.start(slow, to, Here(slow.line[0], 5f, 10f, null, 1000)); val b = s.better.value; assertNotNull("a faster way is offered", b); assertEquals(1800.0, b!!.second, 1.0); assertTrue(said.any { "быстрее" in it })
        s.on(Here(slow.line[1], 5f, 10f, null, 2000)); assertEquals("the time counts the jam", 3000.0, s.nav.value!!.seconds, 120.0); s.takeBetter(); assertNull(s.better.value); assertTrue("the offered way is taken", b.first == s.route.value)
        for ((i, p) in Traffic.thin(slow.line, 60).withIndex()) s.on(Here(p, 5f, 15f, null, 3000L + i * 1000)); s.stop(); assertEquals(1, done.size); assertTrue(done[0].first.metres > 200); assertEquals("Ziel", done[0].first.name); assertEquals(54, done[0].first.top); assertEquals(done.map { it.first }, Diary.read(Diary.write(done.map { it.first }))); assertTrue(Diary.read("broken").isEmpty()); job.cancel()
        assertEquals(140, Traffic.thin(List(5000) { At(it / 1e4, 0.0) }).size); assertFalse(Traffic.worth(3000.0, 2800.0)); assertFalse(Traffic.worth(20_000.0, 19_600.0)); assertTrue(Traffic.worth(2000.0, 1500.0)); assertEquals(slow.metres / 2, Traffic.rest(slow, slow.metres / 2).metres, 1.0)
    }
    @Test fun companionUnderstandsWishes() {
        assertEquals(Deed(Can.LAYER, "planes"), Deeds.local("Покажи самолёты")); assertEquals(Deed(Can.LAYER, "rain", false), Deeds.local("убери дождь с карты")); assertEquals(Deed(Can.LAYER, "traffic"), Deeds.local("включи пробки")); assertEquals(Deed(Can.WEATHER), Deeds.local("Будет дождь?"))
        assertEquals(Deed(Can.PARK), Deeds.local("Запомни парковку")); assertEquals(Deed(Can.HOME), Deeds.local("Поехали домой!")); assertEquals(Deed(Can.WORK), Deeds.local("на работу")); assertEquals(Deed(Can.CAR), Deeds.local("Где моя машина?")); assertEquals(Deed(Can.NEAR, "cafe"), Deeds.local("Хочу кофе")); assertEquals(Deed(Can.NEAR, "fuel"), Deeds.local("Найди заправку")); assertEquals(Deed(Can.CAMERAS), Deeds.local("покажи камеры рядом"))
        for (q in listOf("Расскажи про историю Зальцбурга", "Почему небо синее?", "Сколько стоит кофе в Вене обычно зимой?")) assertNull(q, Deeds.local(q))
        assertEquals("Включаю." to Deed(Can.LAYER, "snow"), Deeds.read("Включаю.\nDO {\"act\":\"layer\",\"what\":\"snow\",\"on\":true}")); assertEquals("Едем!" to Deed(Can.ROUTE, "Hallstatt"), Deeds.read("Едем!\n```DO {\"act\":\"route\",\"what\":\"Hallstatt\"}```"))
        assertEquals("only what is on the list", "Готово" to null, Deeds.read("Готово\nDO {\"act\":\"erase\",\"what\":\"all\"}")); assertEquals("x" to null, Deeds.read("x\nDO {\"act\":\"layer\",\"what\":\"secret\"}")); assertEquals("Просто ответ. DO it!" to null, Deeds.read("Просто ответ. DO it!")); assertEquals("y" to null, Deeds.read("y\nDO {broken}"))
        for (x in Can.entries) assertTrue(Deeds.words(Deed(x, if (x == Can.NEAR) "cafe" else if (x == Can.LAYER) "rail" else "Wien")).length > 5)
    }
    @Test fun layersAreRead() {
        val p = Extras.readPlanes(PLANES); assertEquals(listOf("44d068", "c"), p.map { it.id }); assertEquals("AUA12", p[0].name); assertEquals(10668, p[0].height); assertEquals(857, p[0].speed); assertEquals(122.1f, p[0].course, 0.01f); assertEquals(1280, p[1].height)
        assertEquals("https://tilecache.rainviewer.com/v2/radar/new/512/{z}/{x}/{y}/2/1_1.png", Extras.readRain(RADAR))
        fun now(vararg mm: Double) = Extras.readNow("""{"current":{"temperature_2m":9.4,"apparent_temperature":7.6,"weather_code":61,"wind_speed_10m":3},"minutely_15":{"time":[${mm.indices.joinToString { "${900_000 + it * 900}" }}],"precipitation":[${mm.joinToString()}]}}""", java.time.Instant.ofEpochSecond(900_300))
        assertNull(now(0.0, 0.0, 0.0).rainIn); assertEquals(25, now(0.0, 0.0, 0.3).rainIn); assertEquals(0, now(0.4, 0.2, 0.0).rainIn); assertEquals(25, now(0.4, 0.2, 0.0).dryIn); assertEquals(8, now(0.0).feels); assertNull(now(0.5, 0.5).dryIn)
        assertNotNull(Extras.readNow(res("now.json"), java.time.Instant.ofEpochSecond(1798295400)).sunset)
    }
    @Test fun fuelPrices() {
        val a = Fuels.readAustria(res("fuel_at.json")); assertEquals(10, a.size); assertTrue(a.count { it.price != null } in 1..9); assertTrue(a.any { it.price == null }); assertTrue(a.all { it.price == null || it.price in 0.5..4.0 }); assertTrue(a.any { it.open == false })
        val g = Fuels.readGermany(res("fuel_de.json"), Fuel.E10); assertTrue(g.isNotEmpty()); assertTrue(g.all { it.name.isNotEmpty() && it.credit.contains("CC BY") })
        assertEquals(Why.KEY, runCatching { Fuels.readGermany("""{"ok":false,"message":"apikey falsch"}""", Fuel.E5) }.exceptionOrNull().let { (it as Trouble).why })
        val hbf = At(47.8130, 13.0457); val asked = ArrayList<String>()
        fun wire(brokenAt: Boolean) = object : Wire { override suspend fun get(url: String, key: String?): String { asked += url; if ("e-control" in url) { if (brokenAt) throw Trouble(Why.OFFLINE); return res("fuel_at.json") }; return res("fuel_de.json") }; override suspend fun post(url: String, body: String, key: String?) = ""; override suspend fun bytes(url: String) = ByteArray(0); override suspend fun hop(url: String): String? = null }
        runBlocking {
            assertEquals(10, Fuels(wire(false)).near(hbf, Fuel.DIESEL, null).size); assertEquals("without a key Germany is not asked", 1, asked.size)
            assertEquals("Munich is too far away from Salzburg", 10, Fuels(wire(false)).near(hbf, Fuel.DIESEL, "k").size)
            assertTrue(runCatching { Fuels(wire(true)).near(hbf, Fuel.DIESEL, null) }.exceptionOrNull() is Trouble); assertFalse(Fuels.known(At(48.85, 2.35)))
        }
    }

    @Test fun charging() {
        val c = Chargers.read(res("charge.json")); assertEquals(3, c.size); assertEquals("Ionity", c[0].name); assertEquals(350.0, c[0].kw, 0.0); assertEquals(listOf(Plug("CCS", 350.0, 6)), c[0].plugs); assertEquals(true, c[0].works); assertTrue("CC BY 4.0" in c[0].credit)
        assertEquals("Garage", c[1].name); assertEquals(false, c[1].works); assertEquals(0.0, c[1].kw, 0.0); assertEquals("Weg 2", c[1].address); assertNull(c[2].works); assertEquals("Open Charge Map", c[2].credit)
    }

    @Test fun weatherAndStories() {
        assertTrue(About.readWeather(res("weather.json")).toString().contains("°")); assertEquals("-3° снег, ветер 40 км/ч", Sky2(-3, 73, 40).toString())
        val s = About.readStory(res("story.json")); if (s != null) { assertTrue(s.page.startsWith("https://")); assertFalse("\u0301" in s.text) }; assertNull(About.readStory("""{"batchcomplete":""}"""))
    }

    @Test fun storyIsAboutTheNamedPlace() {
        val long = "Город на реке, известный своей крепостью и музыкой."
        fun page(lat: Double, more: String = "") = """{"query":{"pages":{"1":{"pageid":1,"title":"Город","extract":"$long","fullurl":"https://ru.wikipedia.org/wiki/x","coordinates":[{"lat":$lat,"lon":13.0}]$more}}}}"""
        val at = At(47.8, 13.0)
        assertEquals("Город", About.readNamed(page(47.81), at).story?.title); assertNull("a namesake far away", About.readNamed(page(50.0), at).story)
        assertNull("a list of namesakes", About.readNamed(page(47.8, ""","pageprops":{"disambiguation":""}"""), at).story)
        assertEquals("Зальцбург", About.readNamed(page(47.8, ""","langlinks":[{"lang":"ru","*":"Зальцбург"}]"""), at).russian)
        assertNull(About.readNamed("""{"query":{"pages":{"-1":{"title":"Нет","missing":""}}}}""", at).story)
    }

    @Test fun storyAsksOnceAndWaitsOutARefusal() = kotlinx.coroutines.runBlocking<Unit> {
        var asked = 0; val was = russian; russian = true
        val w = object : Wire {
            override suspend fun get(url: String, key: String?): String { if (++asked == 1) throw Trouble(Why.BUSY); return """{"query":{"pages":{"1":{"title":"Вена","extract":"Столица Австрии, большой город на реке Дунай.","coordinates":[{"lat":48.2,"lon":16.37}]}}}}""" }
            override suspend fun post(url: String, body: String, key: String?) = ""; override suspend fun bytes(url: String) = ByteArray(0); override suspend fun hop(url: String): String? = null
        }
        try { val a = About(w); val s = Spot(At(48.2, 16.37), "Вена"); assertEquals("Вена", a.story(s)?.title); assertEquals(2, asked); a.story(s); assertEquals(2, asked) } finally { russian = was }
    }

    /** One real trip with a change, moved by hand the way delays move it. */
    @Test fun followsATrip() {
        val t = Transit.readTrips(res("trips.json")).first { it.rides.size >= 2 }; val a = t.rides[0]; val b = t.rides[1]
        fun act(x: java.time.Instant) = Follow.stage(t, x)?.act
        assertEquals(Act.LEAVE, act(t.start.minusSeconds(1800))); assertEquals(Act.RIDE, act(a.from.time!!.plusSeconds(60))); assertEquals(Act.RIDE, act(b.to.time!!.minusSeconds(30))); assertNull(Follow.stage(t, t.end))
        val s = Follow.stage(t, a.to.time!!.minusSeconds(120))!!; assertEquals(2, s.minutes(a.to.time!!.minusSeconds(120))); assertTrue(s.title.startsWith("Выйти: ")); assertTrue(s.title.contains(a.to.name))
        var last = -1f; var x = t.start; while (x < t.end) { val g = Follow.stage(t, x)!!; assertTrue(g.part >= last); last = g.part; assertTrue("no time runs out in the past", g.until >= x); x = x.plusSeconds(45) }
        val said = HashSet<String>(); x = t.start.minusSeconds(900); while (x <= t.end) { Follow.calls(t, x).forEach { said += it.first }; x = x.plusSeconds(20) }
        assertTrue(said.toString(), said.containsAll(listOf("leave", "off" + a.trip, "off" + b.trip, "end")))

        fun moved(l: Leg, min: Long) = l.copy(from = l.from.copy(time = l.from.time!!.plusSeconds(min * 60)), to = l.to.copy(time = l.to.time!!.plusSeconds(min * 60)))
        fun with(o: Leg, n: Leg) = t.copy(legs = t.legs.map { if (it === o) n else it })
        assertEquals(emptyList<Any>(), Follow.news(t, t)); assertEquals(emptyList<Any>(), Follow.news(t, with(a, moved(a, 1))))
        val late = Follow.news(t, with(a, moved(a, 40))).map { it.second }; assertTrue(late.toString(), late.any { "опаздывает на 40 мин" in it }); assertTrue(late.toString(), late.any { "Пересадка на ${b.line} не успевается" == it })
        assertTrue(Follow.news(t, with(a, a.copy(cancelled = true))).any { "отменён" in it.second })
        val p1 = with(a, a.copy(from = a.from.copy(track = "4"))); assertTrue(Follow.news(p1, with(a, a.copy(from = a.from.copy(track = "7")))).any { "платформа 7" in it.second })
    }

    @Test fun timesOfThisMinute() {
        val t = Transit.readTrips(res("trips.json"))[0]; val a = t.rides[0]; assertTrue(a.trip.isNotEmpty() && a.from.id.isNotEmpty())
        val same = Transit.readLive(res("live.json"), a); assertEquals(a.from.name, same.from.name); assertEquals(a.from.planned, same.from.planned); assertEquals(a.to.planned, same.to.planned)
        // five minutes late from our station on
        val j = org.json.JSONObject(res("live.json")); val l = j.getJSONArray("legs").getJSONObject(0); l.put("realTime", true)
        fun late(o: org.json.JSONObject) { for (k in listOf("departure", "arrival")) o.optString(k).takeIf { it.isNotEmpty() }?.let { o.put(k, java.time.Instant.parse(it).plusSeconds(300).toString()) } }
        late(l.getJSONObject("from")); late(l.getJSONObject("to")); l.optJSONArray("intermediateStops")?.let { m -> for (i in 0 until m.length()) late(m.getJSONObject(i)) }
        val x = Transit.readLive(j.toString(), a); assertTrue(x.live); assertEquals(5L, x.from.late); assertEquals(5L, x.to.late); assertFalse(x.cancelled)
    }

    @Test fun mapillary() {
        val s = Street.readMapillary("""{"data":[{"id":"7","computed_geometry":{"type":"Point","coordinates":[13.04,47.81]},"compass_angle":12.5,"is_pano":true,"thumb_2048_url":"https://x.example/a.jpg","captured_at":1700000000000,"creator":{"username":"anna"}},{"id":"8"}]}""")
        assertEquals(1, s.size); assertTrue(s[0].round); assertEquals("2023", s[0].year); assertEquals("Mapillary", s[0].source); assertTrue(s[0].page.endsWith("7")); assertEquals(emptyList<Shot>(), Street.readMapillary("{}"))
    }

    @Test fun island() {
        val i = io.github.atlas.phone.Island; val pic = blank()
        val long = io.github.atlas.phone.Card("150 м · " + "Поверните направо на очень длинную улицу ".repeat(6), "150 м", "22 мин · 5,5 км ".repeat(20), "03:19", 0.42f, pic, 0xFF7DA2FF.toInt(), true)
        val t = i.payload(long); assertTrue("Xiaomi allows 3072 bytes, here ${t.toByteArray().size}", t.toByteArray().size < 3072); val v = org.json.JSONObject(t).getJSONObject("param_v2")
        assertTrue(v.getBoolean("enableFloat")); val big = v.getJSONObject("param_island").getJSONObject("bigIslandArea"); assertEquals("150 м", big.getJSONObject("imageTextInfoLeft").getJSONObject("textInfo").getString("title")); assertEquals(42, big.getJSONObject("progressTextInfo").getJSONObject("progressInfo").getInt("progress")); assertEquals("#7DA2FF", v.getJSONObject("baseInfo").getString("colorTitle"))
        // what Hyper Bridge looks for
        val rx = Regex("^\\d+([,.]\\d+)?\\s*(m|km|ft|mi|yd|yards|miles|meters)", RegexOption.IGNORE_CASE)
        assertEquals("150 m", rx.find(i.latin("150 м · Поверните"))!!.value); assertEquals("1,5 km", rx.find(i.latin("1,5 км · Прямо"))!!.value); assertEquals("5 мин", i.latin("5 мин"))
    }

    @Test fun settingsSurvive() {
        val p = Prefs(ThemeMode.AMOLED, 38, MapKind.NIGHT, false, true, 90, false, false, false, "v", 1.2f, Ride.BIKE, true, true, Maker.GROQ, mapOf(Maker.GROQ to "test"), mapOf(Maker.GROQ to "m"), listOf(Spot(At(1.5, 2.5), "A", "B", true)), mapOf(Service.TOMTOM to "k"), listOf(Spot(At(3.5, 4.5), "C")), true, Fuel.E10, mapOf("s:TOMTOM" to 5L), false, setOf(Extra.RAIL, Extra.SNOW), Spot(At(5.5, 6.5), "Car", "10:00"))
        assertEquals(p, Prefs.of(p.toJson())); assertEquals(Prefs(), Prefs.of("{}"))
        assertEquals("300 метров", Say.spoken(296.0)); assertEquals("1,2 километра", Say.spoken(1180.0)); assertEquals("2 километра", Say.spoken(2020.0)); assertEquals("1,5 км", Say.metres(1510.0)); assertEquals("1 ч 5 мин", Say.time(3900.0)); assertEquals("2 пересадки", Say.transfers(2))
    }
}