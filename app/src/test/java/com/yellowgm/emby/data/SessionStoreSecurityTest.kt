package com.yellowgm.emby.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

class SessionStoreSecurityTest {

    @Test
    fun startupDoesNotSelectSavedAccountWhenActiveIdWasCleared() {
        val account = account("one", "token-one", "password-one")

        assertNull(startupAccount(listOf(account), null))
        assertEquals(account, startupAccount(listOf(account), account.id))
    }

    private lateinit var directory: File
    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: androidx.datastore.core.DataStore<Preferences>
    private lateinit var key: SecretKey
    private lateinit var cipher: AccountCipher

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("emby-store-test").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(directory, "emby_lite_prefs.preferences_pb")
        }
        key = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        cipher = AesGcmAccountCipher(TestKeySource(key))
    }

    @After
    fun tearDown() {
        scope.cancel()
        directory.deleteRecursively()
    }

    @Test
    fun encryptsAndAuthenticatesAccountJson() {
        val secret = "token-do-not-store-as-plain-text"
        val encrypted = cipher.encrypt(secret)

        assertTrue(encrypted.startsWith("v1:"))
        assertFalse(encrypted.contains(secret))
        assertEquals(secret, cipher.decrypt(encrypted))

        val payload = Base64.getDecoder().decode(encrypted.removePrefix("v1:"))
        payload[payload.lastIndex] = (payload.last().toInt() xor 0x01).toByte()
        val corrupted = "v1:${Base64.getEncoder().encodeToString(payload)}"
        assertThrows(AccountCipherException::class.java) { cipher.decrypt(corrupted) }
    }

    @Test
    fun requestLogsNeverIncludeUrlOrAuthorizationHeader() {
        val request = Request.Builder()
            .url("https://emby.example/videos/1/stream?api_key=sentinel-token")
            .header("X-Emby-Token", "sentinel-header-token")
            .get()
            .build()

        val logLine = safeHttpLog(request, 206)

        assertEquals("request=GET status=206", logLine)
        assertFalse(logLine.contains("sentinel-token"))
        assertFalse(logLine.contains("sentinel-header-token"))
        assertFalse(logLine.contains("emby.example"))
    }

    @Test
    fun migratesLegacyPlaintextCredentialsAtomically() = runBlocking {
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("server_input")] = "http://emby.lan:8096"
            prefs[stringPreferencesKey("username")] = "alice"
            prefs[stringPreferencesKey("password")] = "legacy-password"
            prefs[stringPreferencesKey("user_id")] = "user-1"
            prefs[stringPreferencesKey("token")] = "legacy-token"
            prefs[stringPreferencesKey("device_id")] = "device-1"
        }

        val state = SessionStore(dataStore, cipher).read()
        val account = state.accounts.single()
        val persisted = dataStore.data.first()

        assertEquals("alice", account.userName)
        assertEquals("legacy-password", account.password)
        assertEquals("legacy-token", account.token)
        assertEquals(account.id, state.activeId)
        assertNotNull(persisted[stringPreferencesKey("accounts_encrypted_v1")])
        assertNull(persisted[stringPreferencesKey("accounts_json")])
        assertNull(persisted[stringPreferencesKey("password")])
        assertNull(persisted[stringPreferencesKey("token")])
        assertEquals("device-1", persisted[stringPreferencesKey("device_id")])
    }

    @Test
    fun onlyUnauthorizedResponsesTriggerSavedCredentialReauthentication() {
        assertTrue(isExpiredAccountToken(EmbyException(401, "unauthorized", "http://emby.local")))
        assertTrue(isExpiredAccountToken(EmbyException(403, "forbidden", "http://emby.local")))
        assertFalse(isExpiredAccountToken(EmbyException(503, "unavailable", "http://emby.local")))
        assertFalse(isExpiredAccountToken(java.io.IOException("network unavailable")))
    }

    @Test
    fun signingOutClearsActiveIdButKeepsSavedAccounts() = runBlocking {
        val store = SessionStore(dataStore, cipher)
        val account = account("one", "token-one", "password-one")
        store.saveAccounts(listOf(account), account.id)

        store.setActiveId(null)
        val reopened = store.read()

        assertNull(reopened.activeId)
        assertNull(startupAccount(reopened.accounts, reopened.activeId))
        assertEquals(listOf(account), reopened.accounts)
    }

    @Test
    fun savesMultipleAccountsWithoutPersistingTheirSecretsInPlaintext() = runBlocking {
        val accounts = listOf(account("one", "token-one", "password-one"), account("two", "token-two", "password-two"))
        SessionStore(dataStore, cipher).saveAccounts(accounts, accounts.last().id)

        val raw = dataStore.data.first()
        val reopened = SessionStore(dataStore, AesGcmAccountCipher(TestKeySource(key))).read()

        assertEquals(accounts, reopened.accounts)
        assertEquals(accounts.last().id, reopened.activeId)
        assertNull(raw[stringPreferencesKey("accounts_json")])
        val encrypted = raw[stringPreferencesKey("accounts_encrypted_v1")]
        assertNotNull(encrypted)
        assertFalse(encrypted.orEmpty().contains("token-one"))
        assertFalse(encrypted.orEmpty().contains("password-two"))
    }

    @Test
    fun unreadableCiphertextCannotBeReplacedByAnAccountWrite() = runBlocking {
        val store = SessionStore(dataStore, cipher)
        store.saveAccounts(listOf(account("one", "token-one", "password-one")), "one")
        dataStore.edit { prefs -> prefs[stringPreferencesKey("accounts_encrypted_v1")] = "v1:broken" }
        val before = dataStore.data.first()

        assertThrows(AccountCipherException::class.java) { runBlocking { store.read() } }
        assertThrows(AccountCipherException::class.java) { runBlocking { store.saveAccounts(emptyList(), null) } }

        assertEquals(before, dataStore.data.first())
    }

    @Test
    fun missingKeystoreKeyDoesNotReplaceEncryptedAccounts() = runBlocking {
        val store = SessionStore(dataStore, cipher)
        val accounts = listOf(account("one", "token-one", "password-one"))
        store.saveAccounts(accounts, "one")
        val before = dataStore.data.first()
        val unavailableKeyStore = SessionStore(
            dataStore,
            AesGcmAccountCipher(TestKeySource(SecretKeySpec(ByteArray(32) { 7 }, "AES"))),
        )

        assertThrows(AccountCipherException::class.java) { runBlocking { unavailableKeyStore.read() } }
        assertThrows(AccountCipherException::class.java) { runBlocking { unavailableKeyStore.saveAccounts(emptyList(), null) } }

        assertEquals(before, dataStore.data.first())
    }

    @Test
    fun recoveryClearsOnlyAccountRecordsAndKeepsPlaybackPreferences() = runBlocking {
        val store = SessionStore(dataStore, cipher)
        store.saveAccounts(listOf(account("one", "token-one", "password-one")), "one")
        store.savePlaybackPrefs(PlaybackPrefs(lastSpeed = 1.5f))

        store.clearAccountsForRecovery()

        assertTrue(store.read().accounts.isEmpty())
        assertEquals(1.5f, store.playbackPrefs().lastSpeed)
    }

    @Test
    fun settingsKeepLegacyPlaybackValuesAndRememberNewControls() = runBlocking {
        dataStore.edit {
            it[stringPreferencesKey("pref_audio_lang")] = "eng"
            it[stringPreferencesKey("pref_outro_seconds")] = "90"
        }
        val store = SessionStore(dataStore, cipher)
        val old = store.playbackPrefs()
        assertEquals("eng", old.audioLanguage)
        assertEquals(PlayerControlPreferences(), old.controls)
        assertTrue(old.controls.mediaSessionEnabled)
        assertFalse(old.controls.backgroundAudioOnly)
        assertEquals(96, old.controls.backgroundAudioBitrateKbps)
        assertTrue(old.controls.continueOnLockScreen)
        assertEquals(PlayerOptions(), old.options)
        val updated = old.copy(
            orientationMode = PlaybackOrientation.FULL_SENSOR.id,
            subtitleDelayMs = 450,
            skipCredits = true,
            controls = old.controls.copy(rewindSeconds = 20, showStatusTime = false, adjustHoldSpeed = true,
                mediaSessionEnabled = false, backgroundAudioOnly = true, backgroundAudioBitrateKbps = 128),
            options = old.options.copy(autoSkipIntro = true, nextEpisodePreloadMb = 32,
                versionPreference = VersionPreference.HIGHEST,
                bufferSizeMb = 512, bufferDurationSeconds = 180, diskCacheSizeGb = 4,
                clearDiskCacheOnPlaybackEnd = true, videoDecoderPreference = DecoderPreference.HARDWARE,
                audioDecoderPreference = DecoderPreference.SOFTWARE,
                subtitles = SubtitleAppearance(style = SubtitleStyle.OUTLINE, scalePercent = 125)),
        )
        store.savePlaybackPrefs(updated)
        assertEquals(updated, SessionStore(dataStore, cipher).playbackPrefs())
        assertNull(dataStore.data.first()[stringPreferencesKey("pref_outro_seconds")])
    }

    @Test
    fun homeSectionPreferencesPersistPerAccountIncludingTheDefaultLayout() = runBlocking {
        val store = SessionStore(dataStore, cipher)
        val first = EmbyRepository.HomeLayout(showResume = false, showLatest = false)
        store.saveHomeLayout("server-a|user", first)
        store.saveHomeLayout("server-b|user", EmbyRepository.HomeLayout())

        val restored = SessionStore(dataStore, cipher).homeLayouts()
        assertEquals(first, restored["server-a|user"])
        assertEquals(EmbyRepository.HomeLayout(), restored["server-b|user"])
        assertEquals(2, restored.size)
        assertNull(restored["server-c|user"])
    }

    @Test
    fun browsingAndSearchPreferencesStayWithinTheSavedAccount() = runBlocking {
        val store = SessionStore(dataStore, cipher)
        val view = LibraryViewPreference("DateCreated", "Descending", "IsFavorite")
        store.saveLibraryView("server-a|user", "movies", view)
        assertEquals(view, store.libraryView("server-a|user", "movies"))
        assertNull(store.libraryView("server-b|user", "movies"))
        assertNull(store.libraryView("server-a|user", "shows"))

        store.recordSearch("server-a|user", "disabled by default")
        assertEquals(emptyList<String>(), store.searchHistory("server-a|user").first())
        store.saveMediaPreferences(MediaPreferences(searchHistoryEnabled = true))
        store.recordSearch("server-a|user", " Star ")
        store.recordSearch("server-a|user", "star")
        assertEquals(listOf("star"), store.searchHistory("server-a|user").first())
        assertEquals(emptyList<String>(), store.searchHistory("server-b|user").first())
        store.saveMediaPreferences(MediaPreferences(startupPage = StartupPage.AGGREGATE, searchHistoryEnabled = false))
        assertEquals(StartupPage.AGGREGATE, store.mediaPreferences().startupPage)
        store.recordSearch("server-a|user", "new")
        assertEquals(listOf("star"), store.searchHistory("server-a|user").first())
        store.clearSearchHistory("server-a|user")
        assertEquals(emptyList<String>(), store.searchHistory("server-a|user").first())
    }

    @Test
    fun encryptionFailureDuringPlaintextMigrationPreservesOriginalRecord() = runBlocking {
        val legacyJson = Json.encodeToString(
            ListSerializer(StoredAccount.serializer()),
            listOf(account("one", "legacy-token", "legacy-password")),
        )
        dataStore.edit { it[stringPreferencesKey("accounts_json")] = legacyJson }
        val before = dataStore.data.first()
        val brokenCipher = object : AccountCipher {
            override fun encrypt(plaintext: String): String = error("test encryption failure")
            override fun decrypt(ciphertext: String): String = error("not used")
        }

        assertThrows(AccountCipherException::class.java) { runBlocking { SessionStore(dataStore, brokenCipher).read() } }
        assertEquals(before, dataStore.data.first())
        assertNull(dataStore.data.first()[stringPreferencesKey("accounts_encrypted_v1")])
    }

    private fun account(id: String, token: String, password: String) = StoredAccount(
        id = id,
        serverUrl = "http://$id.lan:8096",
        userId = "user-$id",
        userName = "user-$id",
        password = password,
        token = token,
        deviceId = "device-$id",
    )

    private class TestKeySource(private val key: SecretKey) : SecretKeySource {
        override fun encryptionKey(): SecretKey = key
        override fun decryptionKey(): SecretKey = key
    }
}
