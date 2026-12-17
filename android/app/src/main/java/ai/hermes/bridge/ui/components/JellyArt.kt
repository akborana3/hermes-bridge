package ai.hermes.bridge.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.PathParser
import ai.hermes.bridge.ui.theme.ShapeOutline

/** Geometry in a 100-unit square. Each glint follows the curved edge of its own silhouette. */
internal enum class Candy(val tint:Color,val contour:String,val shine:String,val rim:String) {
    CALL(Color(0xFF00CDAA),
        "M15 12 Q22 6 31 11 Q36 14 40 27 Q44 34 38 39 L33 44 Q42 62 57 66 L63 60 Q68 55 76 59 L88 65 Q96 69 91 79 Q85 95 66 91 C43 87 15 61 9 35 Q6 21 15 12 Z",
        "M13 28 Q14 11 27 13 M65 63 Q68 60 77 64",
        "M34 70 Q60 94 78 86"),
    CHAT(Color(0xFF9651FF),
        "M9 42 C11 19 30 10 54 11 C82 11 96 30 91 53 Q87 80 52 81 Q45 81 40 79 Q16 94 19 83 L22 71 Q6 61 9 42 Z",
        "M19 33 Q27 18 47 17",
        "M87 40 Q93 68 66 75"),
    LIVE(Color(0xFFFFA31C),
        "M53 8 C62 -1 73 4 69 17 L63 39 L79 39 Q95 39 85 53 L48 93 C39 103 29 97 32 85 L38 61 L19 61 Q5 60 15 48 Z",
        "M26 42 L51 15 Q57 8 62 10 M65 43 L77 43",
        "M77 57 L47 89"),
    STUDIO(Color(0xFF337FFF),
        "M38 15 Q48 -4 60 14 Q65 28 69 32 Q72 36 87 40 Q104 50 87 60 Q70 65 66 73 L60 87 Q49 104 39 87 Q34 68 26 66 L11 60 Q-4 49 13 40 Q30 35 32 30 Z",
        "M35 33 Q38 30 43 17 Q46 11 51 12 M13 47 L24 43",
        "M84 56 Q67 61 62 72 L56 85")
}

private fun path(d:String)=requireNotNull(PathParser.createPathFromPathData(d)).asComposePath()
private val snow=Color.White
private val pupil=Color(0xFF1A0A20)

/** Rasterize the gradients once per shape, tint and layout size. Moving a jelly only transforms
 * its local texture. Keep transient layers bounded on high-density phones and tablets. */
private fun CacheDrawScope.sprite(limit:Int=480,paint:DrawScope.()->Unit):DrawResult {
    val edge=size.minDimension.toInt().coerceIn(1,limit)
    val pixels=ImageBitmap(edge,edge)
    val extent=Size(edge.toFloat(),edge.toFloat())
    CanvasDrawScope().draw(this,layoutDirection,Canvas(pixels),extent,paint)
    pixels.prepareToDraw()
    val dest=IntSize(size.width.toInt(),size.height.toInt())
    return onDrawBehind { if(dest.width>0 && dest.height>0) drawImage(pixels,dstSize=dest) }
}

@Composable
internal fun Modifier.candyGlass(tint:Color,tool:Candy?=null,shape:String="circle")=
    then(remember(tint,tool,shape) { glass(tint,tool,shape) })

private fun glass(tint:Color,tool:Candy?,shape:String)=Modifier.drawWithCache {
    val round=shape=="circle" || shape=="bubble"
    val body=when {
        tool!=null -> path(tool.contour)
        shape=="circle" -> path("M49 5 C78 4 96 24 95 50 C95 76 77 95 50 95 C23 96 4 78 5 50 C5 25 22 6 49 5 Z")
        else -> ShapeOutline.path(shape,50f,50f,1f)
    }
    val highlight=when {
        tool!=null -> path(tool.shine)
        round -> path("M18 28 C24 18 36 12 49 11")
        else -> null
    }
    val rim=when {
        tool!=null -> path(tool.rim)
        round -> path("M78 20 Q93 33 90 51")
        else -> null
    }
    val shade=lerp(tint,Color(0xFF5E003C),.31f)
    val bodyBrush=Brush.linearGradient(
        0f to lerp(tint,snow,.4f),.15f to shade,.52f to tint,.86f to lerp(tint,snow,.12f),1f to shade,
        start=Offset(24f,2f),end=Offset(78f,98f))
    val depth=Brush.radialGradient(
        0f to tint.copy(alpha=0f), .72f to tint.copy(alpha=.03f), .91f to shade.copy(alpha=.28f),
        1f to snow.copy(alpha=.24f),center=Offset(52f,51f),radius=46f)
    val border=Brush.linearGradient(
        listOf(snow.copy(alpha=.85f),snow.copy(alpha=.13f),snow.copy(alpha=.38f)),
        Offset(30f,1f),Offset(54f,92f))
    val light=Brush.radialGradient(listOf(snow.copy(alpha=.35f),snow.copy(alpha=0f)),Offset(56f,86f),30f)
    val whiteStroke=Stroke(width=if(tool==null) 4.1f else 4.8f,cap=StrokeCap.Round)
    val outside=Stroke(width=if(tool==null && round) 1f else 2f,join=StrokeJoin.Round)
    val rimStroke=Stroke(width=1.25f,cap=StrokeCap.Round)
    sprite {
        val scaleFactor=size.minDimension/100f
        scale(scaleFactor,scaleFactor,pivot=Offset.Zero) {
            drawPath(body,bodyBrush)
            drawPath(body,depth)
            drawPath(body,light)
            drawPath(body,border,style=outside)
            if(highlight!=null) drawPath(highlight,snow.copy(alpha=.94f),style=whiteStroke)
            if(rim!=null) drawPath(rim,snow.copy(alpha=.51f),style=rimStroke)
            if(tool==null && round) {
                drawCircle(snow.copy(alpha=.79f),1.5f,Offset(14f,34f))
                drawCircle(snow.copy(alpha=.42f),1.2f,Offset(76f,79f))
            }
            if(tool==Candy.CHAT) for(i in 0..2) drawCircle(snow,5.3f,Offset(32f+i*18f,46f))
            if(tool==Candy.STUDIO) drawCircle(snow.copy(alpha=.94f),7f,Offset(49f,50f))
        }
    }
}

internal fun Modifier.jellyEyes()=then(eyes)
private val eyes=Modifier.drawWithCache {
    val eyeBrush=Brush.verticalGradient(listOf(Color(0xFF100718),pupil,Color(0xFF421831)),36f,55f)
    sprite(300) {
        val scaleFactor=size.minDimension/100f
        scale(scaleFactor,scaleFactor,Offset.Zero) {
            for(i in 0..1) {
                val x=39.3f+i*21.4f
                drawOval(eyeBrush,Offset(x-6.15f,37.2f),Size(12.3f,16.1f))
                drawOval(snow,Offset(x-4.1f,38.7f),Size(4.8f,6.2f))
                drawCircle(snow.copy(alpha=.66f),1.23f,Offset(x+2.3f,48.4f))
            }
        }
    }
}

@Composable
internal fun Modifier.jellyGlow(tint:Color)=then(remember(tint) {
    Modifier.drawWithCache {
        sprite(112) {
            val shade=Brush.radialGradient(listOf(tint.copy(alpha=.36f),tint.copy(alpha=.21f),tint.copy(alpha=0f)),
                center=center,radius=size.minDimension*.5f)
            drawCircle(shade)
        }
    }
})

@Composable
internal fun JellyPortrait(shape:String,color:Color,size:Dp,modifier:Modifier=Modifier) {
    Box(modifier.size(size),contentAlignment=Alignment.Center) {
        Box(Modifier.matchParentSize().candyGlass(color,shape=shape))
        Box(Modifier.matchParentSize().jellyEyes())
    }
}
