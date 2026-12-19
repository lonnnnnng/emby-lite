package com.yellowgm.emby.ui.settings

import com.yellowgm.emby.data.StoredAccount
import java.time.LocalDate
import java.time.ZoneId
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerPresentationTest {
    private val today = LocalDate.of(2026, 12, 15)
    private val zone = ZoneId.of("UTC")
    private val account = StoredAccount(
        id = "home", serverUrl = "https://home.local", userId = "u1", userName = "viewer",
        token = "test-token", deviceId = "test-device",
    )

    @Test
    fun activeCardRequiresMatchingUserAndEffectiveRoute() {
        val active = account.toSession()

        assertTrue(account.isActiveFor(active))
        assertFalse(account.isActiveFor(active.copy(userId = "u2")))
        assertFalse(account.isActiveFor(active.copy(serverUrl = "https://other.local")))
        assertFalse(account.isActiveFor(null))
    }

    @Test
    fun lastUseLabelUsesLocalCalendarDay() {
        val yesterday = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val older = Instant.parse("2024-04-02T12:00:00Z").toEpochMilli()

        assertEquals("尚未使用", lastUseLabel(0, today, zone))
        assertEquals("今天", lastUseLabel(today.atStartOfDay(zone).toInstant().toEpochMilli(), today, zone))
        assertEquals("昨天", lastUseLabel(yesterday, today, zone))
        assertEquals("2024-04-02", lastUseLabel(older, today, zone))
    }

    @Test
    fun defaultEmbyNameUsesServerAddressWhileCustomNameIsPreserved() {
        val defaultNamed = account.copy(serverName = "Emby", serverUrl = "http://192.168.1.2:8096")
        val renamed = defaultNamed.copy(alias = "客厅服务器")

        assertEquals("192.168.1.2:8096", defaultNamed.serverDisplayName())
        assertEquals("客厅服务器", renamed.serverDisplayName())
    }
}
