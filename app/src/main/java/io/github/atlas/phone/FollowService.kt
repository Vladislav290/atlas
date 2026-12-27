package io.github.atlas.phone

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.atlas.AtlasApp
import io.github.atlas.core.Act
import io.github.atlas.core.Follow
import io.github.atlas.core.Transit
import io.github.atlas.core.Trip
import io.github.atlas.core.Web
import io.github.atlas.core.tr
import io.github.atlas.ui.Logos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/** Goes along with a trip by train or bus: when to leave, where to change, when to get off, and what is late. */
class FollowService : Service() {
    private val app get() = AtlasApp.of(this)
    private var watch: Job? = null
    private val said = HashSet<String>()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == STOP) app.trip.value = null
        app.island.channels(); app.island.forget()
        val t = app.trip.value
        val up = runCatching { startForeground(ID, app.island.card(card(t, Instant.now()), stop()), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) }.isSuccess
        if (!up || t == null) { stopSelf(); return START_NOT_STICKY }
        said.clear(); watch?.cancel()
        watch = app.scope.launch { follow() }
        return START_NOT_STICKY
    }

    private suspend fun follow() {
        val transit = Transit(Web); var asked = 0L; var shown: Any? = null
        while (true) {
            var t = app.trip.value ?: break; val now = Instant.now()
            // Far ahead every five minutes is enough; close to a train every half a minute
            val s = Follow.stage(t, now); val gap = if (s != null && s.minutes(now) > 45) 300 else if (s != null && s.minutes(now) > 12) 90 else 30
            if (now.epochSecond - asked >= gap) {
                asked = now.epochSecond
                val fresh = try { transit.live(t) } catch (e: CancellationException) { throw e } catch (e: Exception) { t }
                if (app.trip.value !== t) continue
                for ((k, text) in Follow.news(t, fresh)) tell(k, text)
                app.trip.value = fresh; t = fresh
            }
            for ((k, text) in Follow.calls(t, now)) tell(k, text)
            if (now >= t.end) { app.trip.value = null; break }
            val k = card(t, now); val key = listOf(k.big, k.chip, k.text)
            if (key != shown) { shown = key; app.island.show(ID, app.island.card(k, stop())) }
            delay(5_000)
        }
        stopSelf()
    }

    private fun tell(key: String, text: String) { if (said.add(key)) { app.island.news(100 + said.size, text); app.voice.say(text); app.feel.turn() } }

    override fun onDestroy() { watch?.cancel(); super.onDestroy() }
    private fun stop() = PendingIntent.getService(this, 2, Intent(this, FollowService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)

    private fun card(t: Trip?, now: Instant): Card {
        val s = t?.let { Follow.stage(it, now) } ?: return Card("Atlas", "Atlas", "", "", 1f, Art.sign(this, null, "A", TINT), TINT)
        val m = s.minutes(now); val left = if (m >= 60) "${m / 60}:${"%02d".format(m % 60)}" else "$m " + tr("мин", "min")
        val pic = if (s.act == Act.LEAVE && m > 5 || s.leg.walk) Art.sign(this, null, s.leg.line.ifEmpty { "→" }, TINT) else Art.sign(this, Logos.of(s.leg.company), s.leg.line, TINT)
        return Card(s.title, left, s.text, hm(s.until), s.part, pic, TINT, m <= 2)
    }

    companion object {
        private const val ID = 2; private const val STOP = "stop"
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, FollowService::class.java)) } }
        fun stop(c: Context) { AtlasApp.of(c).trip.value = null; c.stopService(Intent(c, FollowService::class.java)) }
    }
}