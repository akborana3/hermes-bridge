@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package ai.hermes.bridge.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.components.AssistantBubble
import ai.hermes.bridge.ui.components.Composer
import ai.hermes.bridge.ui.components.HermesStatus
import ai.hermes.bridge.ui.components.HeroFace
import ai.hermes.bridge.ui.components.StatusChip
import ai.hermes.bridge.ui.sample.SampleData
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesTheme
import ai.hermes.bridge.ui.theme.HermesType

data class HomeUiState(
    val mode: String,            // RELAY | DIRECT
    val connection: String,      // CONNECTED | WAITING | OFFLINE
    val agentState: String,      // IDLE | LISTENING | THINKING | SPEAKING | PROCESSING | ERROR
    val greeting: String,
    val botShape: String,
    val botColor: androidx.compose.ui.graphics.Color,
    val lastThreadTitle: String,
    val lastThreadPreview: String,
    val lastThreadUnread: Int,
)

/** SCREEN_SPECS.md §1 — stateless, every action is a callback the integration owner wires up. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    draft: String,
    onDraftChange: (String) -> Unit,
    onTapFace: () -> Unit,
    onSend: (String) -> Unit,
    onOpenThread: () -> Unit,
    onOpenThreadLongPress: () -> Unit,
    onSetMode: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenChats: () -> Unit,
    onAttach: () -> Unit,
    onCalls: () -> Unit = {},
    onLive: () -> Unit = {},
) {
    Scaffold(containerColor = HermesColor.bg) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(HermesColor.bg, HermesColor.bg2)))
                .padding(padding),
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                TopBar(mode = state.mode, onSetMode = onSetMode, onOpenChats = onOpenChats, onOpenSettings = onOpenSettings)

                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(22.dp))
                Text(state.greeting, style = HermesType.display, color = HermesColor.ink)
                Text(
                    text = when (state.agentState) {
                        "LISTENING" -> "Listening…"
                        "THINKING", "PROCESSING" -> ai.hermes.bridge.RelayProgress.status() ?: ai.hermes.bridge.ActionGate.activity.value
                        "SPEAKING" -> "Speaking…"
                        else -> if (state.mode=="DIRECT") "Tap to talk. Try “Call Deep” or “Open YouTube”."
                            else "Phone shortcuts work here too. Try “Open Telegram” or “Battery”."
                    },
                    style = HermesType.body, color = HermesColor.mute,
                )

                Spacer(Modifier.height(24.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    HeroFace(
                        shape = state.botShape,
                        color = state.botColor,
                        state = state.agentState.lowercase(),
                        size = 166.dp,
                        modifier = Modifier
                            .combinedClickable(onClick = onTapFace)
                            .semantics { contentDescription = "Hermes, tap to talk" },
                    )
                }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    StatusChip(status = statusFor(state), detail = state.mode.lowercase())
                }

                Spacer(Modifier.height(20.dp))
                ChatPreviewCard(
                    title = state.lastThreadTitle,
                    preview = state.lastThreadPreview,
                    unread = state.lastThreadUnread,
                    onOpen = onOpenThread,
                    onLongPress = onOpenThreadLongPress,
                )

                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    androidx.compose.material3.TextButton(onClick=onLive) {
                        Text("Live & tasks",color=HermesColor.lime,style=HermesType.label)
                    }
                    androidx.compose.material3.TextButton(onClick=onCalls) {
                        Text("Phone calls",color=HermesColor.warm,style=HermesType.label)
                    }
                    androidx.compose.material3.TextButton(onClick=onOpenSettings) {
                        Text("Tools",color=HermesColor.mute,style=HermesType.label)
                    }
                }
                }
                Composer(
                    value = draft,
                    onValueChange = onDraftChange,
                    onAttach = onAttach,
                    onMicToggle = onTapFace,
                    onSend = { onSend(draft) },
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun TopBar(mode: String, onSetMode: (String) -> Unit, onOpenChats: () -> Unit, onOpenSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("HERMES  /  9", style = HermesType.monoKicker, color = HermesColor.ink)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .background(HermesColor.chip, MaterialTheme.shapes.extraLarge)
                    .combinedClickable(onClick = { onSetMode(if (mode == "RELAY") "DIRECT" else "RELAY") })
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) { Text(mode, style = HermesType.caption, color = HermesColor.mute) }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onOpenChats, modifier = Modifier.semantics { contentDescription = "Chats" }) {
                Icon(Icons.Filled.Chat, contentDescription = null, tint = HermesColor.mute)
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.semantics { contentDescription = "Settings" }) {
                Icon(Icons.Filled.Settings, contentDescription = null, tint = HermesColor.mute)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatPreviewCard(title: String, preview: String, unread: Int, onOpen: () -> Unit, onLongPress: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(HermesColor.surface, MaterialTheme.shapes.large)
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
            .padding(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = HermesType.bodyMedium, color = HermesColor.ink)
            Text("open chat", style = HermesType.caption, color = HermesColor.accent)
        }
        Spacer(Modifier.height(8.dp))
        AssistantBubble(text = preview, modifier = Modifier.padding(0.dp))
    }
}

private fun statusFor(state: HomeUiState): HermesStatus = when {
    state.connection == "OFFLINE" -> HermesStatus.OFFLINE
    state.connection == "WAITING" -> HermesStatus.WAITING
    state.agentState == "ERROR" -> HermesStatus.ERROR
    state.agentState == "LISTENING" -> HermesStatus.LISTENING
    state.agentState == "THINKING" -> HermesStatus.THINKING
    state.agentState == "SPEAKING" -> HermesStatus.SPEAKING
    state.agentState == "PROCESSING" -> HermesStatus.PROCESSING
    else -> HermesStatus.IDLE
}

@Preview(showBackground = true, backgroundColor = 0xFF06070A)
@Composable
private fun HomeScreenPreview() {
    HermesTheme {
        HomeScreen(
            state = HomeUiState(
                mode = "RELAY", connection = "CONNECTED", agentState = "IDLE", greeting = "Late night",
                botShape = "drop", botColor = HermesColor.accent,
                lastThreadTitle = "Hermes", lastThreadPreview = SampleData.assistantReply, lastThreadUnread = 0,
            ),
            draft = "",
            onDraftChange = {}, onTapFace = {}, onSend = {}, onOpenThread = {}, onOpenThreadLongPress = {},
            onSetMode = {}, onOpenSettings = {}, onOpenChats = {}, onAttach = {},
        )
    }
}
