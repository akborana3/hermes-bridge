package ai.hermes.bridge

import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import org.json.JSONArray
import org.json.JSONObject

/**
 * NotificationListenerService: lists active notifications, dismisses, opens
 * (launches the source app) and replies via remote input when available.
 */
class NotificationCatcher : NotificationListenerService() {

    companion object {
        @Volatile private var instance: NotificationCatcher? = null

        fun isConnected(): Boolean = instance != null

        private fun ringing(pkg:String,newerThan:Long):Pair<String,android.app.PendingIntent>? {
            val service=instance ?: return null
            if(pkg !in setOf("org.telegram.messenger","com.whatsapp") ||
                !ActionGate.appEnabled(service,pkg,notification=true)) return null
            val candidates=service.activeNotifications.filter {
                it.packageName==pkg && it.notification.category==android.app.Notification.CATEGORY_CALL
            }
            val current=candidates.singleOrNull() ?: return null
            val extras=current.notification.extras
            val label=listOf("android.title","android.text","android.subText").joinToString(" ") { extras.getCharSequence(it)?.toString().orEmpty() }
            if(!AnswerWindow.eligible(current.postTime,newerThan,label,
                if(extras.containsKey("android.callIsVideo")) extras.getBoolean("android.callIsVideo") else null)) return null
            val action=current.notification.actions?.singleOrNull {
                it.title?.toString()?.trim()?.lowercase() in setOf("answer","accept","answer call","accept call","जवाब दें","स्वीकार करें","कॉल उठाएँ") &&
                    it.actionIntent?.creatorPackage==pkg && it.remoteInputs.isNullOrEmpty()
            } ?: return null
            return (current.key+"@"+current.postTime) to (action.actionIntent ?: return null)
        }

        internal fun answerButton(pkg:String,newerThan:Long=0):(() -> Boolean)? {
            val expected=runCatching { ringing(pkg,newerThan) }.getOrNull() ?: return null
            return {
                runCatching {
                    val svc=requireNotNull(instance)
                    check(!ActionGate.paused.value && svc.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked!=true)
                    check(ringing(pkg,newerThan)==expected)
                    expected.second.send()
                    true
                }.getOrDefault(false)
            }
        }

        fun pendingMessages():Int {
            val svc=instance ?: return 0
            return runCatching {
                svc.activeNotifications.count {
                    it.notification.category==android.app.Notification.CATEGORY_MESSAGE &&
                    (it.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY)==0 &&
                    ActionGate.appEnabled(svc,it.packageName,notification=true)
                }
            }.getOrDefault(0)
        }

        fun list(): JSONObject {
            val svc = instance ?: throw IllegalStateException("notification listener not connected")
            val arr = JSONArray()
            for (sbn in svc.activeNotifications) {
                if (!ActionGate.appEnabled(svc, sbn.packageName,notification=true)) continue
                val extras = sbn.notification.extras
                arr.put(
                    JSONObject()
                        .put("key", sbn.key)
                        .put("app", sbn.packageName)
                        .put("title", extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() ?: "")
                        .put("text", extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString() ?: "")
                )
            }
            return JSONObject().put("notifications", arr)
        }

        fun action(params: JSONObject): JSONObject {
            val svc = instance ?: throw IllegalStateException("notification listener not connected")
            val key = params.optString("key")
            val source = svc.activeNotifications.first { it.key == key }
            require(ActionGate.appEnabled(svc, source.packageName,notification=true))
            when (params.optString("act")) {
                "dismiss" -> svc.cancelNotification(key)
                "open" -> {
                    val sbn = svc.activeNotifications.firstOrNull { it.key == key }
                        ?: throw IllegalArgumentException("notification not found: $key")
                    val pkg = sbn.packageName
                    val intent = svc.packageManager.getLaunchIntentForPackage(pkg)
                        ?: throw IllegalStateException("no launch intent for $pkg")
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    svc.startActivity(intent)
                }
                "reply" -> reply(svc, key, params.optString("text"))
                else -> throw IllegalArgumentException("unknown act: ${params.optString("act")}")
            }
            return JSONObject().put("done", true)
        }

        private fun reply(svc: NotificationCatcher, key: String, text: String) {
            val sbn = svc.activeNotifications.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("notification not found: $key")
            val actions = sbn.notification.actions
                ?: throw IllegalStateException("notification has no actions")
            val remote = actions.firstOrNull { a ->
                a.remoteInputs?.any { it.allowFreeFormInput } == true
            } ?: throw IllegalStateException("no remote-input action for reply")
            val actionIntent = remote.actionIntent
                ?: throw IllegalStateException("reply action has no actionIntent")
            val fillIn = Intent()
            val results = Bundle()
            for (ri in remote.remoteInputs) {
                results.putCharSequence(ri.resultKey, text)
            }
            RemoteInput.addResultsToIntent(remote.remoteInputs, fillIn, results)
            actionIntent.send(svc, 0, fillIn)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        BridgeContextHolder.init(this)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }
}
