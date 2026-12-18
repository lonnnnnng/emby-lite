package com.yellowgm.emby.data

import kotlinx.serialization.Serializable

@Serializable
internal data class HomeLibraryLayout(
    val order: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
) {
    // long：按库 ID 恢复顺序，避免重命名丢失设置。新增库接在已排序的库后，下架库不参与展示。
    fun arrange(libraries: List<EmbyItem>): List<EmbyItem> {
        val byId = libraries.associateBy(EmbyItem::id)
        return (order.asSequence() + byId.keys.asSequence()).distinct().mapNotNull(byId::get).toList()
    }
}
