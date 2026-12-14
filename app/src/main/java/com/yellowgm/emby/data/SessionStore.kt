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

/** An alternative reachable URL for the same server (LAN, WAN, reverse proxy, ...). */
@Serializable
data class ServerRoute(
    val id: String,
    val name: String,
    val url: String,
)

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
    /** Extra routes for the same server; [serverUrl] stays the primary entry. */
    val routes: List<ServerRoute> = emptyList(),
    val activeRouteId: String? = null,
    /** Emby server version reported by /System/Info/Public. */
    val serverVersion: String? = null,
    /** Emby server id reported by /System/Info/Public. */
    val serverId: String? = null,
) {
    val displayName: String get() = alias.ifBlank { userName }

    /** Base URL currently in use: the selected route, else the primary address. */
    val effectiveUrl: String
        get() = routes.firstOrNull { it.id == activeRouteId }?.url ?: serverUrl

    fun toSession(): Session = Session(
        serverUrl = effectiveUrl,
        userId = userId,
        userName = userName,
        token = token,
        deviceId = deviceId,
        serverName = serverName,
        serverVersion = serverVersion,
        serverId = serverId,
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
    val serverVersion: String? = null,
    val serverId: String? = null,
)

/** Player preferences shared by every account. */
data class PlaybackPrefs(
    /** -1 = follow system brightness, otherwise 0..1 applied to the player window. */
    val brightness: Float = -1f,
    /** 0 = fit, 1 = crop, 2 = stretch. */
    val scaling: Int = 0,
    val longPressSpeed: Float = 2f,
    /** Empty = auto (container default). */
    val audioLanguage: String = "",
    val subtitleLanguage: String = "",
    val skipIntro: Boolean = false,
    val introSeconds: Int = 90,
    val outroSeconds: Int = 90,
    /** 0 = auto (direct when possible), 1 = prefer direct play, 2 = always transcode. */
    val transcodeMode: Int = 0,
    /** Transcode target bitrate cap in Mbps; 0 = unlimited (direct play is never capped). */
    val maxBitrateMbps: Int = 120,
    /** 0 = source resolution, otherwise cap height (1080 / 720). */
    val preferredHeight: Int = 0,
    /** 0 = follow the video's own aspect ratio, 1 = always landscape, 2 = always portrait. */
    val orientationMode: Int = 0,
    /** Last chosen playback speed, restored on the next video. */
    val lastSpeed: Float = 1f,
    /** Reapply [lastSpeed] automatically instead of resetting to 1x. */
    val rememberSpeed: Boolean = true,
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

        val PREF_BRIGHTNESS = stringPreferencesKey("pref_brightness")
        val PREF_SCALING = stringPreferencesKey("pref_scaling")
        val PREF_LONG_PRESS_SPEED = stringPreferencesKey("pref_long_press_speed")
        val PREF_AUDIO_LANG = stringPreferencesKey("pref_audio_lang")
        val PREF_SUB_LANG = stringPreferencesKey("pref_sub_lang")
        val PREF_SKIP_INTRO = booleanPreferencesKey("pref_skip_intro")
        val PREF_INTRO_SECONDS = stringPreferencesKey("pref_intro_seconds")
        val PREF_OUTRO_SECONDS = stringPreferencesKey("pref_outro_seconds")
        val PREF_TRANSCODE_MODE = stringPreferencesKey("pref_transcode_mode")
        val PREF_MAX_BITRATE = stringPreferencesKey("pref_max_bitrate")
        val PREF_PREFERRED_HEIGHT = stringPreferencesKey("pref_preferred_height")
        val PREF_ORIENTATION_MODE = stringPreferencesKey("pref_orientation_mode")
        val PREF_LAST_SPEED = stringPreferencesKey("pref_last_speed")
        val PREF_REMEMBER_SPEED = booleanPreferencesKey("pref_remember_speed")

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

    suspend fun playbackPrefs(): PlaybackPrefs {
        val prefs = flow.first()
        return PlaybackPrefs(
            brightness = prefs[Keys.PREF_BRIGHTNESS]?.toFloatOrNull() ?: -1f,
            scaling = prefs[Keys.PREF_SCALING]?.toIntOrNull() ?: 0,
            longPressSpeed = prefs[Keys.PREF_LONG_PRESS_SPEED]?.toFloatOrNull() ?: 2f,
            audioLanguage = prefs[Keys.PREF_AUDIO_LANG].orEmpty(),
            subtitleLanguage = prefs[Keys.PREF_SUB_LANG].orEmpty(),
            skipIntro = prefs[Keys.PREF_SKIP_INTRO] ?: false,
            introSeconds = prefs[Keys.PREF_INTRO_SECONDS]?.toIntOrNull() ?: 90,
            outroSeconds = prefs[Keys.PREF_OUTRO_SECONDS]?.toIntOrNull() ?: 90,
            transcodeMode = prefs[Keys.PREF_TRANSCODE_MODE]?.toIntOrNull() ?: 0,
            maxBitrateMbps = prefs[Keys.PREF_MAX_BITRATE]?.toIntOrNull() ?: 120,
            preferredHeight = prefs[Keys.PREF_PREFERRED_HEIGHT]?.toIntOrNull() ?: 0,
            orientationMode = prefs[Keys.PREF_ORIENTATION_MODE]?.toIntOrNull() ?: 0,
            lastSpeed = prefs[Keys.PREF_LAST_SPEED]?.toFloatOrNull() ?: 1f,
            rememberSpeed = prefs[Keys.PREF_REMEMBER_SPEED] ?: true,
        )
    }

    suspend fun savePlaybackPrefs(prefs: PlaybackPrefs) {
        context.dataStore.edit { p ->
            p[Keys.PREF_BRIGHTNESS] = prefs.brightness.toString()
            p[Keys.PREF_SCALING] = prefs.scaling.toString()
            p[Keys.PREF_LONG_PRESS_SPEED] = prefs.longPressSpeed.toString()
            p[Keys.PREF_AUDIO_LANG] = prefs.audioLanguage
            p[Keys.PREF_SUB_LANG] = prefs.subtitleLanguage
            p[Keys.PREF_SKIP_INTRO] = prefs.skipIntro
            p[Keys.PREF_INTRO_SECONDS] = prefs.introSeconds.toString()
            p[Keys.PREF_OUTRO_SECONDS] = prefs.outroSeconds.toString()
            p[Keys.PREF_TRANSCODE_MODE] = prefs.transcodeMode.toString()
            p[Keys.PREF_MAX_BITRATE] = prefs.maxBitrateMbps.toString()
            p[Keys.PREF_PREFERRED_HEIGHT] = prefs.preferredHeight.toString()
            p[Keys.PREF_ORIENTATION_MODE] = prefs.orientationMode.toString()
            p[Keys.PREF_LAST_SPEED] = prefs.lastSpeed.toString()
            p[Keys.PREF_REMEMBER_SPEED] = prefs.rememberSpeed
        }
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
