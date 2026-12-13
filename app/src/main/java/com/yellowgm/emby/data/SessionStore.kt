package com.yellowgm.emby.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

/** Persisted connection state. [Session] is the resolved, ready-to-use snapshot. */
data class Session(
    val serverUrl: String,
    val userId: String,
    val userName: String,
    val token: String,
    val deviceId: String,
    val serverName: String? = null,
)

data class StoredConnection(
    val serverInput: String = "",
    val username: String = "",
    val password: String = "",
    val userId: String = "",
    val token: String = "",
    val autoTranscode: Boolean = false,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "emby_lite_prefs")

class SessionStore(private val context: Context) {

    private object Keys {
        val SERVER = stringPreferencesKey("server_input")
        val USERNAME = stringPreferencesKey("username")
        val PASSWORD = stringPreferencesKey("password")
        val USER_ID = stringPreferencesKey("user_id")
        val TOKEN = stringPreferencesKey("token")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val AUTO_TRANSCODE = booleanPreferencesKey("auto_transcode")
    }

    private val flow: Flow<Preferences> = context.dataStore.data

    val connection: Flow<StoredConnection> = flow.map { prefs ->
        StoredConnection(
            serverInput = prefs[Keys.SERVER].orEmpty(),
            username = prefs[Keys.USERNAME].orEmpty(),
            password = prefs[Keys.PASSWORD].orEmpty(),
            userId = prefs[Keys.USER_ID].orEmpty(),
            token = prefs[Keys.TOKEN].orEmpty(),
            autoTranscode = prefs[Keys.AUTO_TRANSCODE] ?: false,
        )
    }

    suspend fun current(): StoredConnection = connection.first()

    suspend fun deviceId(): String {
        val existing = flow.first()[Keys.DEVICE_ID]
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString()
        context.dataStore.edit { it[Keys.DEVICE_ID] = generated }
        return generated
    }

    suspend fun saveLogin(
        serverInput: String,
        username: String,
        password: String,
        userId: String,
        token: String,
    ) {
        val deviceId = deviceId()
        context.dataStore.edit { prefs ->
            prefs[Keys.SERVER] = serverInput
            prefs[Keys.USERNAME] = username
            prefs[Keys.PASSWORD] = password
            prefs[Keys.USER_ID] = userId
            prefs[Keys.TOKEN] = token
            prefs[Keys.DEVICE_ID] = deviceId
        }
    }

    suspend fun setAutoTranscode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_TRANSCODE] = enabled }
    }

    suspend fun clearLogin() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.SERVER)
            prefs.remove(Keys.USERNAME)
            prefs.remove(Keys.PASSWORD)
            prefs.remove(Keys.USER_ID)
            prefs.remove(Keys.TOKEN)
        }
    }
}
