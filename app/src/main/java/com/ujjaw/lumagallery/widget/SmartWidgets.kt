package com.ujjaw.lumagallery.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.RemoteViews
import com.ujjaw.lumagallery.MainActivity
import com.ujjaw.lumagallery.R
import com.ujjaw.lumagallery.data.MediaItem
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.util.decodeScaled
import java.util.Calendar
import kotlin.math.roundToInt

/** Shared drawing code for the small home-screen widgets. */
internal object WidgetRender {
    /**
     * @param route where a tap should land inside the app (e.g. "person/12").
     * Without it the widget only opened the Photos tab, so a person widget
     * showed someone's face but could not show that person's photos.
     */
    fun build(context: Context, item: MediaItem?, caption: String, route: String? = null): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_photo)
        if (item != null) {
            decodeScaled(context, Uri.parse(item.uri), 480)?.let { src ->
                views.setImageViewBitmap(R.id.widget_image, downscale(src))
            }
        }
        views.setTextViewText(R.id.widget_caption, caption)
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            action = Intent.ACTION_VIEW
            if (!route.isNullOrBlank()) putExtra("shortcut_route", route)
        }
        val pending = PendingIntent.getActivity(
            context, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, pending)
        return views
    }

    private fun downscale(src: Bitmap, maxSide: Int = 320): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxSide) return src
        val ratio = maxSide.toFloat() / longest
        val out = Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).roundToInt().coerceAtLeast(1),
            (src.height * ratio).roundToInt().coerceAtLeast(1),
            true
        )
        if (out !== src) src.recycle()
        return out
    }
}

/** Shows a photo taken on this day in an earlier year. */
class MemoryWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        Thread {
            runCatching {
                MediaLib.refresh(app)
                val today = Calendar.getInstance()
                val month = today.get(Calendar.MONTH)
                val day = today.get(Calendar.DAY_OF_MONTH)
                val thisYear = today.get(Calendar.YEAR)
                val candidates = MediaLib.items.filter { m ->
                    if (m.isVideo) return@filter false
                    val c = Calendar.getInstance().apply { timeInMillis = m.dateTaken }
                    c.get(Calendar.MONTH) == month && c.get(Calendar.DAY_OF_MONTH) == day &&
                        c.get(Calendar.YEAR) < thisYear
                }
                val pick = candidates.randomOrNull()
                val year = pick?.let {
                    Calendar.getInstance().apply { timeInMillis = it.dateTaken }.get(Calendar.YEAR)
                }
                val caption = if (pick == null) "No memory for today yet" else "On this day · $year"
                val views = WidgetRender.build(app, pick, caption)
                manager.getAppWidgetIds(ComponentName(app, MemoryWidgetProvider::class.java))
                    .forEach { manager.updateAppWidget(it, views) }
            }
        }.apply { isDaemon = true }.start()
    }
}

/**
 * Shows a photo of one person, so their photos stay one tap away.
 *
 * The person is the one picked in Settings ("Widget person"). With no pick it
 * falls back to the named group with the most photos. The widget does not know
 * which face is "you" — it only knows the groups you named.
 */
class PersonWidgetProvider : AppWidgetProvider() {
    companion object {
        /** Redraws every person widget, e.g. after the user picks a person. */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, PersonWidgetProvider::class.java))
            if (ids.isNotEmpty()) PersonWidgetProvider().onUpdate(app, manager, ids)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        Thread {
            runCatching {
                AppDb.init(app)
                MediaLib.refresh(app)
                val named = kotlinx.coroutines.runBlocking {
                    AppDb.db.personDao().allOnce()
                        .filter { com.ujjaw.lumagallery.work.FaceIndexWorker.isNamed(it.name) }
                }
                val picked = named.firstOrNull { it.id == com.ujjaw.lumagallery.data.SettingsStore.widgetPersonId }
                val person = picked ?: named.maxByOrNull { it.count }
                val pick = person?.let { p ->
                    kotlinx.coroutines.runBlocking {
                        AppDb.db.faceDao().forPersonOnce(p.id)
                            .sortedByDescending { it.quality }
                            .firstNotNullOfOrNull { f -> MediaLib.find(f.mediaUri) }
                    }
                }
                val caption = person?.name?.takeIf { it.isNotBlank() }
                    ?: "Name people to see them here"
                val route = if (person != null) "person/${person.id}" else "people"
                val views = WidgetRender.build(app, pick, caption, route)
                manager.getAppWidgetIds(ComponentName(app, PersonWidgetProvider::class.java))
                    .forEach { manager.updateAppWidget(it, views) }
            }
        }.apply { isDaemon = true }.start()
    }
}
