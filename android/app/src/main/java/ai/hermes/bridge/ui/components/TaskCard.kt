package ai.hermes.bridge.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesType

data class ToolStep(val id: String, val tool: String, val label: String, val status: String, val detail: String? = null)

/** `● Task complete · 4 steps · 3.2s`, chips of tool names, expand → timeline — SCREEN_SPECS.md §3 */
@Composable
fun TaskCard(
    steps: List<ToolStep>,
    durationLabel: String,
    status: String, // running | done | error
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val rotation by androidx.compose.animation.core.animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(HermesColor.stepBg, MaterialTheme.shapes.medium)
            .clickable { expanded = !expanded }
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            when (status) {
                "running" -> CircularProgressIndicator(Modifier.size(16.dp), color = HermesColor.running, strokeWidth = 2.dp)
                "error" -> Icon(Icons.Filled.Close, null, tint = HermesColor.error, modifier = Modifier.size(16.dp))
                else -> androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
                    drawCircle(HermesColor.success)
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = when (status) {
                    "running" -> "Running \u00B7 ${steps.size} steps"
                    "error" -> "Task failed \u00B7 ${steps.size} steps"
                    else -> "Task complete \u00B7 ${steps.size} steps \u00B7 $durationLabel"
                },
                style = HermesType.label,
                color = HermesColor.ink,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Filled.ExpandMore, contentDescription = if (expanded) "Collapse steps" else "Expand steps",
                tint = HermesColor.mute,
                modifier = Modifier.size(18.dp).rotate(rotation),
            )
        }
        Spacer(Modifier.size(8.dp))
        LazyRow {
            items(steps, key = { it.id }) { step ->
                Row {
                    ToolChip(step.tool)
                    Spacer(Modifier.width(6.dp))
                }
            }
        }
        AnimatedVisibility(visible = expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(top = 10.dp)) {
                steps.forEach { step -> TimelineRow(step) }
            }
        }
    }
}

@Composable
private fun ToolChip(tool: String) {
    androidx.compose.foundation.layout.Box(
        Modifier
            .background(HermesColor.chip, MaterialTheme.shapes.extraLarge)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(tool, style = HermesType.monoKicker, color = HermesColor.mute)
    }
}

@Composable
private fun TimelineRow(step: ToolStep) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        val dotColor: Color = when (step.status) {
            "done" -> HermesColor.success
            "error" -> HermesColor.error
            "running" -> HermesColor.running
            else -> HermesColor.mute
        }
        androidx.compose.foundation.Canvas(Modifier.size(8.dp).padding(top = 4.dp)) { drawCircle(dotColor) }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(step.label, style = HermesType.body, color = HermesColor.body)
            step.detail?.let { Text(it, style = HermesType.caption, color = HermesColor.dim) }
        }
    }
}
