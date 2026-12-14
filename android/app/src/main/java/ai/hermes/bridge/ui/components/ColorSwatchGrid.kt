package ai.hermes.bridge.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor

/** `Colour 5×3 swatch grid (live preview)` — SCREEN_SPECS.md §4. Fixes the kit's
 * current blank/cut-off COLOUR section (contracts/ui-models.json → 15 swatches). */
@Composable
fun ColorSwatchGrid(
    selected: Color,
    onSelect: (Color) -> Unit,
    swatches: List<Color> = HermesColor.makerPalette,
) {
    // Plain rows, not a LazyVerticalGrid: this grid lives inside a
    // Column(verticalScroll) in BotProfileScreen, and a lazy grid there gets
    // infinite height constraints (IllegalStateException at measure time).
    Column(Modifier.fillMaxWidth()) {
        swatches.chunked(5).forEach { rowSwatches ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowSwatches.forEach { swatch ->
                    val isSelected = swatch == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .padding(4.dp)
                            .clickable { onSelect(swatch) }
                            .background(swatch, CircleShape)
                            .border(
                                width = if (isSelected) 2.dp else 0.dp,
                                color = if (isSelected) HermesColor.ink else Color.Transparent,
                                shape = CircleShape,
                            )
                            .semantics { contentDescription = "Colour swatch" },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) Icon(Icons.Filled.Check, contentDescription = null, tint = HermesColor.bg)
                    }
                }
                repeat(5 - rowSwatches.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
