package com.yellowgm.emby.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun HillsTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = if (onBack == null) 16.dp else 4.dp, end = 4.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", Modifier.size(22.dp))
            }
            Spacer(Modifier.width(4.dp))
        }
        Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp,
            lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
        actions()
    }
}

@Composable
internal fun HillsChevron() {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(12.dp)) {
        val middle = Offset(size.width * .66f, center.y)
        for (dy in listOf(-1, 1)) {
            drawLine(tint, Offset(size.width * .34f, center.y + dy * 3.8.dp.toPx()), middle, 1.2.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
internal fun HillsSectionTitle(text: String) {
    Text(text, modifier = Modifier.padding(top = 20.dp, bottom = 10.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
fun HillsGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface), content = content)
}

@Composable
fun HillsDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

@Composable
fun HillsToggleRow(title: String, checked: Boolean, subtitle: String? = null, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (subtitle == null) 56.dp else 68.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange).padding(start = 16.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // long: 整行负责触控和无障碍切换，紧凑轨道只绘制状态，避免重复开关节点。
        val colors = MaterialTheme.colorScheme
        val fraction by animateFloatAsState(if (checked) 1f else 0f, label = "row-switch")
        Canvas(Modifier.size(48.dp)) {
            val left = (size.width - 42.dp.toPx()) / 2
            val top = (size.height - 24.dp.toPx()) / 2
            drawRoundRect(if (checked) colors.primary else colors.surfaceVariant, Offset(left, top), Size(42.dp.toPx(), 24.dp.toPx()), CornerRadius(12.dp.toPx()))
            drawCircle(if (checked) colors.onPrimary else colors.onSurfaceVariant, 9.dp.toPx(), Offset(left + (12 + fraction * 18).dp.toPx(), size.height / 2))
        }
    }
}

@Composable
fun HillsChoiceRow(
    title: String, value: String, options: List<String>, subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null, onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (subtitle == null) 56.dp else 68.dp)
                .clickable(role = Role.Button) { expanded = true }.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 140.dp))
            HillsChevron()
        }
        // long：菜单锚定在行尾当前值下方，切换深浅主题时仍能辨认原来的选择。
        Box(Modifier.align(Alignment.BottomEnd)) {
            DropdownMenu(
                expanded, onDismissRequest = { expanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 0.dp, shadowElevation = 3.dp, shape = RoundedCornerShape(12.dp),
            ) {
                options.forEachIndexed { index, label ->
                    DropdownMenuItem(
                        text = { Text(label) }, trailingIcon = {
                            if (label == value) Icon(Icons.Filled.Check, "已选", Modifier.size(17.dp))
                        },
                        modifier = Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (label == value) MaterialTheme.colorScheme.primaryContainer else Color.Transparent),
                        onClick = { expanded = false; onSelect(index) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun AppearanceGlyph() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(20.dp)) {
        drawCircle(color, radius = 7.6.dp.toPx(), style = Stroke(1.4.dp.toPx()))
        drawArc(color, 90f, 180f, useCenter = true, topLeft = Offset(2.5.dp.toPx(), 2.5.dp.toPx()),
            size = Size(15.dp.toPx(), 15.dp.toPx()))
    }
}
