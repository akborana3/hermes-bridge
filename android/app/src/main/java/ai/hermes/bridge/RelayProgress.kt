package ai.hermes.bridge

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** The legacy protocol has no reply IDs. Keep one outstanding chat turn across activities. */
internal object RelayProgress {
    private val main=Handler(Looper.getMainLooper())
    @Volatile private var current:RelayTurn?=null
    val pending get()=current!=null
    fun status()=current?.label(SystemClock.elapsedRealtime())
    private val expiry=Runnable { end("No relay reply for two minutes. Check the agent before resending.") }
    @Synchronized fun begin(id:String):Boolean {
        if(pending) return false
        current=RelayTurn(id,SystemClock.elapsedRealtime())
        main.postDelayed(expiry,120000)
        ChatState.changed("relay")
        return true
    }
    @Synchronized fun progress(label:String,id:String="") {
        val active=current ?: return
        if(id.isNotEmpty() && active.id!=id) return
        current=active.copy(phase=label)
        main.removeCallbacks(expiry)
        main.postDelayed(expiry,120000)
        ChatState.changed("relay")
    }
    @Synchronized fun end(reason:String?=null,id:String="") {
        if(!pending || (id.isNotEmpty() && current?.id!=id)) return
        main.removeCallbacks(expiry)
        current=null
        if(reason!=null) BridgeContextHolder.context?.let { ChatRecorder.note(it,"relay",reason) }
        ChatState.changed("relay")
    }
}
