package com.arena.offlinemessenger.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val RELAY_ENABLED = booleanPreferencesKey("relay_enabled")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val AUTO_ACCEPT_TRUSTED = booleanPreferencesKey("auto_accept_trusted")
    }

    val displayNameFlow: Flow<String?> = context.settingsDataStore.data.map { it[Keys.DISPLAY_NAME] }
    val relayEnabledFlow: Flow<Boolean> = context.settingsDataStore.data.map { it[Keys.RELAY_ENABLED] ?: true }
    val notificationsEnabledFlow: Flow<Boolean> = context.settingsDataStore.data.map { it[Keys.NOTIFICATIONS_ENABLED] ?: true }
    val autoAcceptTrustedFlow: Flow<Boolean> = context.settingsDataStore.data.map { it[Keys.AUTO_ACCEPT_TRUSTED] ?: true }

    suspend fun setDisplayName(name: String) {
        context.settingsDataStore.edit { it[Keys.DISPLAY_NAME] = name }
    }

    suspend fun setRelayEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.RELAY_ENABLED] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setAutoAcceptTrusted(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_ACCEPT_TRUSTED] = enabled }
    }
}
