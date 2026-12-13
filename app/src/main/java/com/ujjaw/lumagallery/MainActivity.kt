package com.ujjaw.lumagallery

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.ui.App
import com.ujjaw.lumagallery.ui.StartRoute
import com.ujjaw.lumagallery.ui.theme.LumaTheme
import com.ujjaw.lumagallery.widget.PhotoWidgetProvider
import com.ujjaw.lumagallery.work.IndexScheduler

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppDb.init(applicationContext)
        // Debug hook: `adb shell am start -n com.ujjaw.lumagallery/.MainActivity
        // --ez regroup_now true` re-runs grouping from stored face vectors.
        if (intent?.getBooleanExtra("regroup_now", false) == true) {
            getSharedPreferences("luma", Context.MODE_PRIVATE)
                .edit().putBoolean("faces_regroup", true).apply()
        }
        // App shortcuts (Favorites, Search, People, Duplicates) ask for a screen.
        StartRoute.request(intent?.getStringExtra("shortcut_route"))
        resetPeopleOnce()
        com.ujjaw.lumagallery.util.syncPersonShortcuts(applicationContext)
        enableEdgeToEdge()
        setContent {
            LumaTheme {
                App()
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Leaving the app while a video is open shrinks the player to a floating
        // window, so playback keeps going while the user does something else.
        if (android.os.Build.VERSION.SDK_INT >= 26 &&
            com.ujjaw.lumagallery.util.PlaybackState.videoVisible &&
            !isInPictureInPictureMode
        ) {
            runCatching {
                enterPictureInPictureMode(
                    android.app.PictureInPictureParams.Builder().build()
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        StartRoute.request(intent.getStringExtra("shortcut_route"))
    }

    override fun onResume() {
        super.onResume()
        // Keep content search and People up to date with newly added media.
        // Workers skip already-indexed items, so this is cheap when nothing is new.
        IndexScheduler.content(this)
        IndexScheduler.faces(this)
        // Refresh the home-screen photo widget with the newest shot.
        PhotoWidgetProvider.refresh(this)
    }

    /**
     * People used to be grouped from image hashes, which carried no identity
     * signal — that is where the hundreds of "Person N" entries came from.
     * Grouping now uses face embeddings, so unnamed groups are discarded once and
     * rebuilt in the background. Groups you actually named are kept as anchors.
     * Photos are never touched.
     */
    private fun resetPeopleOnce() {
        val prefs = getSharedPreferences("luma", Context.MODE_PRIVATE)
        if (prefs.getBoolean("people_v4", false)) return
        // Off the main thread: this used to block the first frame on cold start.
        Thread {
            kotlinx.coroutines.runBlocking {
            try {
                val db = AppDb.db
                // Keep the names the user typed as suggestions for the rebuild,
                // even though the groups themselves are being discarded.
                val names = db.personDao().allOnce()
                    .map { it.name.trim() }
                    .filter { isRealName(it) }
                    .toSet()
                if (names.isNotEmpty()) {
                    prefs.edit().putStringSet("known_names", names).apply()
                }
                db.faceDao().deleteAll()
                db.personDao().deleteAll()
                db.scannedDao().clear()
            } catch (e: Exception) {
                android.util.Log.w("MainActivity", "people reset failed: ${e.message}")
            }
            }
            prefs.edit().putBoolean("people_v4", true).apply()
        }.start()
    }

    private fun isRealName(name: String): Boolean {
        val n = name.trim()
        return n.isNotEmpty() && !Regex("^Person\\s+\\d+$", RegexOption.IGNORE_CASE).matches(n)
    }
}
