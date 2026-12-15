package com.yellowgm.emby.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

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
fun HillsChoiceRow(title: String, value: String, options: List<String>, subtitle: String? = null, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (subtitle == null) 56.dp else 68.dp)
                .clickable { expanded = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 140.dp))
            Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, label ->
                DropdownMenuItem(
                    text = { Text(label) }, trailingIcon = { if (label == value) Text("✓") },
                    modifier = Modifier.background(if (label == value) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent),
                    onClick = { expanded = false; onSelect(index) },
                )
            }
        }
    }
}
