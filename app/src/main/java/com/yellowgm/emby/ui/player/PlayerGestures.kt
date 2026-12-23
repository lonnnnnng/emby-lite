@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.yellowgm.emby.data.PlayerControlPreferences
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** long：播放器背景手势独立于 HUD 组合树，避免控制栏重组改变手势协程的生命周期。 */
internal enum class DragMode { SEEK, VOLUME, BRIGHTNESS }

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.playerGestures(
    gestureSafety: PlayerGestureSafety,
    controls: PlayerControlPreferences,
    player: Player,
    isHolding: () -> Boolean,
    onHoldDrag: (Float) -> Unit,
    onTap: () -> Unit,
    onDoubleTap: (Float) -> Unit,
    onDragStart: (DragMode) -> Unit,
    onDragSeek: (Float) -> Unit,
    onDragVertical: (DragMode, Float) -> Unit,
    onDragEnd: (DragMode, Boolean) -> Unit,
    onPressStart: () -> Unit,
    onPressMove: () -> Unit,
    onPressEnd: () -> Unit,
): Modifier {
    // long：播放进度与弹层状态会持续变化，手势协程读取最新回调且不打断正在进行的拖动。
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragSeek by rememberUpdatedState(onDragSeek)
    val currentOnDragVertical by rememberUpdatedState(onDragVertical)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnPressStart by rememberUpdatedState(onPressStart)
    val currentOnPressMove by rememberUpdatedState(onPressMove)
    val currentOnPressEnd by rememberUpdatedState(onPressEnd)
    val currentControls by rememberUpdatedState(controls)
    val currentIsHolding by rememberUpdatedState(isHolding)
    val currentOnHoldDrag by rememberUpdatedState(onHoldDrag)
    return this.pointerInput(gestureSafety, player) {
        var pendingTap: PlayerBackgroundTap? = null

        awaitEachGesture {
            val previousTap = pendingTap
            pendingTap = null
            // long：首击先等待第二次按下，只有等待超时才切换工具栏，双击过程中不会闪动。
            val down = if (previousTap == null) {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            } else {
                withTimeoutOrNull(PLAYER_DOUBLE_TAP_TIMEOUT_MS) {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                } ?: run {
                    currentOnTap()
                    return@awaitEachGesture
                }
            }
            val downPos = down.position
            val doubleTapCandidate = previousTap?.takeIf { it.isCloseTo(downPos, down.uptimeMillis) }
            // long：给控件外留一段点按余量，手指落在倍速按钮附近时不会触发视频手势。
            val safeAreas = gestureSafety.safeAreas(marginPx = 24.dp.toPx())
            if (safeAreas.any { downPos in it } || doubleTapCandidate?.protects(downPos) == true) {
                return@awaitEachGesture
            }
            // long：ExoPlayer 的 SurfaceView 可能在 Main pass 消费视频触摸，背景手势在 Initial pass 观察并处理非控件区。
            var last = downPos
            var activeMode: DragMode? = null
            var movedBeyondSlop = false
            var completed = false
            var holdDragStart: Float? = null
            currentOnPressStart()

            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break

                    if (change.isConsumed) break
                    if (!change.pressed) {
                        completed = true
                        // long：长按松手只还原倍速，避免把一次长按顺带识别为单击或双击。
                        val shortPress = change.uptimeMillis - down.uptimeMillis < HOLD_SPEED_DELAY_MS
                        if (!movedBeyondSlop && shortPress && safeAreas.none { change.position in it }) {
                            if (doubleTapCandidate != null) {
                                if (!doubleTapCandidate.protects(change.position)) {
                                    currentOnDoubleTap(doubleTapCandidate.position.x / size.width.toFloat())
                                }
                            } else {
                                if (previousTap != null) currentOnTap()
                                pendingTap = PlayerBackgroundTap(downPos, change.uptimeMillis, safeAreas)
                            }
                        }
                        break
                    }

                    val delta = change.position - last
                    last = change.position
                    val accumulated = change.position - downPos
                    if (currentIsHolding()) {
                        // long：倍速已触发时独占拖动，松手只还原速度，绝不改变进度或音量。
                        val start = holdDragStart ?: (change.position.x - delta.x).also { holdDragStart = it }
                        if (currentControls.adjustHoldSpeed) {
                            currentOnHoldDrag((change.position.x - start) / size.width.toFloat())
                        }
                        change.consume()
                        continue
                    }
                    if (accumulated.getDistance() > 8f) currentOnPressMove()

                    if (!movedBeyondSlop && accumulated.getDistance() > viewConfiguration.touchSlop) {
                        movedBeyondSlop = true
                        val mode = when {
                            abs(accumulated.x) > abs(accumulated.y) -> DragMode.SEEK
                            down.position.x > size.width / 2f -> DragMode.VOLUME
                            else -> DragMode.BRIGHTNESS
                        }
                        val enabled = when (mode) {
                            DragMode.SEEK -> currentControls.seekGesture
                            DragMode.VOLUME -> currentControls.volumeGesture
                            DragMode.BRIGHTNESS -> currentControls.brightnessGesture
                        }
                        // long：关掉一种手势后仍识别这是拖动，松手不能当点按切换工具栏。
                        if (enabled) {
                            activeMode = mode
                            currentOnDragStart(mode)
                        }
                    }

                    activeMode?.let { mode ->
                        when (mode) {
                            DragMode.SEEK -> currentOnDragSeek(accumulated.x / size.width.toFloat())
                            DragMode.VOLUME, DragMode.BRIGHTNESS ->
                                currentOnDragVertical(mode, delta.y / size.height.toFloat())
                        }
                        change.consume()
                    }
                }
            } finally {
                // long：系统手势取消后清除预览和长按状态，只有正常松手才提交定位。
                currentOnPressEnd()
                activeMode?.let { currentOnDragEnd(it, completed) }
            }
        }
    }
}
