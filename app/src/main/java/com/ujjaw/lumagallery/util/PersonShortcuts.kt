package com.ujjaw.lumagallery.util

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.ujjaw.lumagallery.MainActivity
import com.ujjaw.lumagallery.R
import com.ujjaw.lumagallery.data.db.AppDb
import kotlinx.coroutines.runBlocking

/** Long-press shortcuts for the people with the most photos, updated in the background. */
fun syncPersonShortcuts(context: Context) {
    val app = context.applicationContext
    Thread {
        runCatching {
            AppDb.init(app)
            val people = runBlocking { AppDb.db.personDao().allOnce() }
                .filter { it.name.isNotBlank() && !it.name.matches(Regex("(?i)^Person [0-9]+$")) }
                .sortedByDescending { it.count }
                .take(4)
            val shortcuts = people.map { person ->
                ShortcutInfoCompat.Builder(app, "person_" + person.id)
                    .setShortLabel(person.name.take(10))
                    .setLongLabel("Photos of " + person.name)
                    .setIcon(IconCompat.createWithResource(app, R.drawable.ic_shortcut_people))
                    .setIntent(
                        Intent(app, MainActivity::class.java)
                            .setAction(Intent.ACTION_VIEW)
                            .putExtra("shortcut_route", "person/" + person.id)
                    )
                    .build()
            }
            ShortcutManagerCompat.setDynamicShortcuts(app, shortcuts)
        }
    }.apply { isDaemon = true }.start()
}
