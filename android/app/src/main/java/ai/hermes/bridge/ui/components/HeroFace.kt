package ai.hermes.bridge.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

@Composable
fun HeroFace(shape:String,color:Color,state:String,size:Dp,modifier:Modifier=Modifier) {
    JellyPortrait(shape,color,size,modifier)
}
