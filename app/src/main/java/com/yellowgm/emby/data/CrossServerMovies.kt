package com.yellowgm.emby.data

import java.util.Locale

internal data class CrossServerMovie(
    val item: EmbyItem,
    val verified: Boolean,
    val qualities: List<String>,
)

internal fun movieProviderIds(item: EmbyItem): Map<String, String> = item.providerIds.entries.mapNotNull { (key, value) ->
    val provider = key.lowercase(Locale.ROOT)
    val id = value.trim().lowercase(Locale.ROOT)
    when {
        provider == "tmdb" && id.toLongOrNull()?.let { it > 0 } == true -> provider to id
        provider == "imdb" && id.startsWith("tt") && id.drop(2).toLongOrNull()?.let { it > 0 } == true -> provider to id
        else -> null
    }
}.toMap()

internal fun crossServerMovieMatch(origin: EmbyItem, candidate: EmbyItem): Boolean? {
    if (candidate.type != origin.type || candidate.type !in setOf("Movie", "Series") || candidate.id.isBlank()) return null
    val expected = movieProviderIds(origin)
    val actual = movieProviderIds(candidate)
    val comparable = expected.keys.intersect(actual.keys)
    // long：资料有冲突时排除同名片和翻拍片。标题相同只能提示用户确认，不能证明是同一部。
    if (comparable.any { expected[it] != actual[it] }) return null
    if (comparable.isNotEmpty()) return true
    if (origin.productionYear != null && candidate.productionYear != null &&
        origin.productionYear != candidate.productionYear
    ) return null
    return false.takeIf { origin.name.isNotBlank() && origin.name.trim().equals(candidate.name.trim(), ignoreCase = true) }
}

internal fun StoredAccount.isCrossServerSource(origin: StoredAccount): Boolean {
    if (id == origin.id || hiddenFromAggregate) return false
    val sourceServerId = routeServerId ?: serverId
    val originServerId = origin.routeServerId ?: origin.serverId
    return if (!sourceServerId.isNullOrBlank() && !originServerId.isNullOrBlank()) sourceServerId != originServerId
    else serverUrl != origin.serverUrl
}
