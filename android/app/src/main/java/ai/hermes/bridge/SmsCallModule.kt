package ai.hermes.bridge

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CallLog
import android.provider.Telephony
import android.telephony.SmsManager
import org.json.JSONArray
import org.json.JSONObject

/** sms_send / sms_list / call_log / call handlers. Runtime permissions are requested from the UI. */
object SmsModule {

    private fun require(ctx: android.content.Context, perm: String) {
        if (ctx.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("missing permission: $perm")
        }
    }

    fun send(params: JSONObject): JSONObject {
        val ctx = BridgeContextHolder.context!!
        require(ctx, Manifest.permission.SEND_SMS)
        val to = params.optString("to")
        val body = params.optString("body")
        if (to.isBlank() || body.isBlank()) throw IllegalArgumentException("to and body are required")
        SmsManager.getDefault().sendTextMessage(to, null, body, null, null)
        return JSONObject().put("sent", true).put("to", to)
    }

    fun list(params: JSONObject): JSONObject {
        val ctx = BridgeContextHolder.context!!
        require(ctx, Manifest.permission.READ_SMS)
        val limit = params.optInt("limit", 50).coerceIn(1, 200)
        val msgs = JSONArray()
        var cursor: Cursor? = null
        try {
            cursor = ctx.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
                    Telephony.Sms.DATE, Telephony.Sms.TYPE),
                null, null,
                "${Telephony.Sms.DATE} DESC"
            )
            while (cursor?.moveToNext() == true && msgs.length() < limit) {
                msgs.put(
                    JSONObject()
                        .put("address", cursor.getString(1) ?: "")
                        .put("body", cursor.getString(2) ?: "")
                        .put("date", cursor.getLong(3))
                        .put("type", if (cursor.getInt(4) == Telephony.Sms.MESSAGE_TYPE_SENT) "sent" else "inbox")
                )
            }
        } finally {
            cursor?.close()
        }
        return JSONObject().put("messages", msgs)
    }
}

object CallModule {

    fun callLog(params: JSONObject): JSONObject {
        val ctx = BridgeContextHolder.context!!
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("missing permission: READ_CALL_LOG")
        }
        val limit = params.optInt("limit", 50).coerceIn(1, 200)
        val entries = JSONArray()
        var cursor: Cursor? = null
        try {
            cursor = ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE,
                    CallLog.Calls.DURATION),
                null, null,
                "${CallLog.Calls.DATE} DESC"
            )
            while (cursor?.moveToNext() == true && entries.length() < limit) {
                entries.put(
                    JSONObject()
                        .put("number", cursor.getString(0) ?: "")
                        .put("type", typeLabel(cursor.getInt(1)))
                        .put("date", cursor.getLong(2))
                        .put("duration_s", cursor.getLong(3))
                )
            }
        } finally {
            cursor?.close()
        }
        return JSONObject().put("calls", entries)
    }

    private fun typeLabel(t: Int): String = when (t) {
        CallLog.Calls.OUTGOING_TYPE -> "outgoing"
        CallLog.Calls.INCOMING_TYPE -> "incoming"
        CallLog.Calls.MISSED_TYPE -> "missed"
        else -> "other"
    }

    fun call(params: JSONObject): JSONObject {
        val ctx = BridgeContextHolder.context!!
        if (ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("missing permission: CALL_PHONE")
        }
        val number = params.optString("number")
        if (number.isBlank()) throw IllegalArgumentException("number is required")
        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
        return JSONObject().put("placed", true).put("number", number)
    }
}
