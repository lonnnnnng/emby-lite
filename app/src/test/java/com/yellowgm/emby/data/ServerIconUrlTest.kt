package com.yellowgm.emby.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrl

class ServerIconUrlTest {
    @Test
    fun accountAvatarUsesAuthenticatedEmbyUserImageEndpoint() {
        val account = StoredAccount(
            id = "account", serverUrl = "https://media.example.com/emby", userId = "user/1",
            userName = "Peekpeek", token = "secret-token", avatarTag = "avatar-tag",
        )

        val image = account.iconImageUrl()!!.toHttpUrl()
        assertEquals("/emby/Users/user%2F1/Images/Primary", image.encodedPath)
        assertEquals("secret-token", image.queryParameter("api_key"))
        assertEquals("avatar-tag", image.queryParameter("tag"))
        assertEquals("128", image.queryParameter("maxWidth"))
        assertEquals("128", image.queryParameter("maxHeight"))
    }

    @Test
    fun externalCustomIconIsUsedWithoutSendingServerToken() {
        val account = account().copy(iconUrl = "https://cdn.example.com/peekpeek.png", avatarTag = "avatar-tag")

        val image = account.iconImageUrl()!!.toHttpUrl()
        assertEquals("cdn.example.com", image.host)
        assertNull(image.queryParameter("api_key"))
    }

    @Test
    fun sameServerCustomIconReceivesTokenAndOverridesAccountAvatar() {
        val account = account().copy(
            iconUrl = "https://media.example.com/emby/Users/user/Images/Primary?tag=custom",
            avatarTag = "profile",
        )

        val image = account.iconImageUrl()!!.toHttpUrl()
        assertEquals("custom", image.queryParameter("tag"))
        assertEquals("secret-token", image.queryParameter("api_key"))
    }

    @Test
    fun authAndProfileResponsesDecodeTheUserAvatarTag() {
        val auth = Json.decodeFromString(AuthResult.serializer(), """
            {"AccessToken":"token","User":{"Id":"user","Name":"Peekpeek","PrimaryImageTag":"profile"}}
        """.trimIndent())
        val profile = Json.decodeFromString(UserInfo.serializer(), """
            {"Id":"user","Name":"Peekpeek","PrimaryImageTag":"profile"}
        """.trimIndent())

        assertEquals("profile", auth.user?.primaryImageTag)
        assertEquals("profile", profile.primaryImageTag)
    }

    private fun account() = StoredAccount(
        id = "account", serverUrl = "https://media.example.com/emby", userId = "user",
        userName = "Peekpeek", token = "secret-token",
    )
}
