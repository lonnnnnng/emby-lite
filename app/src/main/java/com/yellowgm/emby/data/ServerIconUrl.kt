package com.yellowgm.emby.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun StoredAccount.iconImageUrl(): String? {
    val server = effectiveUrl.toHttpUrlOrNull()
    val custom = iconUrl?.trim()?.takeIf(String::isNotBlank)?.toHttpUrlOrNull()
    if (custom != null) {
        // long：同源自定义图标可能是受 Emby 保护的图片，补当前账号令牌；外站 URL 不接触服务器凭据。
        val sameOrigin = server != null && custom.scheme == server.scheme && custom.host == server.host && custom.port == server.port
        return if (sameOrigin && token.isNotBlank()) {
            custom.newBuilder().setQueryParameter("api_key", token).build().toString()
        } else custom.toString()
    }

    val tag = avatarTag?.trim()?.takeIf(String::isNotBlank) ?: return null
    if (server == null || token.isBlank()) return null
    // long：Hills 登录后展示 Emby 用户头像。tag 使图片随头像更新失效，api_key 让受保护头像能被图片加载器读取。
    return server.newBuilder()
        .addPathSegment("Users")
        .addPathSegment(userId)
        .addPathSegment("Images")
        .addPathSegment("Primary")
        .addQueryParameter("maxWidth", "128")
        .addQueryParameter("maxHeight", "128")
        .addQueryParameter("quality", "90")
        .addQueryParameter("api_key", token)
        .addQueryParameter("tag", tag)
        .build()
        .toString()
}
