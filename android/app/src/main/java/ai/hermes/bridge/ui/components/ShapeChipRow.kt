package ai.hermes.bridge.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesType
import ai.hermes.bridge.ui.theme.ShapeOutline

/**
 * `Shape chip row with silhouette glyph + label` — replaces the old 2-letter
 * abbreviation pills (CI/SQ/DR/HE/DI/BU/SH/FL), which tested unreadable —
 * SCREEN_SPECS.md §4. One real silhouette + the full word, every time.
 */
@Composable
fun ShapeChipRow(
    selected: String,
    accentColor: Color,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(ShapeOutline.NAMES, key = { it }) { shape ->
            val isSelected = shape == selected
            Column(
                modifier = Modifier
                    .clickable { onSelect(shape) }
                    .background(
                        if (isSelected) HermesColor.raised else Color.Transparent,
                        MaterialTheme.shapes.small,
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .semantics { contentDescription = "${shape.replaceFirstChar { c -> c.uppercase() }} shape" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                androidx.compose.foundation.Canvas(Modifier.size(28.dp)) {
                    val path = ShapeOutline.path(shape, center.x, center.y, size.minDimension / 100f)
                    drawPath(path, if (isSelected) accentColor else HermesColor.mute)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    shape.replaceFirstChar { it.uppercase() },
                    style = HermesType.caption,
                    color = if (isSelected) HermesColor.ink else HermesColor.mute,
                )
            }
        }
    }
}
