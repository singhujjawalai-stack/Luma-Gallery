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
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.util.decodeScaled
import kotlin.math.roundToInt

/**
 * Home-screen photo widget. Shows the newest photo in the library and how many
 * items are on the device; tapping opens the gallery. The image is decoded and
 * scaled locally, and no image data ever leaves the phone.
 */
class PhotoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        refreshAsync(context)
    }

    companion object {
        /** Called when the gallery changes (and from the provider itself). */
        fun refresh(context: Context) = refreshAsync(context)

        private fun refreshAsync(context: Context) {
            val app = context.applicationContext
            Thread {
                runCatching {
                    // The widget can run in a fresh process, so make sure the
                    // library list is populated before rendering.
                    MediaLib.refresh(app)
                    val manager = AppWidgetManager.getInstance(app)
                    val ids = manager.getAppWidgetIds(
                        ComponentName(app, PhotoWidgetProvider::class.java)
                    )
                    if (ids.isEmpty()) return@Thread
                    val views = buildViews(app)
                    ids.forEach { manager.updateAppWidget(it, views) }
                }
            }.apply { isDaemon = true }.start()
        }

        private fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_photo)
            val items = MediaLib.items
            val item = items.firstOrNull { !it.isVideo } ?: items.firstOrNull()

            if (item != null) {
                val decoded = decodeScaled(context, Uri.parse(item.uri), 480)
                val bitmap = decoded?.let { downscale(it) }
                if (bitmap != null) {
                    views.setImageViewBitmap(R.id.widget_image, bitmap)
                }
            }
            views.setTextViewText(
                R.id.widget_caption,
                if (items.isEmpty()) "Tap to open Luma Gallery"
                else "${items.size} photos & videos · on this phone"
            )

            val open = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                0,
                open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pending)
            return views
        }

        /**
         * RemoteViews travel through a Binder transaction, so keep the bitmap
         * small enough that a large photo can never crash the widget host.
         */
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
}
