package ai.hermes.bridge

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import org.json.JSONObject
import java.util.Locale

internal object PersonalActions {
    private const val WA = "com.whatsapp"
    private data class Target(val name: String, val phone: String, val uniqueName: Boolean)

    private fun international(ctx: Context, number: String): String? {
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val iso = tm?.simCountryIso.orEmpty().ifBlank { tm?.networkCountryIso.orEmpty() }
            .ifBlank { Locale.getDefault().country }
        return PhoneNumberUtils.formatNumberToE164(number,iso.uppercase(Locale.ROOT))
    }

    private fun lookup(ctx: Context, who: String): Target {
        PersonalTask.number(who)?.let { return Target("",international(ctx,it) ?: it,false) }
        check(ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED) {
            "Allow Contacts in Settings, then retry. Or use the full number with country code."
        }
        val projection = arrayOf(Phone.DISPLAY_NAME,Phone.NUMBER,Phone.NORMALIZED_NUMBER)
        val matches = linkedMapOf<String, String>()
        val exact = linkedMapOf<String, String>()
        val key = who.lowercase(Locale.ROOT)
        ctx.contentResolver.query(Phone.CONTENT_URI,projection,null,null,null)?.use { c ->
            while(c.moveToNext()) {
                val name = c.getString(0)?.trim() ?: continue
                val folded = name.lowercase(Locale.ROOT)
                if (key !in folded) continue
                val raw = PersonalTask.number(c.getString(1).orEmpty()) ?: continue
                val normalized = PersonalTask.number(c.getString(2).orEmpty()) ?: international(ctx,raw) ?: raw
                matches[normalized] = name
                if (folded == key) exact[normalized] = name
            }
        }
        val results = exact.ifEmpty { matches }
        check(results.isNotEmpty()) { "No saved phone number matched “$who”. Check the name or enter the number." }
        check(results.size == 1) { "More than one match for “$who”. Repeat with a full name or number.\n" +
            results.entries.take(5).joinToString("\n") { "${it.value} · …${it.key.takeLast(4)}" } }
        val entry = results.entries.single()
        return Target(entry.value,entry.key,exact.size==1)
    }

    fun perform(ctx: Context, thread: String, task: PersonalTask): String {
        val who = lookup(ctx,task.who)
        val display = listOf(who.name,who.phone).filter { it.isNotBlank() }.joinToString(" · ")
        if (task.kind == PersonalTask.Kind.LOOKUP) return "Contacts on this phone\n$display"
        val data = JSONObject().put("contact", who.name).put("number",who.phone)
        val wa = task.kind == PersonalTask.Kind.WHATSAPP
        val dial = task.kind == PersonalTask.Kind.DIAL ||
            ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED
        if (wa) {
            check(ActionGate.appEnabled(ctx,WA)) { "Enable Accessibility or allow WhatsApp under Studio → App access. No message sent." }
            check(who.phone.startsWith("+")) { "Use the full WhatsApp number with its country code." }
            check(task.body.length in 1..2500 && task.body.isNotBlank()) { "Use a message of 1–2500 characters." }
        }
        val auto = wa && who.uniqueName && BridgeAccessibilityService.isConnected() && !Prefs.accessibilityPaused(ctx)
        val action = when {
            wa && auto -> "whatsapp_message"
            wa -> "whatsapp_draft"
            dial -> "dial"
            else -> "call"
        }
        if (wa) data.put("message",task.body)
        val approved = ActionGate.authorize(ctx,thread,action,data,false,source="This task only · local contacts")
        if (!approved || PhoneAgent.cancelled) return "Task stopped. Nothing was submitted."
        ActionGate.checkpoint()
        ActionGate.checkTarget(ctx,action,data)
        if (!wa) {
            if (dial) {
                ctx.startActivity(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",who.phone,null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return "Requested the dialer for $display. Tap Call there to place the call."
            }
            CallModule.call(data)
            return "Call request passed to Android for $display. Connection is unverified."
        }
        val uri = Uri.Builder().scheme("https").authority("wa.me")
            .appendPath(who.phone.removePrefix("+")).appendQueryParameter("text",task.body).build()
        ctx.startActivity(Intent(Intent.ACTION_VIEW,uri).setPackage(WA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (auto && BridgeAccessibilityService.sendReviewedDraft(who.name,task.body)) {
            return "Tapped Send once for $display in WhatsApp. Delivery is unverified."
        }
        return "WhatsApp draft requested for $display. Check the chat and tap Send there. Hermes did not tap Send."
    }
}
