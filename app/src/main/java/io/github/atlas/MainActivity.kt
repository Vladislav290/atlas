package io.github.atlas

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.telephony.TelephonyManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.atlas.core.Prefs
import io.github.atlas.core.Spot
import io.github.atlas.core.Web
import io.github.atlas.core.russian
import io.github.atlas.core.tr
import io.github.atlas.phone.NavService
import io.github.atlas.ui.AtlasScreens
import io.github.atlas.ui.AtlasTheme
import io.github.atlas.ui.Deck
import io.github.atlas.ui.Hands
import io.github.atlas.ui.LocalFeel
import io.github.atlas.ui.Page
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity(), Hands {
    private val app get() = AtlasApp.of(this)
    private lateinit var deck: Deck
    private var heard: ((String) -> Unit)? = null

    private val permit = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        app.finder.settle()
        // Android asks only once or twice; after that the switch is in the settings of the app
        if (Manifest.permission.ACCESS_FINE_LOCATION in got && got.values.none { it } && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }
    private val notify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val ear = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { heard?.invoke(it) }; heard = null }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (saved == null) Updates.start(this)
        enableEdgeToEdge()
        deck = Deck(app.book, Web, app.session, app.feel, this, app.scope)
        if (saved == null) take(intent)
        setContent {
            val p: Prefs by app.book.prefs.collectAsState(); val nav by app.session.nav.collectAsState()
            AtlasTheme(p) {
                CompositionLocalProvider(LocalFeel provides app.feel) {
                    val bar = remember { SnackbarHostState() }
                    LaunchedEffect(p.hz) { pace(p.hz) }
                    LaunchedEffect(nav != null) { if (nav != null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                    LaunchedEffect(deck.trouble) { deck.trouble?.let { t -> deck.trouble = null; app.scope.let { bar.currentSnackbarData?.dismiss() }; bar.showSnackbar(t) } }
                    LaunchedEffect(p.map, p.jams, p.tokens) { deck.google() }
                    LaunchedEffect(Unit) { app.packs.load(); app.packs.trouble.collect { if (it != null) { deck.trouble = tr("Офлайн-карта: ", "Offline map: ") + it; app.packs.trouble.value = null } } }
                    BackHandler(deck.page != Page.HOME) { deck.back() }
                    Box(Modifier.fillMaxSize()) {
                        AtlasScreens(deck)
                        SnackbarHost(bar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)) { Snackbar(it) }
                    }
                }
            }
        }
        if (saved == null && !mayLocate()) askLocation()
    }

    override fun onStart() { super.onStart(); pace(app.book.now.hz); app.finder.want("screen", true); app.meet() }
    override fun onStop() { app.finder.want("screen", false); super.onStop() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); Updates.start(this, i); take(i) }

    /** A link or shared text only shows a place; a trip starts when the button is pressed. */
    private fun take(i: Intent?) {
        if (i?.action == io.github.atlas.phone.Quick.GO) { deck.door(i.getStringExtra("where").orEmpty()); return }
        val t = when (i?.action) { Intent.ACTION_VIEW -> i.dataString; Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT); else -> null } ?: return
        deck.receive(t)
    }

    /** Asks the panel for the mode with the wanted rate at the present resolution. */
    private fun pace(wish: Int) {
        val hz = if (saving()) minOf(wish, 60) else wish
        val now = display?.mode ?: return
        val best = display!!.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.minByOrNull { kotlin.math.abs(it.refreshRate - hz) } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    private fun go(i: Intent): Boolean = runCatching { startActivity(i) }.isSuccess.also { if (!it) deck.trouble = tr("Нет подходящего приложения", "No app can do this") }

    override val here get() = app.finder.here
    override val sky get() = app.finder.sky
    override val speakers get() = app.voice.speakers
    override fun mayLocate() = app.finder.roughly
    override fun askLocation() = permit.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    override fun tripStarted() { if (android.os.Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS); NavService.start(this) }
    override fun say(text: String) = app.voice.say(text, true)
    override fun hush() = app.voice.hush()
    override fun listen(got: (String) -> Unit) {
        heard = got
        runCatching { ear.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (russian) "ru-RU" else Locale.getDefault().toLanguageTag())) }
            .onFailure { deck.trouble = tr("На телефоне нет распознавания речи", "This phone has no speech recognition") }
    }
    override fun open(url: String) { go(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { if ("map_action=pano" in url) panorama()?.let(::setPackage) }) }
    /** We may be the handler of Google Maps links ourselves; a panorama has to go to Google's app or a browser. */
    private fun panorama(): String? = "com.google.android.apps.maps".takeIf { runCatching { packageManager.getApplicationInfo(it, 0).enabled }.getOrDefault(false) }
        ?: packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), 0)?.activityInfo?.packageName?.takeIf { it != "android" }
    override fun share(s: Spot) { go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${s.name}\nhttps://www.openstreetmap.org/?mlat=${s.at.lat}&mlon=${s.at.lon}#map=17/${s.at.lat}/${s.at.lon}"), null)) }
    override fun linkSettings() { go(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:$packageName"))) }
    override val diary get() = app.diary
    override fun clearDiary() = app.clearDiary()
    override val vault get() = app.vaultState
    override fun meet() = app.meet(true)
    override val trip get() = app.trip
    override fun follow(t: io.github.atlas.core.Trip?) {
        if (t == null) { io.github.atlas.phone.FollowService.stop(this); return }
        if (android.os.Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        app.trip.value = t; io.github.atlas.phone.FollowService.start(this)
    }
    override fun island() = when (app.island.look()) {
        io.github.atlas.phone.IslandState.NATIVE -> tr("Работает напрямую через HyperOS", "Works directly through HyperOS")
        io.github.atlas.phone.IslandState.BRIDGE -> tr("Работает через Hyper Bridge: включи в нём Atlas", "Works through Hyper Bridge: enable Atlas there")
        io.github.atlas.phone.IslandState.LIVE -> tr("Живые уведомления Android. Для острова HyperOS поставь Hyper Bridge.", "Android live notifications. Install Hyper Bridge for the HyperOS island.")
        else -> tr("Обычное уведомление. Для острова HyperOS поставь Hyper Bridge.", "Plain notification. Install Hyper Bridge for the HyperOS island.")
    }
    override fun islandSample() {
        if (android.os.Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        val i = app.island; i.channels(); i.forget(); val off = android.app.PendingIntent.getActivity(this, 9, Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)
        app.scope.launch {
            for ((n, m) in listOf(400, 300, 200, 100, 50).withIndex()) {
                val far = io.github.atlas.core.Say.metres(m.toDouble())
                i.show(3, i.card(io.github.atlas.phone.Card("$far · " + tr("Поверните направо", "Turn right"), far, tr("Пример Atlas", "Atlas example"), io.github.atlas.phone.hm(java.time.Instant.now().plusSeconds(600)), 0.2f + n * 0.18f, io.github.atlas.phone.Art.turn(10, io.github.atlas.phone.TINT), io.github.atlas.phone.TINT, m <= 100), off))
                kotlinx.coroutines.delay(4_000)
            }
            i.hide(3)
        }
    }
    override fun liveSettings() { if (android.os.Build.VERSION.SDK_INT < 36 || runCatching { startActivity(Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }.isFailure) go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
    override fun hurryGps() = app.finder.hurry()
    override fun mapSeen(yes: Boolean) = app.finder.seen(yes)
    override fun saving() = getSystemService(android.os.PowerManager::class.java).isPowerSaveMode
    @Suppress("DEPRECATION")
    override fun network(): String {
        val cm = getSystemService(android.net.ConnectivityManager::class.java); val inet = android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
        // For an app that is not allowed there is no active network, although the phone has one
        val n = cm.activeNetwork ?: return if (cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasCapability(inet) == true }) "shut" else "none"
        return if (cm.getNetworkCapabilities(n)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) "ok" else "empty"
    }
    override val packs get() = app.packs.all
    override fun savePack(at: io.github.atlas.core.At, km: Double, name: String) = app.packs.save(at, km, name)
    override fun resumePack(id: Long) = app.packs.resume(id)
    override fun dropPack(id: Long) = app.packs.drop(id)
    private val board get() = getSystemService(android.content.ClipboardManager::class.java)
    override fun clipboard() = board.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
    override fun copy(text: String) = board.setPrimaryClip(android.content.ClipData.newPlainText("Atlas", text))
    override fun clearClipboard() = board.clearPrimaryClip()
    override fun country() = getSystemService(TelephonyManager::class.java)?.networkCountryIso?.ifEmpty { null } ?: Locale.getDefault().country
}