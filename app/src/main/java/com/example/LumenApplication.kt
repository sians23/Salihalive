package com.example

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Hilt bağımlılık enjeksiyonu konteynerini başlatan ana uygulama sınıfı.
 */
@HiltAndroidApp
class LumenApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        deleteSharedPreferences("lumen_secure_prefs")
    }
}
