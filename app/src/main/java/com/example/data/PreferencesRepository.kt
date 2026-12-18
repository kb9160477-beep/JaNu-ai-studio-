package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "janu_studio_prefs"
)

class PreferencesRepository(private val context: Context) {
    private val languageKey = stringPreferencesKey("app_language")
    private val guestModeKey = booleanPreferencesKey("guest_mode")

    val languageFlow: Flow<AppLanguage> = context.studioDataStore.data.map { prefs ->
        AppLanguage.fromCode(prefs[languageKey])
    }

    val guestModeFlow: Flow<Boolean> = context.studioDataStore.data.map { prefs ->
        prefs[guestModeKey] ?: false
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.studioDataStore.edit { prefs ->
            prefs[languageKey] = language.code
        }
    }

    suspend fun setGuestMode(enabled: Boolean) {
        context.studioDataStore.edit { prefs ->
            prefs[guestModeKey] = enabled
        }
    }
}
