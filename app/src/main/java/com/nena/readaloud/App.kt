package com.nena.readaloud

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Store.init(this)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                Voices.recordError(this, "应用闪退(Java 异常)", "线程:" + t.name + "\n" + android.util.Log.getStackTraceString(e))
            } catch (x: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
        Voices.recoverFromCrash(this)
        Tracker.start(this)
    }
}
