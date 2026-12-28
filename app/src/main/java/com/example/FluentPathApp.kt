package com.example

import android.app.Application
import com.example.core.AppContainer
import com.example.core.NotificationScheduler

/**
 * Application class holding manual AppContainer.
 * No Firebase: AI features use the free Gemini REST API with the learner's
 * own key from Settings, so no google-services.json is needed.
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
