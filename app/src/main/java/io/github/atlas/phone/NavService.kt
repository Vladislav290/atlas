package io.github.atlas.phone

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.atlas.AtlasApp
import io.github.atlas.core.Nav
import io.github.atlas.core.Say
import io.github.atlas.core.tr
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm")
fun hm(t: Instant): String = clock.format(t.atZone(ZoneId.systemDefault()))
const val TINT = 0xFF7DA2FF.toInt()

/** Keeps a drive running with the screen off. Exists only between "go" and "stop". */
class NavService : Service() {
    private val app get() = AtlasApp.of(this)
    private var watch: Job? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == STOP) app.session.stop()
        app.island.channels(); app.island.forget()
        val first = app.session.nav.value
        val up = runCatching { startForeground(ID, app.island.card(card(first), stop()), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }.isSuccess
        if (!up || first == null) { stopSelf(); return START_NOT_STICKY }
        if (watch == null) {
            app.finder.want("trip", true)
            watch = app.scope.launch {
                var shown: Any? = null
                app.session.nav.collect { n ->
                    if (n == null) { stopSelf(); return@collect }
                    val k = card(n); val now = listOf(k.big, k.sub, k.pop)
                    if (now != shown) { shown = now; app.island.show(ID, app.island.card(k, stop())) }
                    if (n.arrived) app.finder.want("trip", false)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { watch?.cancel(); app.finder.want("trip", false); app.voice.hush(); super.onDestroy() }

    private fun stop() = PendingIntent.getService(this, 1, Intent(this, NavService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)

    private fun card(n: Nav?): Card {
        if (n == null) return Card("Atlas", "Atlas", "", "", 0f, Art.turn(8, TINT), TINT)
        if (n.arrived) return Card(tr("Вы на месте", "You have arrived"), tr("На месте", "Arrived"), app.session.to?.name.orEmpty(), hm(Instant.now()), 1f, Art.turn(4, TINT), TINT, true)
        val all = app.session.route.value?.metres ?: n.left; val part = (1 - n.left / all.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
        return Card("${Say.metres(n.toNext)} · ${n.next.text}", Say.metres(n.toNext), "${Say.time(n.seconds)} · ${Say.metres(n.left)}", hm(Instant.now().plusSeconds(n.seconds.toLong())), part, Art.turn(n.next.type, TINT), TINT, n.toNext < 120)
    }

    companion object {
        private const val ID = 1; private const val STOP = "stop"
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, NavService::class.java)) } }
    }
}