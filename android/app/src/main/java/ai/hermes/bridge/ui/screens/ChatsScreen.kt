package ai.hermes.bridge.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.components.ConversationRow
import ai.hermes.bridge.ui.components.ThreadRow
import ai.hermes.bridge.ui.sample.SampleData
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesTheme
import ai.hermes.bridge.ui.theme.HermesType

/** SCREEN_SPECS.md §2 — stateless; search/sort/filter state lives upstream. */
@Composable
fun ChatsScreen(
    threads: List<ThreadRow>,
    relayLabel: String,
    onOpenThread: (String) -> Unit,
    onArchive: (String) -> Unit,
    onDelete: (String) -> Unit,
    onNewChat: () -> Unit,
    onSearch: () -> Unit,
    onOverflow: () -> Unit,
) {
    Scaffold(
        containerColor = HermesColor.bg,
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNewChat,
                containerColor = HermesColor.accent,
                contentColor = HermesColor.bg,
                modifier = Modifier.semantics { contentDescription = "New chat" },
            ) { Icon(Icons.Filled.Add, contentDescription = null) }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Chats", style = HermesType.title, color = HermesColor.ink)
                    Text(relayLabel, style = HermesType.caption, color = HermesColor.mute)
                }
                Row {
                    IconButton(onClick = onSearch, modifier = Modifier.semantics { contentDescription = "Search chats" }) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = HermesColor.mute)
                    }
                    IconButton(onClick = onOverflow, modifier = Modifier.semantics { contentDescription = "More options" }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = null, tint = HermesColor.mute)
                    }
                }
            }

            if (threads.isEmpty()) {
                EmptyState()
            } else {
                LazyColumn {
                    items(threads, key = { it.id }) { row ->
                        ConversationRow(
                            row = row,
                            onOpen = { onOpenThread(row.id) },
                            onLongPress = { /* integrator: show rename/delete sheet */ },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No conversations yet", style = HermesType.bodyMedium, color = HermesColor.ink)
            Spacer(Modifier.height(4.dp))
            Text("Tell Hermes what to do.", style = HermesType.caption, color = HermesColor.mute)
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF06070A)
@Composable
private fun ChatsScreenPreview() {
    HermesTheme {
        ChatsScreen(
            threads = SampleData.threads,
            relayLabel = "Hermes \u00B7 relay",
            onOpenThread = {}, onArchive = {}, onDelete = {}, onNewChat = {}, onSearch = {}, onOverflow = {},
        )
    }
}
