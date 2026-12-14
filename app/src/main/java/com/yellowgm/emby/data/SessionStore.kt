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
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/** A persisted server + account pair, so several Emby servers/users can be kept around. */
@Serializable
data class StoredAccount(
    val id: String,
    val serverUrl: String,
    val serverName: String? = null,
    val userId: String,
    val userName: String,
    val password: String = "",
    val token: String = "",
    val deviceId: String = "",
    val lastUsedAt: Long = 0,
    /** Optional user-defined label shown instead of the account name. */
    val alias: String = "",
) {
    val displayName: String get() = alias.ifBlank { userName }

    fun toSession(): Session = Session(
        serverUrl = serverUrl,
        userId = userId,
        userName = userName,
        token = token,
        deviceId = deviceId,
        serverName = serverName,
    )

    companion object {
        fun idOf(serverUrl: String, userId: String): String = "$serverUrl|$userId"
    }
}

/** Persisted connection state. [Session] is the resolved, ready-to-use snapshot. */
data class Session(
    val serverUrl: String,
    val userId: String,
    val userName: String,
    val token: String,
    val deviceId: String,
    val serverName: String? = null,
)

data class StoredState(
    val accounts: List<StoredAccount> = emptyList(),
    val activeId: String? = null,
    val autoTranscode: Boolean = false,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "emby_lite_prefs")

class SessionStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val ACCOUNTS = stringPreferencesKey("accounts_json")
        val ACTIVE_ID = stringPreferencesKey("active_account_id")
        val AUTO_TRANSCODE = booleanPreferencesKey("auto_transcode")
        val DEVICE_ID = stringPreferencesKey("device_id")

        // legacy single-account keys (pre 1.2)
        val LEGACY_SERVER = stringPreferencesKey("server_input")
        val LEGACY_USERNAME = stringPreferencesKey("username")
        val LEGACY_PASSWORD = stringPreferencesKey("password")
        val LEGACY_USER_ID = stringPreferencesKey("user_id")
        val LEGACY_TOKEN = stringPreferencesKey("token")
    }

    private val flow: Flow<Preferences> = context.dataStore.data

    suspend fun read(): StoredState {
        migrateLegacyIfNeeded()
        val prefs = flow.first()
        val accounts = prefs[Keys.ACCOUNTS]
            ?.let { runCatching { json.decodeFromString(ListSerializer(StoredAccount.serializer()), it) }.getOrNull() }
            .orEmpty()
        return StoredState(
            accounts = accounts,
            activeId = prefs[Keys.ACTIVE_ID],
            autoTranscode = prefs[Keys.AUTO_TRANSCODE] ?: false,
        )
    }

    suspend fun saveAccounts(accounts: List<StoredAccount>, activeId: String?) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACCOUNTS] = json.encodeToString(ListSerializer(StoredAccount.serializer()), accounts)
            if (activeId == null) prefs.remove(Keys.ACTIVE_ID) else prefs[Keys.ACTIVE_ID] = activeId
        }
    }

    suspend fun setActiveId(activeId: String?) {
        context.dataStore.edit { prefs ->
            if (activeId == null) prefs.remove(Keys.ACTIVE_ID) else prefs[Keys.ACTIVE_ID] = activeId
        }
    }

    suspend fun setAutoTranscode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_TRANSCODE] = enabled }
    }

    /** Stable per-install device id, shared by every account on this device. */
    suspend fun deviceId(): String {
        val existing = flow.first()[Keys.DEVICE_ID]
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString()
        context.dataStore.edit { it[Keys.DEVICE_ID] = generated }
        return generated
    }

    private suspend fun migrateLegacyIfNeeded() {
        val prefs = flow.first()
        if (prefs[Keys.ACCOUNTS] != null) return
        val server = prefs[Keys.LEGACY_SERVER] ?: return
        val userId = prefs[Keys.LEGACY_USER_ID] ?: return
        val token = prefs[Keys.LEGACY_TOKEN] ?: return
        val account = StoredAccount(
            id = StoredAccount.idOf(EmbyApi.normalizeBase(server), userId),
            serverUrl = EmbyApi.normalizeBase(server),
            userId = userId,
            userName = prefs[Keys.LEGACY_USERNAME].orEmpty(),
            password = prefs[Keys.LEGACY_PASSWORD].orEmpty(),
            token = token,
            deviceId = prefs[Keys.DEVICE_ID].orEmpty(),
            lastUsedAt = System.currentTimeMillis(),
        )
        context.dataStore.edit { p ->
            p[Keys.ACCOUNTS] = json.encodeToString(
                ListSerializer(StoredAccount.serializer()),
                listOf(account),
            )
            p[Keys.ACTIVE_ID] = account.id
            p.remove(Keys.LEGACY_SERVER)
            p.remove(Keys.LEGACY_USERNAME)
            p.remove(Keys.LEGACY_PASSWORD)
            p.remove(Keys.LEGACY_USER_ID)
            p.remove(Keys.LEGACY_TOKEN)
        }
    }
}
