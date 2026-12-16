package ai.hermes.bridge.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.components.ColorSwatchGrid
import ai.hermes.bridge.ui.components.HeroFace
import ai.hermes.bridge.ui.components.ShapeChipRow
import ai.hermes.bridge.ui.theme.HermesColor as H
import ai.hermes.bridge.ui.theme.HermesType as T

data class BotProfileUiState(
    val name:String, val shape:String, val color:Color, val model:String?,
    val provider:String?, val speakReplies:Boolean,
    val relay:Boolean=false, val connected:Boolean=false, val chatOnly:Boolean=false,
    val access:Boolean=false, val defaultModel:String=""
)

@Composable
fun BotProfileScreen(
    state:BotProfileUiState,
    onNameChange:(String)->Unit,
    onShapeChange:(String)->Unit,
    onColorChange:(Color)->Unit,
    onPickModel:()->Unit,
    onToggleVoice:(Boolean)->Unit,
    onSave:()->Unit,
    onTalk:()->Unit,
    onBack:()->Unit,
    onAccess:()->Unit
) {
    var appearance by rememberSaveable { mutableStateOf(false) }
    val card=RoundedCornerShape(22.dp)
    val connected=state.relay && state.connected
    val route=when {
        connected -> "Relay online"
        state.relay -> "Relay offline"
        state.provider!=null -> "Direct AI"
        else -> "On device"
    }
    Scaffold(containerColor=H.bg,topBar={
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=8.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=onBack) { Icon(Icons.Filled.ArrowBack,"Back",tint=H.ink) }
            Text("Bot profile",Modifier.weight(1f),style=T.title,color=H.ink)
            Button(onClick=onSave,enabled=state.name.isNotBlank(),colors=ButtonDefaults.buttonColors(containerColor=H.accent,contentColor=H.bg)) {
                Text("Save")
            }
            Spacer(Modifier.width(8.dp))
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(state.color.copy(alpha=.21f),H.surfaceContainer)),card)
                .border(1.dp,state.color.copy(alpha=.24f),card).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                HeroFace(shape=state.shape,color=state.color,state="idle",size=78.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(state.name.ifBlank { "Your bot" },style=T.title,color=H.ink,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(route,style=T.caption,color=if(state.relay && !connected) H.warm else H.lime)
                }
                IconButton(onClick=onTalk) { Icon(Icons.Filled.Call,"Talk screen",tint=H.ink) }
            }
            Row(Modifier.fillMaxWidth().background(H.surfaceContainer,card).padding(4.dp)) {
                listOf("Assistant","Appearance").forEachIndexed { i,label ->
                    val selected=appearance==(i==1)
                    Box(Modifier.weight(1f).background(if(selected) H.raised else Color.Transparent,card)
                        .clickable { appearance=i==1 }.padding(vertical=13.dp),contentAlignment=Alignment.Center) {
                        Text(label,style=T.bodyMedium,color=if(selected) H.warm else H.mute)
                    }
                }
            }
            if(appearance) {
                OutlinedTextField(value=state.name,onValueChange=onNameChange,label={Text("Bot name")},
                    singleLine=true,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp))
                Text("Shape",style=T.bodyMedium,color=H.ink)
                ShapeChipRow(selected=state.shape,accentColor=state.color,onSelect=onShapeChange)
                Text("Colour",style=T.bodyMedium,color=H.ink)
                ColorSwatchGrid(selected=state.color,onSelect=onColorChange)
            } else {
                Column(Modifier.fillMaxWidth().background(H.surfaceContainer,card)) {
                    ProfileLine(if(state.relay) "Hermes Relay" else state.model.orEmpty().ifBlank { state.defaultModel.ifBlank { "Choose model" } },
                        if(state.relay) "Your paired agent handles conversation. Recognised phone commands run locally."
                        else state.provider ?: "Add a provider in Settings",if(state.relay) "Setup" else "Edit",onPickModel)
                    Box(Modifier.fillMaxWidth().padding(horizontal=16.dp).height(1.dp).background(H.line))
                    ProfileLine("Phone tools",when {
                        state.chatOnly -> "Chat only is enabled in Studio."
                        state.access -> "Accessibility connected. Try “Open Telegram” or “Battery”."
                        else -> "Enable Accessibility to find a chat or write a draft."
                    },"Manage",onAccess)
                }
                Row(Modifier.fillMaxWidth().background(H.surfaceContainer,card).padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end=12.dp)) {
                        Text("Speak replies",style=T.bodyMedium,color=H.ink)
                        Text("Read replies aloud across chats",style=T.caption,color=H.body)
                    }
                    Switch(checked=state.speakReplies,onCheckedChange=onToggleVoice)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ProfileLine(title:String,detail:String,label:String,go:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=go).padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text(title,style=T.bodyMedium,color=H.ink,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(detail,style=T.caption,color=H.body)
        }
        Text(label+" ›",style=T.bodyMedium,color=H.warm)
    }
}
