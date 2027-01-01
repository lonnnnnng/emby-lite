package com.yellowgm.emby.ui.favorites

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesRequestIdentityTest {
    @Test
    fun pageIsAcceptedOnlyForSameAccountRevisionReloadAndOffset() {
        val request = FavoritesRequestIdentity(accountId = "account-a", revision = 3, reloadKey = 4)

        assertTrue(acceptsFavoritesPage(request, request, requestedOffset = 60, currentOffset = 60))
        assertFalse(acceptsFavoritesPage(request, request.copy(accountId = "account-b"), 60, 60))
        assertFalse(acceptsFavoritesPage(request, request.copy(revision = 4), 60, 60))
        assertFalse(acceptsFavoritesPage(request, request.copy(reloadKey = 5), 60, 60))
        assertFalse(acceptsFavoritesPage(request, request, 60, 120))
    }
}
