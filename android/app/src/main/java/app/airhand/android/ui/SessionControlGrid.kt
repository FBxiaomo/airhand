package app.airhand.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal enum class QuickCellTier { CHOICE, TOOL, MODE }

/** Shared metrics for the full-screen phone session menu, not the global settings UI. */
internal object SessionControlMetrics {
    val height = 48.dp
    val gap = 8.dp
    val inset = 16.dp
    val shape = RoundedCornerShape(12.dp)
}

@Composable
internal fun SessionControlCell(
    label: String, modifier: Modifier = Modifier, selected: Boolean = false,
    enabled: Boolean = true, role: Role = Role.Button, icon: ImageVector? = null,
    tier: QuickCellTier = QuickCellTier.CHOICE, detail: String? = null,
    inlineIcon: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val foreground = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        selected -> colors.primary
        else -> colors.onSurface
    }
    val behavior = if (role == Role.Button) Modifier.clickable(enabled = enabled, role = role, onClick = onClick)
        else Modifier.selectable(selected = selected, enabled = enabled, role = role, onClick = onClick)
    val minHeight = when (tier) {
        QuickCellTier.CHOICE -> SessionControlMetrics.height
        QuickCellTier.TOOL -> 56.dp
        QuickCellTier.MODE -> 64.dp
    }
    val shell = modifier.heightIn(min = minHeight).clip(SessionControlMetrics.shape)
        .background(if (selected) colors.primary.copy(alpha = 0.18f) else colors.onSurface.copy(alpha = 0.065f))
        .then(if (selected) Modifier.border(1.dp, colors.primary.copy(alpha = 0.65f), SessionControlMetrics.shape) else Modifier)
        .then(behavior)
    when (tier) {
        QuickCellTier.TOOL -> if (inlineIcon) {
            Row(shell.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = foreground)
                Text(label, style = MaterialTheme.typography.labelLarge, color = foreground)
            }
        } else Column(shell.padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = foreground)
            Text(label, style = MaterialTheme.typography.labelLarge, color = foreground, textAlign = TextAlign.Center)
        }
        QuickCellTier.MODE -> if (LocalDensity.current.fontScale > 1.15f) {
            // Put the icon on the title line so the hint gets the full width.
            Column(shell.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = foreground)
                    Text(label, style = MaterialTheme.typography.labelLarge, color = foreground)
                }
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        } else Row(shell.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = foreground)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = foreground)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        QuickCellTier.CHOICE -> Row(shell.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = foreground)
            Text(label, style = MaterialTheme.typography.labelLarge, color = foreground, textAlign = TextAlign.Center)
        }
    }
}

/** Keep all rows balanced when the last item alone would otherwise wrap. */
internal fun sessionChoiceColumns(count: Int, available: Int): Int {
    val capacity = available.coerceIn(1, count)
    val rows = (count + capacity - 1) / capacity
    return (count + rows - 1) / rows
}

@Composable
internal fun <T> SessionChoiceGrid(
    choices: List<T>, selected: T?, label: @Composable (T) -> String,
    enabled: (T) -> Boolean = { true }, onSelect: (T) -> Unit,
) {
    if (choices.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = SessionControlMetrics.gap
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelLarge
        val labels = choices.map { label(it) }
        val widest = labels.maxOf { measurer.measure(it, style).size.width }
        val cellWidth = maxOf(56.dp, with(LocalDensity.current) { widest.toDp() } + 12.dp)
        val columns = sessionChoiceColumns(choices.size, ((maxWidth + gap) / (cellWidth + gap)).toInt())
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(gap)) {
            choices.indices.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    group.forEach { index ->
                        val value = choices[index]
                        SessionControlCell(labels[index], Modifier.weight(1f).fillMaxHeight(), value == selected,
                            enabled(value), Role.RadioButton) { onSelect(value) }
                    }
                }
            }
        }
    }
}
