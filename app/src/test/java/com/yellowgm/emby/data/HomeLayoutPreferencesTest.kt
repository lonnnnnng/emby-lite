package com.yellowgm.emby.data

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutPreferencesTest {
    private val session = Session("http://example.test:8096", "user", "测试", "test-token", "device")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val persisted = mutableMapOf<String, EmbyRepository.HomeLayout>()
    private val uploaded = mutableListOf<Pair<Session, DisplayPreferences>>()
    private var reads = 0
    private var remote: suspend (Session) -> DisplayPreferences? = { DisplayPreferences() }
    private var upload: suspend (Session, DisplayPreferences) -> Unit = { session, preferences ->
        uploaded += session to preferences
    }
    private val preferences = HomeLayoutPreferences(
        scope,
        writeLocal = { accountId, layout -> persisted[accountId] = layout },
        readRemote = { reads++; remote(it) },
        writeRemote = { session, value -> upload(session, value) },
    )

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun localPreferencesAreImmediatelyAvailableWithoutNetworkOrLoading() = runBlocking {
        val saved = EmbyRepository.HomeLayout(showResume = false, showLatest = false)
        preferences.restore(mapOf("first" to saved))

        assertEquals(saved, preferences.state("first").value)
        assertEquals(saved, preferences.load("first", session))
        assertEquals(saved, preferences.load("first", session))
        assertEquals(0, reads)
    }

    @Test
    fun oldServerPreferencesAreImportedOnlyOnce() = runBlocking {
        remote = { DisplayPreferences(customPrefs = mapOf("homeSections" to "resume=0|nextup=1|libraries=0")) }
        val imported = preferences.load("first", session)

        assertFalse(imported.showResume)
        assertFalse(imported.showLibraries)
        assertTrue(imported.showLatest)
        assertEquals(imported, persisted["first"])
        assertEquals(imported, preferences.state("first").value)
        assertEquals(imported, preferences.load("first", session))
        assertEquals(1, reads)
    }

    @Test
    fun missingServerRecordIsCreatedWhenTheUserChangesAnOption() = runBlocking {
        remote = { null }
        preferences.update("first", session) { it.copy(showLibraries = false) }.join()

        assertEquals(1, uploaded.size)
        assertFalse(EmbyRepository.HomeLayout.decode(uploaded.single().second.customPrefs["homeSections"]).showLibraries)
    }

    @Test
    fun anUnreachableServerKeepsFixedDefaultsAndAllowsMigrationToRetry() = runBlocking {
        remote = { null }
        assertEquals(EmbyRepository.HomeLayout(), preferences.load("first", session))
        assertEquals(EmbyRepository.HomeLayout(), preferences.state("first").value)
        assertTrue(persisted.isEmpty())

        remote = { DisplayPreferences(customPrefs = mapOf("homeSections" to "latest=0")) }
        assertFalse(preferences.load("first", session).showLatest)
        assertEquals(2, reads)
    }

    @Test
    fun updatesPersistLocallyAndPreserveUnrelatedServerPreferences() = runBlocking {
        remote = { DisplayPreferences(id = "existing-id", sortBy = "DateCreated", customPrefs = mapOf("other" to "keep")) }
        preferences.update("first", session) { it.copy(showNextUp = false) }.join()

        assertFalse(preferences.state("first").value.showNextUp)
        assertEquals(preferences.state("first").value, persisted["first"])
        val (target, saved) = uploaded.single()
        assertEquals(session, target)
        assertEquals("existing-id", saved.id)
        assertEquals("DateCreated", saved.sortBy)
        assertEquals("keep", saved.customPrefs["other"])
        assertEquals(preferences.state("first").value.encode(), saved.customPrefs["homeSections"])
    }

    @Test
    fun slowInitialMigrationCannotReplaceANewLocalChoice() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val response = CompletableDeferred<DisplayPreferences?>()
        remote = {
            if (reads == 1) {
                entered.complete(Unit)
                response.await()
            } else DisplayPreferences()
        }
        val loading = async(start = CoroutineStart.UNDISPATCHED) { preferences.load("first", session) }
        withTimeout(2_000) { entered.await() }
        val saving = preferences.update("first", session) { it.copy(showResume = false) }
        assertFalse(preferences.state("first").value.showResume)
        assertFalse(persisted.getValue("first").showResume)

        response.complete(DisplayPreferences(customPrefs = mapOf("homeSections" to "resume=1|latest=0")))
        assertFalse(loading.await().showResume)
        saving.join()
        assertFalse(persisted.getValue("first").showResume)
        assertTrue(persisted.getValue("first").showLatest)
    }

    @Test
    fun rapidUpdatesKeepBothChangesAndUploadInOrder() = runBlocking {
        val firstUpload = CompletableDeferred<Unit>()
        val finishFirst = CompletableDeferred<Unit>()
        upload = { target, value ->
            if (uploaded.isEmpty()) {
                uploaded += target to value
                firstUpload.complete(Unit)
                finishFirst.await()
            } else uploaded += target to value
        }
        val first = preferences.update("first", session) { it.copy(showResume = false) }
        withTimeout(2_000) { firstUpload.await() }
        val second = preferences.update("first", session) { it.copy(showLatest = false) }

        assertFalse(persisted.getValue("first").showResume)
        assertFalse(persisted.getValue("first").showLatest)
        finishFirst.complete(Unit)
        first.join()
        second.join()
        val final = EmbyRepository.HomeLayout.decode(uploaded.last().second.customPrefs["homeSections"])
        assertFalse(final.showResume)
        assertFalse(final.showLatest)
        assertEquals(persisted["first"], final)
    }

    @Test
    fun anOfflineEditSurvivesProcessRestartWithoutBeingReplacedByOldServerValues() = runBlocking {
        upload = { _, _ -> throw IOException("offline") }
        preferences.update("first", session) { it.copy(showLibraries = false) }.join()
        val restored = HomeLayoutPreferences(scope, { _, _ -> }, { error("should use local settings") }, { _, _ -> })
        restored.restore(persisted.toMap())

        assertFalse(restored.state("first").value.showLibraries)
        assertFalse(restored.load("first", session).showLibraries)
    }

    @Test
    fun accountsAndRoutesKeepTheirOwnSavedValues() = runBlocking {
        preferences.restore(mapOf("first" to EmbyRepository.HomeLayout(showResume = false)))
        val otherSession = session.copy(userId = "other", token = "other-token")
        preferences.update("second", otherSession) { it.copy(showLatest = false) }.join()

        assertFalse(preferences.state("first").value.showResume)
        assertTrue(preferences.state("first").value.showLatest)
        assertTrue(preferences.state("second").value.showResume)
        assertFalse(preferences.state("second").value.showLatest)
        assertEquals(otherSession, uploaded.single().first)
        assertFalse(preferences.load("first", session.copy(serverUrl = "https://example.test")).showResume)
        assertEquals(EmbyRepository.HomeLayout(), preferences.state(null).value)
    }
}
