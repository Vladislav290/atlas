package io.github.atlas.phone

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import io.github.atlas.MainActivity
import io.github.atlas.R

/** Doors into the app from outside: the widget, the long press on the icon and the tile in the shade. They only open pages. */
object Quick {
    const val GO = "io.github.atlas.GO"
    fun intent(c: Context, where: String): Intent = Intent(c, MainActivity::class.java).setAction(GO).putExtra("where", where).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun door(c: Context, where: String, n: Int): PendingIntent = PendingIntent.getActivity(c, 100 + n, intent(c, where), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val v = RemoteViews(c.packageName, R.layout.widget_quick)
        for ((i, x) in listOf(R.id.w_search to "search", R.id.w_home to "home", R.id.w_work to "work", R.id.w_car to "car", R.id.w_ask to "ask").withIndex()) v.setOnClickPendingIntent(x.first, Quick.door(c, x.second, i))
        m.updateAppWidget(ids, v)
    }
}

/** "Home" in the quick settings. */
class HomeTile : TileService() {
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(Quick.door(this, "home", 9)) else @Suppress("DEPRECATION") startActivityAndCollapse(Quick.intent(this, "home"))
    }
}