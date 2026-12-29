package com.prem.callarchive.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "user_prefs")

data class AutoSyncSettings(
    val enabled: Boolean = true,
    val intervalHours: Long = 12L
)

@Singleton
class UserPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val autoSync: Flow<AutoSyncSettings> = context.dataStore.data.map { prefs ->
        AutoSyncSettings(
            enabled = prefs[KEY_AUTO_SYNC_ENABLED] ?: true,
            intervalHours = prefs[KEY_AUTO_SYNC_HOURS] ?: 12L
        )
    }

    val onboardingDone: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_ONBOARDING_DONE] ?: false
    }

    suspend fun setAutoSync(enabled: Boolean, intervalHours: Long) {
        context.dataStore.edit { prefs ->
            prefs[KEY_AUTO_SYNC_ENABLED] = enabled
            prefs[KEY_AUTO_SYNC_HOURS] = intervalHours
        }
    }

    suspend fun setOnboardingDone() {
        context.dataStore.edit { prefs ->
            prefs[KEY_ONBOARDING_DONE] = true
        }
    }

    companion object {
        private val KEY_AUTO_SYNC_ENABLED = booleanPreferencesKey("auto_sync_enabled")
        private val KEY_AUTO_SYNC_HOURS = longPreferencesKey("auto_sync_hours")
        private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    }
}
