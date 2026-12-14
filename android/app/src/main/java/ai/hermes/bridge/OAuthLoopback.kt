package ai.hermes.bridge

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v11 OAuth loopback receiver. Tiny ServerSocket HTTP server on 127.0.0.1 serving
 * GET /auth/callback?code=…&state=… (the browser redirect after consent).
 * Returns a small "you can close this" page, hands the result to [onResult] on a
 * background thread, then shuts down. Times out after [timeoutMs] (default 180s).
 *
 * preferredPort > 0 binds exactly that port (Codex requires 1455) and throws if busy;
 * preferredPort = 0 picks a free ephemeral port (Nous) — read it from [Handle.port].
 */
object OAuthLoopback {
    const val DEFAULT_TIMEOUT_MS=180_000L

    data class Callback(val code:String?,val state:String?,val error:String?)

    class Handle internal constructor(val port:Int,private val socket:ServerSocket,private val stopped:AtomicBoolean) {
        fun stop() {
            if(stopped.compareAndSet(false,true)) { try { socket.close() } catch(_:Exception) {} }
        }
    }

    fun start(preferredPort:Int,timeoutMs:Long=DEFAULT_TIMEOUT_MS,onResult:(Callback)->Unit):Handle {
        val socket=ServerSocket()
        socket.reuseAddress=true
        socket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"),preferredPort))
        socket.soTimeout=1000
        val stopped=AtomicBoolean(false)
        val handle=Handle(socket.localPort,socket,stopped)
        val deadline=System.currentTimeMillis()+timeoutMs
        Thread({
            var delivered=false
            try {
                while(!stopped.get() && System.currentTimeMillis()<deadline) {
                    val client=try { socket.accept() } catch(e:SocketTimeoutException) { continue }
                    val cb=try { serve(client) } catch(e:Exception) { null }
                    if(cb!=null) {
                        delivered=true
                        try { onResult(cb) } catch(_:Exception) {}
                        break
                    }
                }
                if(!delivered && !stopped.get()) {
                    try { onResult(Callback(null,null,"Sign-in timed out. Try again.")) } catch(_:Exception) {}
                }
            } finally {
                handle.stop()
            }
        },"oauth-loopback-${socket.localPort}").apply { isDaemon=true }.start()
        return handle
    }

    /** Reads one request; returns a Callback only for /auth/callback, else answers 404 and returns null. */
    private fun serve(client:java.net.Socket):Callback? {
        client.use { s ->
            s.soTimeout=8000
            val reader=BufferedReader(InputStreamReader(s.getInputStream(),"UTF-8"))
            val line=reader.readLine() ?: return null
            // request line: GET /auth/callback?code=…&state=… HTTP/1.1
            val parts=line.split(" ")
            if(parts.size<2 || parts[0]!="GET") { respond(s,400,"Bad request"); return null }
            val target=parts[1]
            val path=target.substringBefore('?')
            if(path!="/auth/callback") {
                respond(s,404,"Not found")
                return null
            }
            // drain headers so the browser sees a clean exchange
            while(true) { val h=reader.readLine() ?: break; if(h.isEmpty()) break }
            val params=HashMap<String,String>()
            val query=target.substringAfter('?',"")
            for(pair in query.split('&')) {
                if(pair.isEmpty()) continue
                val k=pair.substringBefore('=')
                val v=pair.substringAfter('=',"")
                try { params[URLDecoder.decode(k,"UTF-8")]=URLDecoder.decode(v,"UTF-8") } catch(_:Exception) {}
            }
            val error=params["error"]?.let { e ->
                params["error_description"]?.let { d -> "$e: $d" } ?: e
            }
            val html=if(error==null) PAGE_OK else PAGE_ERR
            respond(s,200,html,html=true)
            return Callback(params["code"],params["state"],error)
        }
    }

    private fun respond(s:java.net.Socket,code:Int,body:String,html:Boolean=false) {
        try {
            val bytes=body.toByteArray(Charsets.UTF_8)
            val status=when(code) { 200->"200 OK"; 400->"400 Bad Request"; else->"404 Not Found" }
            val type=if(html) "text/html; charset=utf-8" else "text/plain; charset=utf-8"
            val head="HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            s.getOutputStream().apply { write(head.toByteArray(Charsets.UTF_8)); write(bytes); flush() }
        } catch(_:Exception) {}
    }

    private const val PAGE_OK="""<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Hermes Bridge</title></head><body style="margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#050506;color:#F4F4F6;font-family:system-ui,sans-serif"><div style="text-align:center;padding:24px"><div style="font-size:40px">&#10003;</div><h1 style="font-size:20px;margin:12px 0 6px">Signed in to Hermes Bridge</h1><p style="color:#8B8B93;font-size:14px;margin:0">You can close this tab and return to the app.</p></div></body></html>"""
    private const val PAGE_ERR="""<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Hermes Bridge</title></head><body style="margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#050506;color:#F4F4F6;font-family:system-ui,sans-serif"><div style="text-align:center;padding:24px"><h1 style="font-size:20px;margin:12px 0 6px">Sign-in failed</h1><p style="color:#8B8B93;font-size:14px;margin:0">Return to the app and try again.</p></div></body></html>"""
}
