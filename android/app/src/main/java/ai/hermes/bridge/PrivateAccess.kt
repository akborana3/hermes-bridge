package ai.hermes.bridge

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.provider.Settings
import android.view.WindowManager

/** Special access is optional. Explain the scope where the owner chooses the feature. */
internal enum class PrivateAccess(val label:String,val action:String,val explanation:String) {
    SCREEN("Screen control",Settings.ACTION_ACCESSIBILITY_SETTINGS,
        "Hermes can read visible text, tap controls and type in other apps, including private conversations. Screen text and tool results may reach your selected AI provider or paired relay. Limit apps in Studio and turn access off in Android Settings at any time."),
    ALERTS("Notification access",Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
        "Android gives Hermes access to notifications, including message previews. Select apps in Studio for summaries, call controls and replies. Reviewed results can be shared with your provider or relay. Turn access off in Android Settings at any time."),
    OVERLAY("Display over other apps",Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        "Hermes can show task controls and approval requests above other apps. You can keep using chat for reviews or turn this off in Android Settings.");

    fun explain(activity:Activity) {
        AlertDialog.Builder(activity).setTitle(label).setMessage(explanation)
            .setNegativeButton("Not now",null)
            .setPositiveButton("Open settings") { _,_ ->
                val intent=Intent(action)
                if(this==OVERLAY) intent.data=Uri.parse("package:"+activity.packageName)
                runCatching { activity.startActivity(intent) }
                    .onFailure { J.toast(activity,"Open Android Settings to manage this permission.") }
            }.show()
    }
}

internal fun Activity.copySecret(label:String,value:String) {
    val clip=ClipData.newPlainText(label,value)
    clip.description.extras=PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE",true) }
    requireNotNull(getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
}

internal fun Activity.protectCredentials(active:Boolean) {
    val secure=WindowManager.LayoutParams.FLAG_SECURE
    if(active) window.addFlags(secure) else window.clearFlags(secure)
}
