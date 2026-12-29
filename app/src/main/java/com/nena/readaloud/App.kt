package com.nena.readaloud

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Store.init(this)
        Voices.recoverFromCrash(this)
        Tracker.start(this)
    }
}
