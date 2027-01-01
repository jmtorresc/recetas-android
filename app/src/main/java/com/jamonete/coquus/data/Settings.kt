package com.jamonete.coquus.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

enum class ThemeMode { System, Light, Dark }

/** [dynamicColor]: los colores del fondo de pantalla en lugar de los de Coquus (Android 12 y posteriores). */
data class Appearance(val mode: ThemeMode = ThemeMode.System, val dynamicColor: Boolean = false)

/** Los ajustes de este dispositivo. La sesión no va aquí, sino en [SecureStore]. */
class Settings(context: Context) {
    private val store = context.applicationContext.dataStore

    val appearance: Flow<Appearance> = store.data.map { saved ->
        Appearance(ThemeMode.entries.find { it.name == saved[MODE] } ?: ThemeMode.System, saved[DYNAMIC_COLOR] ?: false)
    }

    suspend fun setMode(mode: ThemeMode) {
        store.edit { it[MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        store.edit { it[DYNAMIC_COLOR] = enabled }
    }

    /** Si en el modo cocina la pantalla no se apaga sola. */
    val keepScreenOn: Flow<Boolean> = store.data.map { it[KEEP_SCREEN_ON] ?: true }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        store.edit { it[KEEP_SCREEN_ON] = enabled }
    }

    /** Tras cerrar la sesión a propósito, la próxima vez hay que identificarse, quizá con otra cuenta. */
    suspend fun askWho(): Boolean = store.data.first()[ASK_WHO] ?: false

    suspend fun setAskWho(ask: Boolean) {
        store.edit { it[ASK_WHO] = ask }
    }

    /** Con qué versión de la aplicación se guardó la copia local. */
    suspend fun cacheVersion(): String? = store.data.first()[CACHE_VERSION]

    suspend fun setCacheVersion(version: String) {
        store.edit { it[CACHE_VERSION] = version }
    }

    private companion object {
        val MODE = stringPreferencesKey("theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val ASK_WHO = booleanPreferencesKey("ask_who")
        val CACHE_VERSION = stringPreferencesKey("cache_version")
    }
}
