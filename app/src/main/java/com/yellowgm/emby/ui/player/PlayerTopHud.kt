package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.*
import androidx.compose.ui.platform.LocalDensity
import com.yellowgm.emby.data.PlayerControlPreferences

/** long：顶栏和倍速控制独立组合，避免播放器主函数同时持有全部 HUD 图标与状态闭包。 */
@Composable
internal fun BoxScope.PlayerTopHud(
    isPortrait: Boolean,
    controls: PlayerControlPreferences,
    cutoutTop: Dp,
    hudVerticalMargin: Dp,
    hudHorizontal: Modifier,
    gestureSafety: PlayerGestureSafety,
    fillScreen: Boolean,
    onFillScreen: () -> Unit,
    supportsPip: Boolean,
    onEnterPip: () -> Unit,
    morePanel: Boolean,
    onToggleMore: () -> Unit,
    speedTenths: Int,
    canDecreaseSpeed: Boolean,
    canIncreaseSpeed: Boolean,
    onDecreaseSpeed: () -> Unit,
    onSelectSpeed: () -> Unit,
    onIncreaseSpeed: () -> Unit,
    onBack: () -> Unit,
) {
    val statusBarHeight = 22.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.8f)
    if (!isPortrait && (controls.showStatusTime || controls.showStatusSpeed || controls.showStatusBattery)) {
        PlayerStatusBar(
            showTime = controls.showStatusTime,
            showSpeed = controls.showStatusSpeed,
            showBattery = controls.showStatusBattery,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .then(hudHorizontal)
                .padding(top = cutoutTop)
                .height(statusBarHeight),
        )
    }
    Row(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .then(hudHorizontal)
            .padding(top = hudVerticalMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerHudButton(
            "返回",
            surface = PlayerHudColors.buttonSurface,
            modifier = gestureSafety.control(),
            onClick = onBack,
        ) { tint -> Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(18.dp), tint = tint) }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier
                .background(PlayerHudColors.buttonSurface, CircleShape)
                .then(gestureSafety.control()),
        ) {
            PlayerHudButton(
                description = if (fillScreen) "退出全屏填充" else "全屏填充",
                active = fillScreen,
                onClick = onFillScreen,
            ) { tint -> FullscreenGlyph(Modifier.size(width = 20.dp, height = 18.dp), tint, filled = fillScreen) }
            PlayerHudButton(
                description = if (supportsPip) "画中画" else "设备不支持画中画",
                enabled = supportsPip,
                onClick = onEnterPip,
            ) { tint -> PictureInPictureGlyph(Modifier.size(width = 20.dp, height = 17.dp), tint) }
            PlayerHudButton(
                description = "更多播放选项",
                active = morePanel,
                onClick = onToggleMore,
            ) { tint -> Icon(Icons.Filled.MoreVert, null, Modifier.size(20.dp), tint = tint) }
        }
    }

    PlayerSpeedControl(
        speedLabel = formatSpeed(speedTenths),
        canDecrease = canDecreaseSpeed,
        canIncrease = canIncreaseSpeed,
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .then(hudHorizontal)
            .then(gestureSafety.control()),
        onDecrease = onDecreaseSpeed,
        onSelect = onSelectSpeed,
        onIncrease = onIncreaseSpeed,
    )
}
