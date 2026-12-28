package com.example

import android.app.Application
import com.example.core.AppContainer
import com.example.core.NotificationScheduler

/**
 * Application class holding manual AppContainer.
 * NOTE: Firebase App Check is intentionally NOT initialized here; it runs inside
 * MainActivity.onCreate() with the launch Intent so debug tokens are preserved.
 */
class FluentPathApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationScheduler.createNotificationChannel(this)
    }
}
