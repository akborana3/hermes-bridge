package ai.hermes.bridge.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** A bright pigment for the illustration and deeper colours for controls on pale backgrounds. */
data class Flavour(val name:String,val jelly:Color,val deep:Color,val light:Color)

object HermesColor {
    val flavours=listOf(
        Flavour("Berry",Color(0xFFFF355C),Color(0xFFBE1544),Color(0xFFFF94AB)),
        Flavour("Mango",Color(0xFFFF981C),Color(0xFFA14100),Color(0xFFFFBA6D)),
        Flavour("Mint",Color(0xFF00C4A1),Color(0xFF006E61),Color(0xFF65E4C7)),
        Flavour("Blueberry",Color(0xFF3285FF),Color(0xFF2557C6),Color(0xFF91BBFF)),
        Flavour("Grape",Color(0xFFA262FF),Color(0xFF7430C0),Color(0xFFCDA4FF))
    )
    var choice by mutableStateOf(0)
        private set
    var night by mutableStateOf(false)
        private set
    var still by mutableStateOf(false)
        private set
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("jelly_appearance",Context.MODE_PRIVATE)
    fun load(ctx:Context) {
        val p=prefs(ctx)
        choice=p.getInt("flavour",0).coerceIn(flavours.indices)
        night=p.getBoolean("night",false)
        still=p.getBoolean("still",false)
    }
    fun select(ctx:Context,index:Int=choice,dark:Boolean=night,reduced:Boolean=still) {
        choice=index.coerceIn(flavours.indices)
        night=dark
        still=reduced
        prefs(ctx).edit().putInt("flavour",choice).putBoolean("night",night).putBoolean("still",still).apply()
    }

    val flavour get()=flavours[choice]
    val pigment get()=flavour.jelly
    val bg get()=if(night) lerp(Color(0xFF0D0A17),pigment,.045f) else lerp(Color.White,pigment,.058f)
    val bg2 get()=lerp(bg,pigment,if(night) .072f else .055f)
    val surface get()=if(night) lerp(bg,Color.White,.048f) else Color.White
    val surfaceContainer get()=if(night) lerp(bg,Color.White,.068f) else Color.White
    val raised get()=if(night) lerp(bg,Color.White,.13f) else lerp(Color.White,pigment,.125f)
    val stepBg get()=if(night) surfaceContainer else lerp(Color.White,pigment,.085f)
    val bubble get()=surfaceContainer
    val ink get()=if(night) Color(0xFFFFF7FC) else Color(0xFF251929)
    val body get()=if(night) Color(0xFFE1D9E5) else Color(0xFF46394B)
    val mute get()=if(night) Color(0xFFBDB2C7) else Color(0xFF66596E)
    val dim get()=if(night) Color(0xFFA99EB3) else Color(0xFF73667A)
    val line get()=ink.copy(alpha=.09f)
    val line2 get()=ink.copy(alpha=.17f)
    val chip get()=accent.copy(alpha=.09f)
    val accent get()=if(night) flavour.light else flavour.deep
    val accent2 get()=if(night) lerp(flavour.light,Color.White,.38f) else lerp(flavour.deep,pigment,.22f)
    val warm get()=accent
    val lime get()=if(night) Color(0xFF6CE3C7) else Color(0xFF006955)
    val success get()=lime
    val running get()=if(night) Color(0xFF8DB9FF) else Color(0xFF1857AB)
    val thinking get()=if(night) Color(0xFFC9A2FF) else Color(0xFF6638A8)
    val needs get()=if(night) Color(0xFFFFBF6D) else Color(0xFF954900)
    val error get()=if(night) Color(0xFFFF9AAB) else Color(0xFFB01139)
    val presence get()=if(night) Color(0xFF5CE8AD) else Color(0xFF008664)
    val accentGradient get()=listOf(accent2,accent)
    val makerPalette=listOf(
        Color(0xFFFF355C),Color(0xFFFF5A36),Color(0xFFFF981C),Color(0xFFFFD60A),Color(0xFFAEE34E),
        Color(0xFF2FBF63),Color(0xFF00C4A1),Color(0xFF2EA8FF),Color(0xFF3285FF),Color(0xFF6FA8FF),
        Color(0xFFA262FF),Color(0xFFD96BFF),Color(0xFFFF6FB5),Color(0xFFF4F4F6),Color(0xFF8A8A93)
    )
}
