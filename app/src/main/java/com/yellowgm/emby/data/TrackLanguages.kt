package com.yellowgm.emby.data

import java.util.Locale

private fun canonicalLanguage(value: String?): String {
    val tag = value.orEmpty().trim().lowercase(Locale.ROOT).replace('_', '-')
    val primary = tag.substringBefore('-')
    return when (primary) {
        "chi", "zho", "cmn", "zh" -> when (tag.substringAfter('-', "").substringBefore('-')) {
            "hans", "cn", "sg" -> "zh-hans"
            "hant", "tw", "hk", "mo" -> "zh-hant"
            else -> "zh"
        }
        "chs" -> "zh-hans"
        "cht" -> "zh-hant"
        "eng" -> "en"
        "jpn" -> "ja"
        "kor" -> "ko"
        "und" -> ""
        else -> primary
    }
}

internal fun languageMatch(preferred: String, actual: String?): Int {
    val wanted = canonicalLanguage(preferred)
    val candidate = canonicalLanguage(actual)
    if (wanted.isBlank() || candidate.isBlank()) return 0
    return when {
        wanted == candidate -> 2
        // long：中文轨常只标 chi/zho。允许通用中文作回退，简繁标签明确时仍遵循用户偏好。
        wanted == "zh" && candidate.startsWith("zh-") -> 1
        candidate == "zh" && wanted.startsWith("zh-") -> 1
        else -> 0
    }
}

internal fun <T> preferredLanguageTrack(tracks: Iterable<T>, preferred: String, language: (T) -> String?): T? =
    tracks.maxByOrNull { languageMatch(preferred, language(it)) }
        ?.takeIf { languageMatch(preferred, language(it)) > 0 }

internal fun defaultSubtitleTrackIndex(
    tracks: Iterable<TrackOption>,
    preferredLanguage: String,
    serverDefaultIndex: Int?,
): Int? {
    val available = tracks.toList()
    // long：字幕菜单和 Emby 协商采用同一顺序，先满足语言偏好，再匹配服务端索引，最后回退轨道默认标记。
    return preferredLanguageTrack(available, preferredLanguage, TrackOption::language)?.index
        ?: serverDefaultIndex?.takeIf { index -> available.any { it.index == index } }
        ?: available.firstOrNull { it.isDefault }?.index
}
