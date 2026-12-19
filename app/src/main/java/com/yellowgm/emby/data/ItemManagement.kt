package com.yellowgm.emby.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl

internal class ItemManagement(private val api: EmbyApi, private val onChanged: (Session) -> Unit) {
    suspend fun isAdministrator(owner: Session): Boolean = api.currentUser(owner).policy?.isAdministrator == true

    suspend fun metadata(owner: Session, id: String): JsonObject =
        Json.parseToJsonElement(api.itemManagement(
            owner, listOf("Users", owner.userId, "Items", id),
            query = mapOf(
                "Fields" to "ChannelMappingInfo,ProviderIds,Path,Overview,DateCreated,Genres,Tags,SortName,OriginalTitle,CustomRating,Settings,LockedFields",
                "ExcludeFields" to "Chapters,MediaSources,MediaStreams,Subviews",
            ),
        )) as JsonObject

    suspend fun updateMetadata(owner: Session, id: String, changed: Map<String, JsonElement>) {
        if (changed.isEmpty()) return
        // long：Emby 更新接口接收完整条目。只覆盖已改字段，同时保留服务端最近的标签、锁定项和外部 ID。
        val latest = metadata(owner, id)
        check(latest.value("Id") == id) { "服务器返回了其他媒体，已停止保存" }
        val payload = (latest + changed).toMutableMap()
        // long：有些服务端只返回旧的 Tags 字段，Emby 写入时使用 TagItems。
        if (payload["TagItems"] == null) (latest["Tags"] as? JsonArray)?.let { tags ->
            payload["TagItems"] = JsonArray(tags.mapNotNull { tag ->
                (tag as? JsonPrimitive)?.contentOrNull?.let { name -> buildJsonObject { put("Name", name) } }
            })
        }
        write(owner, listOf("Items", id), body = JsonObject(payload).toString())
    }

    suspend fun refresh(owner: Session, id: String, replaceMetadata: Boolean, replaceImages: Boolean) {
        write(owner, listOf("Items", id, "Refresh"), query = mapOf(
            "Recursive" to "false",
            "MetadataRefreshMode" to if (replaceMetadata) "FullRefresh" else "Default",
            "ImageRefreshMode" to if (replaceImages) "FullRefresh" else "Default",
            "ReplaceAllMetadata" to replaceMetadata.toString(),
            "ReplaceAllImages" to replaceImages.toString(),
        ))
    }

    suspend fun delete(owner: Session, id: String) {
        // long：确认框打开后权限可能变化，删除前再次读取实际条目的 CanDelete。
        if (api.item(owner, id, fields = "CanDelete").canDelete != true) {
            throw EmbyException(403, "", "")
        }
        write(owner, listOf("Items", "Delete"), query = mapOf("Ids" to id))
    }

    suspend fun images(owner: Session, id: String): List<ManagedImage> =
        objects(api.itemManagement(owner, listOf("Items", id, "Images"))).mapNotNull { image ->
            val type = image.value("ImageType") ?: return@mapNotNull null
            ManagedImage(type, (image["ImageIndex"] as? JsonPrimitive)?.intOrNull ?: 0, image.value("ImageTag"))
        }

    fun imageUrl(owner: Session, id: String, image: ManagedImage): String =
        EmbyApi.normalizeBase(owner.serverUrl).toHttpUrl().newBuilder()
            .addPathSegments("Items")
            .addPathSegment(id).addPathSegment("Images").addPathSegment(image.type)
            .addPathSegment(image.index.toString())
            .addQueryParameter("tag", image.tag)
            .addQueryParameter("maxHeight", "220")
            .addQueryParameter("api_key", owner.token)
            .build().toString()

    suspend fun uploadImage(owner: Session, id: String, type: String, mime: String, base64: String) =
        write(owner, listOf("Items", id, "Images", type), body = base64, contentType = mime)

    suspend fun deleteImage(owner: Session, id: String, image: ManagedImage) {
        check(image in images(owner, id)) { "图片已变化，请刷新后重试" }
        write(owner, listOf("Items", id, "Images", image.type, image.index.toString(), "Delete"))
    }

    suspend fun remoteImages(owner: Session, id: String, type: String): List<RemoteImage> {
        val result = Json.parseToJsonElement(api.itemManagement(owner, listOf("Items", id, "RemoteImages"),
            query = mapOf("Type" to type, "Limit" to "30", "IncludeAllLanguages" to "true"))) as JsonObject
        return (result["Images"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { row ->
            val imageUrl = row.value("Url") ?: return@mapNotNull null
            RemoteImage(imageUrl, row.value("ProviderName"), row.value("Width"), row.value("Height"))
        }
    }

    suspend fun applyImage(owner: Session, id: String, type: String, image: RemoteImage) =
        write(owner, listOf("Items", id, "RemoteImages", "Download"), query = mapOf("Type" to type, "ImageUrl" to image.url))

    suspend fun subtitles(owner: Session, id: String, sourceId: String): List<MediaStream> {
        val item = api.item(owner, id, fields = "MediaSources,MediaStreams")
        val source = item.mediaSources.firstOrNull { it.id == sourceId }
            ?: error("这个播放版本已不可用，请返回重选")
        return source.mediaStreams.filter { it.type.equals("Subtitle", ignoreCase = true) }
    }

    suspend fun findSubtitles(owner: Session, id: String, sourceId: String, language: String): List<RemoteSubtitle> =
        objects(api.itemManagement(owner, listOf("Items", id, "RemoteSearch", "Subtitles", language),
            query = mapOf("MediaSourceId" to sourceId))).mapNotNull { row ->
            row.value("Id")?.let { RemoteSubtitle(it, row.value("Name").orEmpty(), row.value("ProviderName"), row.value("Format")) }
        }

    suspend fun applySubtitle(owner: Session, id: String, sourceId: String, subtitle: RemoteSubtitle) =
        write(owner, listOf("Items", id, "RemoteSearch", "Subtitles", subtitle.id),
            query = mapOf("MediaSourceId" to sourceId))

    suspend fun deleteSubtitle(owner: Session, id: String, sourceId: String, stream: MediaStream) {
        require(stream.isExternal && stream in subtitles(owner, id, sourceId)) { "外挂字幕已变化，请刷新后重试" }
        write(owner, listOf("Videos", id, "Subtitles", stream.index.toString(), "Delete"),
            query = mapOf("MediaSourceId" to sourceId))
    }

    private suspend fun write(
        owner: Session,
        path: List<String>,
        query: Map<String, String?> = emptyMap(),
        body: String? = null,
        contentType: String = "application/json; charset=utf-8",
    ) {
        api.itemManagement(owner, path, "POST", query, body, contentType)
        // long：管理操作可能面向非当前账号，回传目标会话以清理对应服务器的聚合数据。
        onChanged(owner)
    }

    private fun objects(text: String): List<JsonObject> =
        (Json.parseToJsonElement(text) as JsonArray).filterIsInstance<JsonObject>()
}

internal data class ManagedImage(val type: String, val index: Int, val tag: String?)
internal data class RemoteImage(val url: String, val provider: String?, val width: String?, val height: String?)
internal data class RemoteSubtitle(val id: String, val name: String, val provider: String?, val format: String?)

internal fun JsonObject.value(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
