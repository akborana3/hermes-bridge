@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package ai.hermes.bridge.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.hermes.bridge.ui.components.*
import ai.hermes.bridge.ui.theme.HermesColor as H
import ai.hermes.bridge.ui.theme.HermesType as T

data class HomeUiState(
    val mode:String,val connection:String,val agentState:String,val greeting:String,
    val botShape:String,val botColor:Color,val lastThreadTitle:String,
    val lastThreadPreview:String,val lastThreadUnread:Int
)

@Composable
fun HomeScreen(
    state:HomeUiState, draft:String, onDraftChange:(String)->Unit,
    onTapFace:()->Unit,onSend:(String)->Unit,
    onOpenThread:()->Unit,onOpenThreadLongPress:()->Unit,
    onSetMode:(String)->Unit,onOpenSettings:()->Unit,onOpenChats:()->Unit,
    onAttach:()->Unit,onCalls:()->Unit,onLive:()->Unit,onStudio:()->Unit,foreground:Boolean
) {
    val ime=WindowInsets.isImeVisible
    val ready=state.connection=="CONNECTED"
    val listening=state.agentState=="LISTENING"
    val status=when(state.agentState) {
        "LISTENING" -> "Listening…  Tap to finish"
        "SPEAKING" -> "Speaking…"
        "PROCESSING" -> ai.hermes.bridge.RelayProgress.status() ?: ai.hermes.bridge.ActionGate.activity.value
            .let { if(it=="Ready") "Working…" else it }
        else -> if(!ready && state.mode=="RELAY") "Relay offline · Local tools available"
                else if(H.still || !android.animation.ValueAnimator.areAnimatorsEnabled()) "Tap the jelly to talk"
                else "Tap to talk or drag to play"
    }
    BoxWithConstraints(Modifier.fillMaxSize()
        .background(Brush.verticalGradient(listOf(H.bg,H.bg2,H.bg))).safeDrawingPadding(),
        contentAlignment=Alignment.TopCenter) {
        val compact=maxHeight<655.dp
        val scroll=maxHeight<525.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale>1.35f
        val space=if(compact) 8.dp else 14.dp
        val side=if(maxWidth<360.dp) 12.dp else 18.dp
        Column(Modifier.widthIn(max=540.dp).fillMaxSize().padding(horizontal=side)) {
            Column(Modifier.weight(1f).then(if(scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(top=if(compact) 3.dp else 10.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Row(Modifier.heightIn(min=48.dp).clip(CircleShape)
                        .clickable(role=Role.Button,onClickLabel="Switch assistant mode") {
                            onSetMode(if(state.mode=="DIRECT") "RELAY" else "DIRECT")
                        },verticalAlignment=Alignment.CenterVertically) {
                        Row(Modifier.background(H.surfaceContainer,CircleShape).border(1.dp,H.line,CircleShape)
                            .padding(start=13.dp,end=9.dp,top=8.dp,bottom=8.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(8.dp).background(if(ready) H.presence else H.needs,CircleShape))
                            Text(state.mode,style=T.caption.copy(fontWeight=FontWeight.Bold,letterSpacing=.7.sp),color=H.ink)
                            Icon(Icons.Rounded.ExpandMore,null,Modifier.size(17.dp),tint=H.mute)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    val ctx=LocalContext.current
                    IconButton(onClick={H.select(ctx,dark=!H.night)}) {
                        Icon(if(H.night) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            if(H.night) "Light theme" else "Dark theme",tint=H.body)
                    }
                    IconButton(onClick=onOpenSettings) {
                        Icon(Icons.Rounded.Settings,"Settings",tint=H.body)
                    }
                }
                Spacer(Modifier.height(if(compact) 6.dp else 20.dp))
                Text(state.greeting,style=T.display.copy(fontWeight=FontWeight.ExtraBold,
                    fontSize=if(compact) 28.sp else 33.sp,letterSpacing=(-1.25).sp,lineHeight=40.sp),
                    color=H.ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(status,style=T.label,color=if(listening) H.accent else H.mute,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                JellyScene(mode=state.agentState,shape=state.botShape,available=foreground && !ime,
                    onTalk=onTapFace,onChat=onOpenChats,onCalls=onCalls,onLive=onLive,onStudio=onStudio,
                    modifier=Modifier.fillMaxWidth().then(if(scroll) Modifier.height(270.dp)
                        else Modifier.weight(1f)))
                JellyPicker()
                Spacer(Modifier.height(space))
                ResumeCard(state,onOpenThread,onOpenThreadLongPress)
                Spacer(Modifier.height(space))
            }
            Composer(value=draft,onValueChange=onDraftChange,onAttach=onAttach,onMicToggle=onTapFace,
                onSend={onSend(draft)},listening=listening)
            Spacer(Modifier.height(space))
        }
    }
}

@Composable
fun JellyPicker() {
    val ctx=LocalContext.current
    Row(Modifier.widthIn(max=295.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.Center) {
        H.flavours.forEachIndexed { i,flavour ->
            val active=i==H.choice
            Box(Modifier.weight(1f).height(48.dp).clip(CircleShape)
                .semantics { selected=active; contentDescription=flavour.name+" theme" }
                .clickable(role=Role.RadioButton) { H.select(ctx,index=i) },
                contentAlignment=Alignment.Center) {
                Box(Modifier.size(34.dp).then(if(active) Modifier.border(1.8.dp,H.accent,CircleShape) else Modifier),
                    contentAlignment=Alignment.Center) {
                    Box(Modifier.size(if(active) 26.dp else 23.dp).candyGlass(flavour.jelly))
                }
            }
        }
        IconButton(onClick={ H.select(ctx,reduced=!H.still) }) {
            Icon(if(H.still) Icons.Rounded.PlayArrow else Icons.Rounded.MotionPhotosOn,
                if(H.still) "Enable jelly motion" else "Reduce jelly motion",Modifier.size(22.dp),tint=H.mute)
        }
    }
}

@Composable
private fun ResumeCard(s:HomeUiState,open:()->Unit,history:()->Unit) {
    val card=RoundedCornerShape(25.dp)
    Row(Modifier.fillMaxWidth().clip(card).background(H.surfaceContainer.copy(alpha=.92f))
        .border(1.dp,H.line,card).combinedClickable(onClick=open,onLongClick=history)
        .padding(horizontal=15.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
        ShapeFace(s.botShape,s.botColor,42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(s.lastThreadTitle,style=T.bodyMedium.copy(fontWeight=FontWeight.Bold),color=H.ink,maxLines=1,overflow=TextOverflow.Ellipsis)
            val preview=if(s.lastThreadPreview=="Your agent on the relay") "Start a conversation" else s.lastThreadPreview
            Text(preview,style=T.label,color=H.mute,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        if(s.lastThreadUnread>0) Text(s.lastThreadUnread.toString(),
            Modifier.background(H.accent,CircleShape).padding(horizontal=8.dp,vertical=4.dp),style=T.caption,color=H.bg)
        else Icon(Icons.Rounded.ArrowForward,null,Modifier.size(19.dp),tint=H.accent)
    }
}

@Composable
fun JellyIntro(ready:Boolean,finish:()->Unit) {
    val progress=remember { Animatable(.05f) }
    val motion=!H.still && android.animation.ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(ready) {
        if(ready) {
            if(motion) progress.animateTo(1f,tween(350,easing=FastOutSlowInEasing))
            finish()
        } else if(motion) progress.animateTo(.84f,tween(950,easing=LinearOutSlowInEasing))
    }
    Column(Modifier.fillMaxSize().background(H.bg),verticalArrangement=Arrangement.Center,
        horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.size(126.dp),contentAlignment=Alignment.Center) {
            Box(Modifier.matchParentSize().jellyGlow(H.pigment))
            JellyPortrait("circle",H.pigment,84.dp,Modifier.graphicsLayer {
                val hop=kotlin.math.sin(progress.value*3.14159f)
                translationY=-hop*13.dp.toPx()
                scaleX=1f-hop*.055f; scaleY=1f+hop*.055f
            })
        }
        Text("Hermes",style=T.title.copy(letterSpacing=(-.6).sp),color=H.ink)
        Spacer(Modifier.height(21.dp))
        Box(Modifier.size(148.dp,6.dp).clip(CircleShape).background(H.line)
            .semantics { contentDescription="Opening Hermes" }) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                transformOrigin=TransformOrigin(0f,.5f);scaleX=progress.value
            }.background(Brush.horizontalGradient(listOf(H.pigment,H.flavour.light)),CircleShape))
        }
    }
}
