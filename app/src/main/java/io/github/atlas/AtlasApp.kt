package io.github.atlas

import android.app.Application
import android.content.Context
import io.github.atlas.core.*
import io.github.atlas.phone.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface Disk { fun read(): String?; fun write(text: String) }

/** Settings, keys and recent places. */
class Book(private val disk: Disk, scope: CoroutineScope) {
    private val state = MutableStateFlow(runCatching { disk.read()?.let(Prefs::of) }.getOrNull() ?: Prefs())
    val prefs: StateFlow<Prefs> = state
    val now get() = state.value
    init { scope.launch(Dispatchers.IO) { state.drop(1).conflate().collect { runCatching { disk.write(it.toJson()) } } } }
    fun set(f: (Prefs) -> Prefs) { val a = state.value; state.value = Vault.stamp(a, f(a), System.currentTimeMillis()) }
    /** Keys that came from another phone keep their own time. */
    fun take(all: Map<String, Held>) { state.value = Vault.take(state.value, all) }
    fun visited(s: Spot) = set { p -> p.copy(recent = (listOf(s) + p.recent.filter { Geo.metres(it.at, s.at) > 30 }).take(12)) }
}

class AtlasApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val book by lazy { Book(SafeDisk(this), scope) }
    val feel by lazy { Feel(this) { book.now } }
    val voice by lazy { Voice(this) { book.now } }
    val finder by lazy { Finder(this) }
    val packs by lazy { Packs(this) }
    val island by lazy { Island(this) }
    /** The trip by public transport that is being followed. */
    val trip = MutableStateFlow<Trip?>(null)
    private val traffic = Traffic(Web)
    private val diaryDisk by lazy { SafeDisk(this, "diary.bin") }
    val diary = MutableStateFlow<List<Drive>>(emptyList())
    private fun keep(f: (List<Drive>) -> List<Drive>) { diary.value = f(diary.value).take(Diary.MOST); val now = diary.value; scope.launch(Dispatchers.IO) { runCatching { diaryDisk.write(Diary.write(now)) } } }
    fun clearDiary() = keep { emptyList() }
    /** A trip is over: into the diary, and the car stands where the drive ended. */
    private fun finished(d: Drive, arrived: Boolean, at: At?) {
        keep { listOf(d) + it }
        if (arrived && d.ride == Ride.CAR && at != null) book.set { it.copy(parked = Spot(at, tr("Моя машина", "My car"), tr("с ", "since ") + hm(java.time.Instant.now()) + ", ${d.name}")) }
    }
    val session by lazy { Session(scope, Roads(Web), { book.now }, { voice.say(it) }, { feel.warn() }, { r -> book.now.tokens[Service.TOMTOM]?.let { traffic.time(r, it) } }, ::finished) { if (it.arrived) feel.arrive() else feel.turn() } }

    /** What the settings say about the shared keys; empty when this build has no relay. */
    val vaultState = MutableStateFlow("")
    private val vault by lazy {
        val relay = Updates.kept(this, "relay", BuildConfig.RELAY)
        val secret = Updates.kept(this, "secret", BuildConfig.SECRET)
        if (relay.isNotEmpty() && secret.length >= 32) Vault(secret, relay) else null
    }
    private var met = 0L; private var metWith: Map<String, Long>? = null; private var meeting: Job? = null

    /** Meets the other phones: when the app opens (at most every ten minutes) and after a key was changed. Never in the background. */
    fun meet(force: Boolean = false) {
        val v = vault ?: return; val now = System.currentTimeMillis()
        if (!book.now.together) { vaultState.value = tr("Выключено, ключи остаются только здесь", "Off, the keys stay on this phone only"); return }
        if (meeting?.isActive == true || (!force && now - met < 600_000 && metWith == book.now.stamps)) return
        meeting = scope.launch {
            try {
                val all = withContext(Dispatchers.IO) { v.meet(Vault.mine(book.now), now) }
                val had = book.now.keys.size + book.now.tokens.size; book.take(all); met = now; metWith = book.now.stamps; val n = book.now.keys.size + book.now.tokens.size
                vaultState.value = (if (n > had) tr("Получено новых ключей: ${n - had}. ", "New keys received: ${n - had}. ") else "") + tr("Обновлено в ", "Updated at ") + hm(java.time.Instant.now())
            } catch (e: java.io.IOException) { vaultState.value = tr("Redmi не отвечает. Проверь, что Tailscale включён на обоих телефонах.", "The Redmi does not answer. Check that Tailscale is on on both phones.") }
        }
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        // The map uses the same lines and the same way around a filtered DNS as the rest of the app
        runCatching { org.maplibre.android.module.http.HttpRequestUtil.setOkHttpClient(Web.client) }
        if (vault != null) { vaultState.value = tr("Обновятся при следующем открытии", "Will be updated at the next opening"); scope.launch { book.prefs.map { it.stamps to it.together }.distinctUntilChanged().drop(1).debounce(1_500).collect { meet(it.first != metWith) } } }
        scope.launch { val old = withContext(Dispatchers.IO) { runCatching { Diary.read(diaryDisk.read()) }.getOrDefault(emptyList()) }; diary.value = diary.value + old }
        scope.launch { finder.here.collect { h -> if (h != null) session.on(h) } }
    }

    companion object { fun of(c: Context) = c.applicationContext as AtlasApp }
}