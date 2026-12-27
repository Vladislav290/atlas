package io.github.atlas.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import io.github.atlas.MainActivity
import io.github.atlas.R
import io.github.atlas.core.tr
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** What the island and the notification show. [chip] is the few letters next to the camera, [big] the main line. */
data class Card(val big: String, val chip: String, val text: String, val sub: String, val part: Float, val picture: Bitmap, val tint: Int, val pop: Boolean = false)

enum class IslandState { NATIVE, BRIDGE, LIVE, PLAIN }

/**
 * A running trip as an island. Three ways, the best available one is taken: Xiaomi's own island when the system lets this
 * app use it; Hyper Bridge, which turns a well-formed navigation notification into one; Android's Live Updates elsewhere.
 */
class Island(private val c: Context) {
    private val desk = c.getSystemService(NotificationManager::class.java)
    /** Asked of the system, not guessed from the model. Changes only with its settings, so once per start is enough. */
    private var native: Boolean? = null
    val bridge get() = runCatching { c.packageManager.getApplicationInfo(BRIDGE, 0).enabled }.getOrDefault(false)

    fun look(): IslandState {
        if (native == null) native = Settings.System.getInt(c.contentResolver, "notification_focus_protocol", 0) >= 3 && runCatching {
            c.contentResolver.call(Uri.parse("content://miui.statusbar.notification.public"), "canShowFocus", null, Bundle().apply { putString("package", c.packageName) })?.getBoolean("canShowFocus", false) == true
        }.getOrDefault(false)
        return when { native == true -> IslandState.NATIVE; bridge -> IslandState.BRIDGE; Build.VERSION.SDK_INT >= 36 && runCatching { desk.canPostPromotedNotifications() }.getOrDefault(false) -> IslandState.LIVE; else -> IslandState.PLAIN }
    }
    fun forget() { native = null }

    fun channels() {
        desk.createNotificationChannel(NotificationChannel(TRIP, tr("Поездка", "Trip"), NotificationManager.IMPORTANCE_LOW))
        desk.createNotificationChannel(NotificationChannel(NEWS, tr("Опоздания и пересадки", "Delays and changes"), NotificationManager.IMPORTANCE_HIGH))
    }

    fun card(k: Card, stop: PendingIntent): Notification {
        val how = look(); val percent = (k.part * 100).toInt().coerceIn(0, 100)
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(c, TRIP).setSmallIcon(R.drawable.ic_stat).setContentTitle(if (how == IslandState.BRIDGE) latin(k.big) else k.big).setContentText(k.text).setSubText(k.sub).setLargeIcon(k.picture)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_NAVIGATION).setVisibility(Notification.VISIBILITY_PUBLIC).setColor(k.tint)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).setProgress(100, percent, false)
            .addAction(Notification.Action.Builder(null, tr("Завершить", "Stop"), stop).build())
        if (Build.VERSION.SDK_INT >= 36 && how != IslandState.BRIDGE) {
            b.setStyle(Notification.ProgressStyle().setStyledByProgress(true).setProgress(percent).setProgressTrackerIcon(Icon.createWithResource(c, R.drawable.ic_stat)))
            b.setShortCriticalText(k.chip)
            b.addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
        }
        if (how == IslandState.NATIVE) {
            b.addExtras(Bundle().apply { putBundle("miui.focus.pics", Bundle().apply { putParcelable(PIC, Icon.createWithBitmap(k.picture)) }) })
            return b.build().apply { extras.putString("miui.focus.param", payload(k)) }
        }
        return b.build()
    }

    /** News of a trip: rings once and goes away by itself. */
    fun news(id: Int, text: String) {
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        runCatching { desk.notify(id, Notification.Builder(c, NEWS).setSmallIcon(R.drawable.ic_stat).setContentTitle(text).setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_TRANSPORT).setTimeoutAfter(600_000).build()) }
    }

    fun show(id: Int, n: Notification) { runCatching { desk.notify(id, n) } }
    fun hide(id: Int) = desk.cancel(id)

    companion object {
        const val TRIP = "trip"; const val NEWS = "news"
        const val BRIDGE = "com.d4viddf.hyperbridge"
        private const val PIC = "miui.focus.pic_way"

        /** Hyper Bridge knows distances only in Latin letters. */
        fun latin(s: String) = s.replace(Regex("^(\\d+(?:[.,]\\d+)?) км"), "$1 km").replace(Regex("^(\\d+(?:[.,]\\d+)?) м(?!\\p{L})"), "$1 m")

        /** Xiaomi's description of an island: picture and words left of the camera, a ring with the rest of the way right of it. */
        fun payload(k: Card): String {
            val color = "#%06X".format(k.tint and 0xFFFFFF); val percent = (k.part * 100).toInt().coerceIn(0, 100)
            fun pic() = JSONObject().put("type", 1).put("pic", PIC)
            fun ring() = JSONObject().put("progress", percent).put("colorReach", color).put("colorUnReach", "#33FFFFFF")
            val island = JSONObject().put("islandProperty", 1).put("islandPriority", 2).put("islandTimeout", 12 * 3600).put("highlightColor", color)
                .put("bigIslandArea", JSONObject().put("imageTextInfoLeft", JSONObject().put("type", 1).put("picInfo", pic()).put("textInfo", JSONObject().put("title", k.chip.take(16)).put("showHighlightColor", true))).put("progressTextInfo", JSONObject().put("progressInfo", ring()).put("textInfo", JSONObject().put("title", k.sub.take(16)))))
                .put("smallIslandArea", JSONObject().put("combinePicInfo", JSONObject().put("picInfo", pic()).put("progressInfo", ring())))
            return JSONObject().put("param_v2", JSONObject().put("protocol", 3).put("business", "navigation").put("updatable", true).put("isShowNotification", true).put("islandFirstFloat", false)
                // The island opens by itself only when something is to be done now
                .put("enableFloat", k.pop).put("timeout", 720).put("ticker", k.big.take(40)).put("tickerPic", PIC).put("aodTitle", k.big.take(40)).put("aodPic", PIC).put("param_island", island)
                .put("baseInfo", JSONObject().put("type", 2).put("title", k.big.take(60)).put("content", k.text.take(120)).put("colorTitle", color)).put("picInfo", pic()).put("progressInfo", JSONObject().put("progress", percent).put("colorProgress", color))).toString()
        }
    }
}

/** Small pictures for places where only bitmaps are allowed. */
object Art {
    /** The manoeuvre as an arrow; [type] is Valhalla's number. */
    fun turn(type: Int, color: Int, px: Int = 144): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val s = px / 100f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = 12 * s; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        fun head(x: Float, y: Float, deg: Float) { val r = Math.toRadians(deg.toDouble()); for (side in listOf(-140.0, 140.0)) { val a = r + Math.toRadians(side); cv.drawLine(x, y, x + (24 * s * sin(a)).toFloat(), y - (24 * s * cos(a)).toFloat(), p) } }
        if (type in 4..6) { cv.drawLine(32 * s, 18 * s, 32 * s, 86 * s, p); p.style = Paint.Style.FILL_AND_STROKE; cv.drawPath(Path().apply { moveTo(32 * s, 20 * s); lineTo(74 * s, 34 * s); lineTo(32 * s, 50 * s); close() }, p); return b }
        val deg = when (type) { 9, 18, 20, 23 -> 45f; 10 -> 90f; 11 -> 135f; 14 -> -135f; 15 -> -90f; 16, 19, 21, 24 -> -45f; else -> 0f }
        when {
            type == 12 || type == 13 -> { val m = if (type == 12) 1 else -1; cv.save(); cv.scale(m.toFloat(), 1f, 50 * s, 0f); cv.drawPath(Path().apply { moveTo(32 * s, 86 * s); lineTo(32 * s, 42 * s); arcTo(RectF(32 * s, 20 * s, 68 * s, 56 * s), 180f, 180f); lineTo(68 * s, 72 * s) }, p); head(68 * s, 72 * s, 180f); cv.restore() }
            type == 26 || type == 27 -> { cv.drawCircle(50 * s, 42 * s, 20 * s, p); cv.drawLine(50 * s, 62 * s, 50 * s, 90 * s, p); cv.drawLine(65 * s, 29 * s, 82 * s, 14 * s, p); head(82 * s, 14 * s, 45f) }
            deg == 0f -> { cv.drawLine(50 * s, 86 * s, 50 * s, 16 * s, p); head(50 * s, 16 * s, 0f) }
            else -> { val r = Math.toRadians(deg.toDouble()); val left = if (deg > 0) 34f else 66f; val top = if (deg == 135f || deg == -135f) 20f else 46f; val x = left * s + (44 * s * sin(r)).toFloat(); val y = top * s - (44 * s * cos(r)).toFloat(); cv.drawPath(Path().apply { moveTo(left * s, 88 * s); lineTo(left * s, top * s); lineTo(x, y) }, p); head(x, y, deg) }
        }
        return b
    }

    /** A company's sign on white, or a letter. */
    fun sign(c: Context, logo: Int?, line: String, tint: Int, px: Int = 144): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); val f = px.toFloat()
        p.color = if (logo != null) -1 else tint; cv.drawRoundRect(0f, 0f, f, f, f * 0.24f, f * 0.24f, p)
        val pic = logo?.let { BitmapFactory.decodeResource(c.resources, it) }
        if (pic != null) { val k = min(f * 0.84f / pic.width, f * 0.62f / pic.height); val w = pic.width * k; val h = pic.height * k; cv.drawBitmap(pic, null, RectF((f - w) / 2, (f - h) / 2, (f + w) / 2, (f + h) / 2), p) }
        else { p.color = -1; p.textAlign = Paint.Align.CENTER; p.isFakeBoldText = true; p.textSize = f * 0.46f; val t = line.take(4); val w = p.measureText(t); if (w > f * 0.84f) p.textSize *= f * 0.84f / w; cv.drawText(t, f / 2, f / 2 - (p.ascent() + p.descent()) / 2, p) }
        return b
    }
}