package com.yellowgm.emby.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

internal const val PLAYER_DOUBLE_TAP_TIMEOUT_MS = 300L

internal class PlayerGestureSafety {
    var playerCoordinates: LayoutCoordinates? = null
    private val controls = mutableMapOf<Any, LayoutCoordinates>()

    @Composable
    fun control(): Modifier {
        val key = remember { Any() }
        DisposableEffect(this, key) {
            onDispose { controls.remove(key) }
        }
        return Modifier.onGloballyPositioned { controls[key] = it }
    }

    fun safeAreas(marginPx: Float): List<Rect> {
        val player = playerCoordinates?.takeIf { it.isAttached } ?: return emptyList()
        // long：控件与背景手势使用同一坐标系，旋转或隐藏工具栏后按当前已布局的控件计算。
        return controls.values.mapNotNull { control ->
            if (control.isAttached) {
                player.localBoundingBoxOf(control).takeUnless { it.isEmpty }?.inflate(marginPx)
            } else {
                null
            }
        }
    }
}

internal data class PlayerBackgroundTap(val position: Offset, val timeMs: Long, val safeAreas: List<Rect>) {
    fun isCloseTo(nextPosition: Offset, nextTimeMs: Long): Boolean =
        nextTimeMs - timeMs < PLAYER_DOUBLE_TAP_TIMEOUT_MS && (nextPosition - position).getDistance() < 120f

    // long：即使工具栏在两次触摸之间自动收起，第二次触摸也应避开首击时可见的按钮。
    fun protects(position: Offset): Boolean = safeAreas.any { position in it }
}
