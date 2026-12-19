package com.yellowgm.emby.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

internal data class GitHubRelease(val tagName: String)

internal class GitHubReleaseChecker(private val client: OkHttpClient) {
    suspend fun latest(): GitHubRelease = withContext(Dispatchers.IO) {
        // long：只在用户主动检查时读取公开 Release，避免应用启动时消耗 GitHub 匿名请求额度。
        val request = Request.Builder()
            .url(LATEST_RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2026-03-10")
            .header("User-Agent", "Emby-Lite-Android")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub API 请求失败（HTTP ${response.code}）")
            val body = response.body?.string()?.takeIf(String::isNotBlank)
                ?: throw IOException("GitHub 返回了空版本信息")
            val tagName = JSONObject(body).optString("tag_name").takeIf(String::isNotBlank)
                ?: throw IOException("GitHub 响应中没有版本号")
            GitHubRelease(tagName)
        }
    }

    companion object {
        private const val LATEST_RELEASE_API = "https://api.github.com/repos/lonnnnnng/emby-lite/releases/latest"
        const val RELEASES_PAGE = "https://github.com/lonnnnnng/emby-lite/releases/latest"
    }
}

internal fun isVersionNewer(remoteVersion: String, installedVersion: String): Boolean {
    // long：数字段比较会忽略 Debug 包的后缀，避免把相同正式版误报成更新。
    val remote = versionComponents(remoteVersion)
    val installed = versionComponents(installedVersion)
    repeat(maxOf(remote.size, installed.size)) { index ->
        val difference = remote.getOrElse(index) { 0 } - installed.getOrElse(index) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}

private fun versionComponents(value: String): List<Int> {
    val numeric = Regex("^[vV]?(\\d+(?:\\.\\d+)*)(?:[-+][A-Za-z0-9.-]+)?$")
        .matchEntire(value.trim())?.groupValues?.get(1)
        ?: throw IllegalArgumentException("无法识别版本号：$value")
    return numeric.split('.').map { component ->
        component.toIntOrNull() ?: throw IllegalArgumentException("无法识别版本号：$value")
    }
}
