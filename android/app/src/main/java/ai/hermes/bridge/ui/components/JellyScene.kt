package ai.hermes.bridge.ui.components

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.theme.HermesColor as H
import ai.hermes.bridge.ui.theme.HermesType as T
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

/** Read the frame clock only inside layer updates, leaving layout and illustration caches intact. */
@Composable
internal fun JellyScene(
    mode:String,shape:String,available:Boolean,
    onTalk:()->Unit,onChat:()->Unit,onCalls:()->Unit,onLive:()->Unit,onStudio:()->Unit,
    modifier:Modifier=Modifier
) {
    val context=LocalContext.current
    val saver=remember(available) {
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode==true ||
            context.getSystemService(ActivityManager::class.java)?.isLowRamDevice==true
    }
    val motion=!H.still && ValueAnimator.areAnimatorsEnabled()
    val animate=motion && available && !saver
    val tint=H.pigment
    val clock=remember { mutableFloatStateOf(0f) }
    val entry=remember { Animatable(if(animate) 0f else 1f) }
    val active=mode=="LISTENING" || mode=="SPEAKING"
    val working=mode=="PROCESSING"
    LaunchedEffect(animate) {
        if(animate) entry.animateTo(1f,spring(dampingRatio=.64f,stiffness=142f))
        else { entry.snapTo(1f);clock.floatValue=0f }
    }
    LaunchedEffect(animate,active,working) {
        if(animate) {
            var last=withFrameNanos { it }
            var slow=0
            while(true) {
                delay(if(active || working) 13L else 26L)
                withFrameNanos { now ->
                    // Stop decorative redraws if this device repeatedly misses our idle cadence.
                    slow=if(now-last>65_000_000L) slow+1 else (slow-1).coerceAtLeast(0)
                    clock.floatValue+=((now-last)/1_000_000_000f).coerceIn(0f,.06f)
                    last=now
                }
                if(slow>=8) { clock.floatValue=0f;break }
            }
        }
    }
    var shift by remember { mutableStateOf(Offset.Zero) }
    var dragging by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val bounce=remember { Animatable(Offset.Zero,Offset.VectorConverter) }
    // Pointer changes are observed by the layer, without rebuilding the scene per motion event.
    val position=remember(motion) { derivedStateOf { if(!motion) Offset.Zero else if(dragging) shift else bounce.value } }
    val source=remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val squash=animateFloatAsState(if(!motion) 0f else if(dragging) -.07f else if(pressed) .15f else 0f,
        if(animate) spring(.44f,430f) else snap(),label="squash")

    BoxWithConstraints(modifier,contentAlignment=Alignment.Center) {
        val unit=minOf(maxWidth,maxHeight*1.1f,440.dp)
        val orb=unit*.55f
        val tool=(unit*.185f).coerceIn(43.dp,75.dp)
        val orbitX=minOf(maxWidth*.355f,unit*.38f)
        val orbitY=minOf(maxHeight*.313f,unit*.34f)
        val small=unit<272.dp
        Box(Modifier.size(orb*1.62f).graphicsLayer {
            translationY=orb.toPx()*.1f
            scaleX=1.08f
            scaleY=.88f
            alpha=entry.value.coerceIn(0f,1f)
        }.jellyGlow(tint))
        if(!small) {
            Drop(tint,unit*.043f,-unit*.243f,-unit*.168f,clock,0f)
            Drop(tint,unit*.022f,-unit*.286f,-unit*.1f,clock,2f)
            Drop(tint,unit*.033f,unit*.246f,unit*.155f,clock,3f)
            Drop(tint,unit*.018f,unit*.28f,unit*.095f,clock,1f)
            Drop(tint,unit*.024f,unit*.155f,-unit*.25f,clock,4f)
        }
        JellyTool(Candy.CHAT,"Chats",-orbitX, -orbitY,-14f,tool,clock,entry,onChat)
        JellyTool(Candy.CALL,"Calls",orbitX, -orbitY*.91f,12f,tool,clock,entry,onCalls)
        JellyTool(Candy.LIVE,"Live & tasks",-orbitX*.94f,orbitY*.89f,-9f,tool,clock,entry,onLive)
        JellyTool(Candy.STUDIO,"Studio",orbitX*.94f,orbitY,12f,tool,clock,entry,onStudio)
        val listen=mode=="LISTENING"
        Box(Modifier.size(orb)
            .semantics { contentDescription=if(listen) "Stop listening" else "Hermes, tap to talk" }
            .pointerInput(motion,animate) {
                if(motion) {
                    fun release() {
                        if(!dragging) return
                        val start=shift
                        scope.launch(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                            bounce.snapTo(start)
                            dragging=false
                            // On slow devices keep the direct drag response and settle quickly.
                            bounce.animateTo(Offset.Zero,if(animate) spring(.42f,245f) else tween(135))
                        }
                    }
                    try {
                        detectDragGestures(
                            onDragStart={shift=bounce.value;dragging=true},onDragEnd={ release() },onDragCancel={release()}
                        ) { change,delta ->
                            change.consume()
                            val lim=size.width*.24f
                            val target=shift+delta
                            shift=Offset(target.x.coerceIn(-lim,lim),target.y.coerceIn(-lim,lim))
                        }
                    } finally { release() }
                }
            }
            .clickable(interactionSource=source,indication=null,role=Role.Button,onClick=onTalk)
            .graphicsLayer {
                val t=clock.floatValue
                val offset=position.value
                val wave=if(active) sin(t*10)*.053f else sin(t*2.3f)*.017f
                val force=squash.value+wave
                scaleX=(.65f+entry.value*.35f)*(1+force)
                scaleY=(.65f+entry.value*.35f)*(1-force)
                translationX=offset.x
                translationY=offset.y+sin(t*1.72f)*size.height*.024f
                rotationZ=offset.x/size.width*23f+sin(t*1.5f)*(if(working) 8f else 2.2f)
            }) {
            if(active) Box(Modifier.matchParentSize().graphicsLayer {
                val beat=(sin(clock.floatValue*6f)+1f)*.5f
                scaleX=1.06f+beat*.22f;scaleY=scaleX
                alpha=.21f-beat*.16f
            }.background(tint,CircleShape))
            Box(Modifier.matchParentSize().candyGlass(tint,shape=shape))
            Box(Modifier.matchParentSize().graphicsLayer {
                val t=clock.floatValue
                val blink=(abs(t%4.3f-3.7f)/.105f).coerceIn(.08f,1f)
                scaleY=blink*(if(listen) 1.13f else 1f)
                translationX=position.value.x*.29f+size.width*sin(t*1.42f)*(if(working) .07f else .016f)
                translationY=position.value.y*.25f+size.height*(if(working) -.028f else .008f*cos(t*1.35f))
            }.jellyEyes())
        }
    }
}

@Composable
private fun Drop(tint:Color,diameter:Dp,x:Dp,y:Dp,clock:FloatState,phase:Float) {
    Box(Modifier.size(diameter).graphicsLayer {
        val t=clock.floatValue*1.66f+phase
        translationX=x.toPx()+sin(t)*3.dp.toPx()
        translationY=y.toPx()+cos(t)*4.dp.toPx()
    }.candyGlass(tint))
}

@Composable
private fun JellyTool(tool:Candy,label:String,x:Dp,y:Dp,angle:Float,diameter:Dp,
                      clock:FloatState,entry:Animatable<Float,AnimationVector1D>,onTap:()->Unit) {
    val source=remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val press=animateFloatAsState(if(down) .89f else 1f,spring(.6f,460f),label="press")
    val bias=tool.ordinal*1.71f
    Column(Modifier.width(maxOf(84.dp,diameter*1.45f))
        .graphicsLayer {
            translationX=x.toPx()*entry.value
            translationY=y.toPx()*entry.value
            scaleX=press.value;scaleY=scaleX
            alpha=entry.value.coerceIn(0f,1f)
        }
        .clickable(interactionSource=source,indication=null,role=Role.Button,onClick=onTap),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.size(diameter),contentAlignment=Alignment.Center) {
            Box(Modifier.matchParentSize().graphicsLayer {
                translationY=diameter.toPx()*.17f
                scaleX=1.58f;scaleY=1.47f
            }.jellyGlow(tool.tint))
            Box(Modifier.matchParentSize().graphicsLayer {
                val t=clock.floatValue*1.95f+bias
                translationY=sin(t)*3.dp.toPx()
                rotationZ=angle+cos(t*.86f)*4f
            }.candyGlass(tool.tint,tool))
        }
        Spacer(Modifier.height(6.dp))
        Text(label,style=T.label,color=H.body,maxLines=1,softWrap=false)
    }
}
