package com.arena.offlinemessenger

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class OfflineMessengerApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val connection = NotificationChannel(
                CHANNEL_CONNECTION,
                getString(R.string.notif_channel_connection),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "وضعیت اتصال پیام‌رسان آفلاین"
            }
            val messages = NotificationChannel(
                CHANNEL_MESSAGES,
                getString(R.string.notif_channel_messages),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "اعلان پیام‌های جدید"
            }
            nm.createNotificationChannel(connection)
            nm.createNotificationChannel(messages)
        }
    }

    companion object {
        const val CHANNEL_CONNECTION = "connection_status"
        const val CHANNEL_MESSAGES = "incoming_messages"
    }
}
