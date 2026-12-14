package ai.hermes.bridge.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesType
import ai.hermes.bridge.ui.theme.ShapeOutline

data class ThreadRow(
    val id: String,
    val title: String,
    val shape: String,
    val color: Color,
    val preview: String,
    val updated: String,
    val unread: Int,
    val liveState: String, // idle | running | error
    val liveTool: String? = null,
)

/** `Conversation row: 40dp face, title 16 semibold, preview 13.5 mute, relative time 11.5, unread pill` */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun ConversationRow(
    row: ThreadRow,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics { contentDescription = "${row.title}, ${statusText(row)}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShapeFace(shape = row.shape, color = row.color, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(row.title, style = HermesType.bodyMedium, color = HermesColor.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.liveState != "idle") {
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(if (row.liveState == "error") HermesColor.error else HermesColor.running, CircleShape),
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = statusText(row),
                    style = HermesType.caption,
                    color = HermesColor.mute,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(row.updated, style = HermesType.caption, color = HermesColor.dim)
            if (row.unread > 0) {
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .background(HermesColor.accent, MaterialTheme.shapes.extraLarge)
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                ) {
                    Text(row.unread.toString(), style = HermesType.caption, color = HermesColor.bg)
                }
            }
        }
    }
}

private fun statusText(row: ThreadRow): String = when (row.liveState) {
    "running" -> "Running ${row.liveTool ?: "…"}"
    "error" -> "Error"
    else -> row.preview
}

/** Static silhouette face used for list rows / small previews — see HeroFace.kt for the animated hero version. */
@Composable
fun ShapeFace(shape: String, color: Color, size: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .background(color.copy(alpha = 0.16f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(size)) {
            val path = ShapeOutline.path(shape, center.x, center.y, size.toPx() / 100f)
            drawPath(path, color)
            // two dot eyes, Jaunty-style
            val eyeY = center.y - size.toPx() * 0.04f
            val eyeDx = size.toPx() * 0.12f
            val eyeR = size.toPx() * 0.045f
            drawCircle(HermesColor.bg, eyeR, androidx.compose.ui.geometry.Offset(center.x - eyeDx, eyeY))
            drawCircle(HermesColor.bg, eyeR, androidx.compose.ui.geometry.Offset(center.x + eyeDx, eyeY))
        }
    }
}
