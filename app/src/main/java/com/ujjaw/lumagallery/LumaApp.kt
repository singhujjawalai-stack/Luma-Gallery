package com.ujjaw.lumagallery

import android.app.Application
import com.ujjaw.lumagallery.data.SettingsStore
import com.ujjaw.lumagallery.data.db.AppDb
import com.ujjaw.lumagallery.util.CrashLog

class LumaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppDb.init(this)
        SettingsStore.init(this)
        CrashLog.install(this)
    }
}
